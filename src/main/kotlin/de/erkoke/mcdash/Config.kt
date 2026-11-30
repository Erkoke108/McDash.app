package de.erkoke.mcdash

import org.slf4j.LoggerFactory
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.Properties
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

data class AppConfig(
    val host: String,
    val port: Int,
    val serverRoot: File,
    val configuredServerType: String,
    val rconHost: String,
    val rconPort: Int,
    val rconPassword: String,
    val levelName: String,
    val maxPlayers: Int,
    val configuredDifficulty: String,
    val authUser: String,
    val passwordHashSpec: String,
    val sessionTtlSeconds: Long,
    val maskIps: Boolean,
    val backupDirName: String,
    val backupMode: String,
    val backupCommand: String
)

object PasswordHasher {
    private const val ITERATIONS = 120_000
    private const val KEY_LENGTH_BITS = 256
    private val secureRandom = SecureRandom()

    fun generateRandomPassword(length: Int = 18): String {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZabcdefghijkmnopqrstuvwxyz23456789!@#%&*-_"
        val sb = StringBuilder(length)
        for (i in 0 until length) {
            sb.append(alphabet[secureRandom.nextInt(alphabet.length)])
        }
        return sb.toString()
    }

    fun hashPassword(password: CharArray): String {
        val salt = ByteArray(16)
        secureRandom.nextBytes(salt)
        val derived = pbkdf2(password, salt, ITERATIONS, KEY_LENGTH_BITS)
        val saltB64 = Base64.getEncoder().encodeToString(salt)
        val hashB64 = Base64.getEncoder().encodeToString(derived)
        return "pbkdf2_sha256\$$ITERATIONS\$$saltB64\$$hashB64"
    }

    fun verifyPassword(password: CharArray, storedSpec: String): Boolean {
        val parts = storedSpec.split('$')
        if (parts.size != 4 || parts[0] != "pbkdf2_sha256") return false
        val iterations = parts[1].toIntOrNull() ?: return false
        val salt = try { Base64.getDecoder().decode(parts[2]) } catch (_: Exception) { return false }
        val expected = try { Base64.getDecoder().decode(parts[3]) } catch (_: Exception) { return false }
        val actual = pbkdf2(password, salt, iterations, expected.size * 8)
        return MessageDigest.isEqual(actual, expected)
    }

    private fun pbkdf2(password: CharArray, salt: ByteArray, iterations: Int, bits: Int): ByteArray {
        val spec = PBEKeySpec(password, salt, iterations, bits)
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }
}

object ConfigLoader {
    private val logger = LoggerFactory.getLogger("McDash.Config")

    // TODO(security): For multi-node cloud production deployments, integrate external KMS/Vault secret management.
    fun load(configPath: String = System.getenv("MCDASH_CONFIG") ?: "config.properties"): AppConfig {
        val configFile = File(configPath)
        val props = Properties()

        if (!configFile.exists()) {
            val generatedPass = PasswordHasher.generateRandomPassword()
            val hashed = PasswordHasher.hashPassword(generatedPass.toCharArray())
            writeInitialConfig(configFile, hashed)
            logger.warn("========================================================================")
            logger.warn("First run detected! Created '${configFile.absolutePath}'.")
            logger.warn("Initial Admin Username : admin")
            logger.warn("Initial Admin Password : {}", generatedPass)
            logger.warn("Save this password now — only its PBKDF2-SHA256 hash is stored on disk.")
            logger.warn("========================================================================")
        }

        FileInputStream(configFile).use { props.load(it) }

        val host = envOrProp("MCDASH_HOST", props, "server.host", "127.0.0.1").trim()
        val port = envOrProp("MCDASH_PORT", props, "server.port", "7867").trim().toIntOrNull() ?: 7867

        val mcPathRaw = envOrProp("MCDASH_MC_PATH", props, "minecraft.path", "../")
        val mcDir = File(mcPathRaw)
        if (!mcDir.exists()) {
            mcDir.mkdirs()
        }
        val serverRoot = mcDir.canonicalFile

        // Read Minecraft server.properties if available for automatic zero-friction defaults
        val mcProps = Properties()
        val mcPropsFile = File(serverRoot, "server.properties")
        if (mcPropsFile.isFile) {
            try {
                FileInputStream(mcPropsFile).use { mcProps.load(it) }
            } catch (e: Exception) {
                logger.warn("Could not read server.properties: {}", e.message)
            }
        }

        val rconHost = envOrProp("MCDASH_RCON_HOST", props, "rcon.host", "127.0.0.1").trim()
        val configuredRconPass = envOrProp("MCDASH_RCON_PASSWORD", props, "rcon.password", "auto").trim()
        val rconPort = if (configuredRconPass.equals("auto", ignoreCase = true) && mcProps.getProperty("rcon.port") != null) {
            mcProps.getProperty("rcon.port").trim().toIntOrNull() ?: 25575
        } else {
            envOrProp("MCDASH_RCON_PORT", props, "rcon.port", mcProps.getProperty("rcon.port", "25575")).trim().toIntOrNull() ?: 25575
        }
        val rconPassword = if (configuredRconPass.equals("auto", ignoreCase = true) || configuredRconPass.isEmpty()) {
            mcProps.getProperty("rcon.password", "").trim()
        } else {
            configuredRconPass
        }

        val levelName = mcProps.getProperty("level-name", "world").trim().ifEmpty { "world" }
        val maxPlayers = mcProps.getProperty("max-players", "20").trim().toIntOrNull() ?: 20
        val difficulty = mcProps.getProperty("difficulty", "normal").trim().replaceFirstChar { it.uppercase() }

        val authUser = envOrProp("MCDASH_AUTH_USER", props, "auth.user", "admin").trim().ifEmpty { "admin" }
        val envPass = System.getenv("MCDASH_AUTH_PASSWORD")?.trim()
        val rawPass = props.getProperty("auth.password", props.getProperty("auth.pass", "")).trim()
        var passwordHashSpec = props.getProperty("auth.password.hash", "").trim()

        if (!envPass.isNullOrEmpty()) {
            passwordHashSpec = PasswordHasher.hashPassword(envPass.toCharArray())
        } else if (passwordHashSpec.isEmpty() || !passwordHashSpec.startsWith("pbkdf2_sha256$")) {
            val effectivePass = if (rawPass.isEmpty() || rawPass.equals("CHANGE_ME", ignoreCase = true) || rawPass.length < 8) {
                val generated = PasswordHasher.generateRandomPassword()
                logger.warn("========================================================================")
                logger.warn("No strong password configured in '{}'. Generated a secure admin password:", configFile.name)
                logger.warn("Admin Username : {}", authUser)
                logger.warn("Admin Password : {}", generated)
                logger.warn("========================================================================")
                generated
            } else {
                rawPass
            }
            passwordHashSpec = PasswordHasher.hashPassword(effectivePass.toCharArray())
            // Persist hash and remove plaintext password from config.properties if writable
            persistHashToConfig(configFile, props, authUser, passwordHashSpec)
        }

        val sessionTtl = envOrProp("MCDASH_SESSION_TTL", props, "session.ttl.seconds", "7200").toLongOrNull() ?: 7200L
        val maskIps = envOrProp("MCDASH_MASK_IPS", props, "privacy.mask.ips", "true").toBooleanStrictOrNull() ?: true
        val configuredType = envOrProp("MCDASH_SERVER_TYPE", props, "server.type", "auto").lowercase()
        val backupDirName = envOrProp("MCDASH_BACKUP_DIR", props, "backup.dir.name", "auto").trim()
        val backupMode = envOrProp("MCDASH_BACKUP_MODE", props, "backup.mode", "auto").trim().lowercase()
        val backupCommand = envOrProp("MCDASH_BACKUP_COMMAND", props, "backup.command", "save-all flush").trim()

        return AppConfig(
            host = host,
            port = port,
            serverRoot = serverRoot,
            configuredServerType = configuredType,
            rconHost = rconHost,
            rconPort = rconPort,
            rconPassword = rconPassword,
            levelName = levelName,
            maxPlayers = maxPlayers,
            configuredDifficulty = difficulty,
            authUser = authUser,
            passwordHashSpec = passwordHashSpec,
            sessionTtlSeconds = sessionTtl.coerceIn(300L, 86_400L),
            maskIps = maskIps,
            backupDirName = backupDirName,
            backupMode = backupMode,
            backupCommand = backupCommand
        )
    }

    private fun envOrProp(envKey: String, props: Properties, propKey: String, default: String): String {
        val envVal = System.getenv(envKey)
        if (!envVal.isNullOrBlank()) return envVal
        return props.getProperty(propKey, default)
    }

    private fun writeInitialConfig(file: File, passwordHash: String) {
        val content = """
            # McDash.app Configuration (Auto-generated)
            server.host=127.0.0.1
            server.port=7867
            minecraft.path=../
            server.type=auto
            rcon.host=127.0.0.1
            rcon.port=25575
            rcon.password=auto
            auth.user=admin
            auth.password=
            auth.password.hash=$passwordHash
            session.ttl.seconds=7200
            privacy.mask.ips=true
            backup.dir.name=auto
            backup.mode=auto
            backup.command=save-all flush
        """.trimIndent() + "\n"
        file.writeText(content)
        restrictPermissions(file)
    }

    private fun persistHashToConfig(file: File, props: Properties, authUser: String, hashSpec: String) {
        try {
            props.setProperty("auth.user", authUser)
            props.setProperty("auth.password", "")
            props.remove("auth.pass")
            props.setProperty("auth.password.hash", hashSpec)
            FileOutputStream(file).use { props.store(it, "McDash.app Configuration (Plaintext password replaced with PBKDF2-SHA256 hash)") }
            restrictPermissions(file)
        } catch (e: Exception) {
            logger.warn("Could not persist password hash to {}: {}", file.name, e.message)
        }
    }

    private fun restrictPermissions(file: File) {
        try {
            Files.setPosixFilePermissions(
                file.toPath(),
                setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE)
            )
        } catch (_: UnsupportedOperationException) {
            // Non-POSIX filesystem (e.g., Windows)
        } catch (_: Exception) {
        }
    }
}
