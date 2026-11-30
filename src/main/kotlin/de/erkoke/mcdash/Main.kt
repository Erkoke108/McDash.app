package de.erkoke.mcdash

import com.fasterxml.jackson.databind.ObjectMapper
import io.ktor.http.*
import io.ktor.http.content.*
import io.ktor.serialization.jackson.*
import io.ktor.server.application.*
import io.ktor.server.engine.*
import io.ktor.server.http.content.*
import io.ktor.server.netty.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import io.ktor.server.websocket.*
import io.ktor.websocket.*
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import org.slf4j.LoggerFactory
import oshi.SystemInfo
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import java.time.Duration
import java.util.Properties
import java.util.concurrent.ConcurrentHashMap

private val logger = LoggerFactory.getLogger("McDash.Server")

fun main() {
    val config = ConfigLoader.load()
    logger.info("Starting McDash.app v1.1.0 on {}:{} (Minecraft root: {})", config.host, config.port, config.serverRoot.path)

    embeddedServer(Netty, port = config.port, host = config.host) {
        mcDashModule(config)
    }.start(wait = true)
}

fun Application.mcDashModule(initialConfig: AppConfig) {
    var currentPasswordHash = initialConfig.passwordHashSpec
    val sessionManager = SessionManager(initialConfig.sessionTtlSeconds)
    val rateLimiter = RateLimiter()
    val bridge = MinecraftBridge(initialConfig)
    val jsonMapper = ObjectMapper()

    install(ContentNegotiation) {
        jackson()
    }
    install(WebSockets) {
        pingPeriod = Duration.ofSeconds(20)
        timeout = Duration.ofSeconds(45)
        maxFrameSize = 65_536L
    }

    // Strict HTTP Method Allow-List & Security Headers
    intercept(ApplicationCallPipeline.Plugins) {
        val method = call.request.httpMethod
        if (method != HttpMethod.Get && method != HttpMethod.Post && method != HttpMethod.Head) {
            SecurityGuards.applySecurityHeaders(call, isApiRoute = true)
            call.respond(HttpStatusCode.MethodNotAllowed, mapOf("error" to "Method Not Allowed"))
            finish()
            return@intercept
        }
        val path = call.request.path()
        SecurityGuards.applySecurityHeaders(call, isApiRoute = path.startsWith("/admpanel/api"))
    }

    bridge.refreshUuidCache()
    bridge.refreshLogCaches()

    val wsConnections = ConcurrentHashMap.newKeySet<DefaultWebSocketSession>()
    val si = SystemInfo()
    var prevCpuTicks = si.hardware.processor.systemCpuLoadTicks

    // Background Log Tailer (streams new lines to authenticated WebSocket clients)
    launch(Dispatchers.IO) {
        val logFile = File(initialConfig.serverRoot, "logs/latest.log")
        var lastKnownPosition = if (logFile.isFile) logFile.length() else 0L

        while (isActive) {
            try {
                if (logFile.isFile) {
                    val currentLength = logFile.length()
                    if (currentLength < lastKnownPosition) {
                        lastKnownPosition = 0L
                    }
                    if (currentLength > lastKnownPosition && wsConnections.isNotEmpty()) {
                        RandomAccessFile(logFile, "r").use { reader ->
                            reader.seek(lastKnownPosition)
                            val bytesToRead = (currentLength - lastKnownPosition).coerceAtMost(256 * 1024L).toInt()
                            val buf = ByteArray(bytesToRead)
                            val actual = reader.read(buf)
                            if (actual > 0) {
                                lastKnownPosition += actual
                                val chunk = String(buf, 0, actual, StandardCharsets.UTF_8)
                                chunk.lineSequence()
                                    .map { it.trimEnd('\r') }
                                    .filter { it.isNotEmpty() && !it.contains("RCON Client") && !it.contains("Thread RCON Client") }
                                    .forEach { line ->
                                        val clean = bridge.stripFormatting(line)
                                        wsConnections.forEach { session ->
                                            launch {
                                                try {
                                                    session.send(Frame.Text(clean))
                                                } catch (_: Exception) {}
                                            }
                                        }
                                    }
                            }
                        }
                    } else if (wsConnections.isEmpty()) {
                        lastKnownPosition = currentLength
                    }
                }
            } catch (_: Exception) {}
            delay(500)
        }
    }

    suspend fun readPayloadMap(call: ApplicationCall): Map<String, String> {
        val result = mutableMapOf<String, String>()
        call.request.queryParameters.forEach { k, values ->
            if (values.isNotEmpty()) result[k] = values.first()
        }
        val contentType = call.request.contentType()
        if (call.request.httpMethod == HttpMethod.Post) {
            try {
                if (contentType.match(ContentType.Application.Json)) {
                    val text = call.receiveText()
                    if (text.isNotBlank()) {
                        val tree = jsonMapper.readTree(text)
                        tree.fields().forEachRemaining { (k, v) ->
                            if (!v.isNull) result[k] = v.asText()
                        }
                    }
                } else if (contentType.match(ContentType.Application.FormUrlEncoded)) {
                    val params = call.receiveParameters()
                    params.forEach { k, values ->
                        if (values.isNotEmpty()) result[k] = values.first()
                    }
                }
            } catch (_: Exception) {}
        }
        return result
    }

    val allowedPreviewExtensions = setOf("properties", "yml", "yaml", "toml", "json", "txt", "log", "cfg", "conf", "mcmeta")
    val allowedUploadExtensions = setOf("jar", "zip", "properties", "yml", "yaml", "toml", "json", "txt", "cfg", "conf")
    val maxUploadBytes = 64L * 1024L * 1024L // 64 MB

    routing {
        get("/") { call.respondRedirect("/admpanel/index.html") }
        get("/admpanel") { call.respondRedirect("/admpanel/index.html") }
        get("/admpanel/") { call.respondRedirect("/admpanel/index.html") }

        staticResources("/admpanel", "static")

        // Public Authentication Endpoints
        route("/admpanel/api/auth") {
            get("/session") {
                val sid = SecurityGuards.readSessionId(call)
                val session = sessionManager.validateAndTouch(sid)
                if (session == null) {
                    call.respond(mapOf("authenticated" to false))
                } else {
                    call.respond(
                        mapOf(
                            "authenticated" to true,
                            "user" to session.username,
                            "csrfToken" to session.csrfToken
                        )
                    )
                }
            }

            post("/login") {
                val clientIp = call.request.local.remoteHost
                if (!rateLimiter.allow("login:$clientIp", maxRequests = 8, windowMs = 60_000L)) {
                    return@post call.respond(
                        HttpStatusCode.TooManyRequests,
                        mapOf("error" to "Too many login attempts. Please wait 1 minute.")
                    )
                }
                if (call.request.header("X-Requested-With") != "MCDash") {
                    return@post call.respond(HttpStatusCode.Forbidden, mapOf("error" to "Invalid request origin"))
                }

                val body = readPayloadMap(call)
                val username = (body["username"] ?: "").trim()
                val password = body["password"] ?: ""

                val userMatches = username == initialConfig.authUser
                val passMatches = PasswordHasher.verifyPassword(password.toCharArray(), currentPasswordHash)

                if (!userMatches || !passMatches) {
                    return@post call.respond(
                        HttpStatusCode.Unauthorized,
                        mapOf("error" to "Invalid username or password")
                    )
                }

                val session = sessionManager.createSession(initialConfig.authUser)
                SecurityGuards.writeSessionCookie(call, session.id, initialConfig.sessionTtlSeconds.toInt())
                call.respond(
                    mapOf(
                        "authenticated" to true,
                        "user" to session.username,
                        "csrfToken" to session.csrfToken
                    )
                )
            }

            post("/logout") {
                val sid = SecurityGuards.readSessionId(call)
                sessionManager.invalidate(sid)
                SecurityGuards.clearSessionCookies(call)
                call.respond(mapOf("status" to "logged_out"))
            }
        }

        // Authenticated Admin API Routes
        route("/admpanel/api") {
            intercept(ApplicationCallPipeline.Call) {
                val path = call.request.path()
                if (path.startsWith("/admpanel/api/auth/")) return@intercept

                val clientIp = call.request.local.remoteHost
                if (!rateLimiter.allow("api:$clientIp", maxRequests = 240, windowMs = 60_000L)) {
                    call.respond(HttpStatusCode.TooManyRequests, mapOf("error" to "Rate limit exceeded"))
                    finish()
                    return@intercept
                }

                val sid = SecurityGuards.readSessionId(call)
                val session = sessionManager.validateAndTouch(sid)
                if (session == null) {
                    call.respond(HttpStatusCode.Unauthorized, mapOf("error" to "Authentication required"))
                    finish()
                    return@intercept
                }

                if (call.request.httpMethod == HttpMethod.Post) {
                    val headerFlag = call.request.header("X-Requested-With") == "MCDash"
                    val csrfToken = call.request.header("X-CSRF-Token")
                    if (!headerFlag || !sessionManager.validateCsrf(session, csrfToken)) {
                        call.respond(HttpStatusCode.Forbidden, mapOf("error" to "CSRF validation failed"))
                        finish()
                        return@intercept
                    }
                }
            }

            get("/health") {
                call.respond(
                    mapOf(
                        "status" to "ok",
                        "version" to "1.1.0",
                        "rconOnline" to bridge.lastRconOk
                    )
                )
            }

            get("/overview") {
                val platform = withContext(Dispatchers.IO) { bridge.detectPlatform() }
                val cpu = si.hardware.processor
                val memory = si.hardware.memory
                val cpuLoad = (cpu.getSystemCpuLoadBetweenTicks(prevCpuTicks) * 100.0).coerceIn(0.0, 100.0)
                prevCpuTicks = cpu.systemCpuLoadTicks
                val tps = withContext(Dispatchers.IO) { bridge.queryServerTps() }
                val root = initialConfig.serverRoot

                call.respond(
                    mapOf(
                        "loader" to platform.loader,
                        "mc_version" to platform.version,
                        "addons_label" to platform.addonsLabel,
                        "rcon_online" to platform.rconOnline,
                        "level_name" to platform.levelName,
                        "max_players" to platform.maxPlayers,
                        "cpu_load" to Math.round(cpuLoad * 10.0) / 10.0,
                        "cpu_cores" to cpu.logicalProcessorCount,
                        "ram_used" to (memory.total - memory.available) / (1024 * 1024),
                        "ram_total" to memory.total / (1024 * 1024),
                        "disk_used" to (root.totalSpace - root.freeSpace) / (1024 * 1024 * 1024),
                        "disk_total" to root.totalSpace / (1024 * 1024 * 1024),
                        "tps" to tps
                    )
                )
            }

            get("/metrics") {
                val cpu = si.hardware.processor
                val memory = si.hardware.memory
                val root = initialConfig.serverRoot
                val cpuLoad = (cpu.getSystemCpuLoadBetweenTicks(prevCpuTicks) * 100.0).coerceIn(0.0, 100.0)
                prevCpuTicks = cpu.systemCpuLoadTicks
                val tps = withContext(Dispatchers.IO) { bridge.queryServerTps() }

                call.respond(
                    mapOf(
                        "cpu_load" to Math.round(cpuLoad * 10.0) / 10.0,
                        "cpu_cores" to cpu.logicalProcessorCount,
                        "ram_used" to (memory.total - memory.available) / (1024 * 1024),
                        "ram_total" to memory.total / (1024 * 1024),
                        "disk_used" to (root.totalSpace - root.freeSpace) / (1024 * 1024 * 1024),
                        "disk_total" to root.totalSpace / (1024 * 1024 * 1024),
                        "tps" to tps,
                        "rcon_online" to bridge.lastRconOk
                    )
                )
            }

            post("/console") {
                val params = readPayloadMap(call)
                val command = (params["command"] ?: "").trim()
                if (command.isEmpty()) {
                    return@post call.respond(HttpStatusCode.BadRequest, mapOf("error" to "No command provided"))
                }
                if (command.contains('\n') || command.contains('\r') || command.length > 512) {
                    return@post call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Invalid command format"))
                }
                val response = withContext(Dispatchers.IO) { bridge.sendRconCommand(command) }
                call.respond(mapOf("response" to response))
            }

            get("/players") {
                val players = withContext(Dispatchers.IO) { bridge.getOnlinePlayers() }
                call.respond(players)
            }

            post("/players/action") {
                val params = readPayloadMap(call)
                val player = (params["player"] ?: "").trim()
                val action = (params["action"] ?: "").trim()
                if (player.isEmpty() || action.isEmpty()) {
                    return@post call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Missing player or action"))
                }
                val result = withContext(Dispatchers.IO) { bridge.executePlayerAction(player, action) }
                call.respond(result)
            }

            get("/files") {
                val relPath = call.request.queryParameters["path"] ?: ""
                val targetDir = SecurityGuards.resolveSafePath(initialConfig.serverRoot, relPath)
                    ?: return@get call.respond(HttpStatusCode.Forbidden, mapOf("error" to "Access Denied"))

                if (!targetDir.exists() || !targetDir.isDirectory) {
                    return@get call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Directory not found"))
                }

                val entries = targetDir.listFiles()
                    ?.sortedWith(compareByDescending<File> { it.isDirectory }.thenBy { it.name.lowercase() })
                    ?.map { f ->
                        val ext = f.extension.lowercase()
                        mapOf(
                            "name" to f.name,
                            "isDir" to f.isDirectory,
                            "size" to if (f.isFile) f.length() else 0L,
                            "modified" to f.lastModified(),
                            "previewable" to (f.isFile && ext in allowedPreviewExtensions && f.length() <= 256 * 1024L)
                        )
                    } ?: emptyList()

                call.respond(entries)
            }

            get("/files/content") {
                val relPath = call.request.queryParameters["path"] ?: ""
                val targetFile = SecurityGuards.resolveSafePath(initialConfig.serverRoot, relPath)
                    ?: return@get call.respond(HttpStatusCode.Forbidden, mapOf("error" to "Access Denied"))

                if (!targetFile.isFile) {
                    return@get call.respond(HttpStatusCode.NotFound, mapOf("error" to "File not found"))
                }
                val ext = targetFile.extension.lowercase()
                if (ext !in allowedPreviewExtensions) {
                    return@get call.respond(HttpStatusCode.BadRequest, mapOf("error" to "File type cannot be previewed"))
                }
                if (targetFile.length() > 256 * 1024L) {
                    return@get call.respond(HttpStatusCode.PayloadTooLarge, mapOf("error" to "File exceeds 256 KB preview limit"))
                }

                val content = withContext(Dispatchers.IO) { targetFile.readText(StandardCharsets.UTF_8) }
                call.respond(mapOf("name" to targetFile.name, "content" to content))
            }

            get("/files/download") {
                val relPath = call.request.queryParameters["path"] ?: ""
                val targetFile = SecurityGuards.resolveSafePath(initialConfig.serverRoot, relPath)
                    ?: return@get call.respond(HttpStatusCode.Forbidden, mapOf("error" to "Access Denied"))

                if (!targetFile.isFile) {
                    return@get call.respond(HttpStatusCode.NotFound, mapOf("error" to "File not found"))
                }
                val safeName = SecurityGuards.sanitizeFileName(targetFile.name) ?: "download.bin"
                call.response.header(
                    HttpHeaders.ContentDisposition,
                    ContentDisposition.Attachment.withParameter(ContentDisposition.Parameters.FileName, safeName).toString()
                )
                call.respondFile(targetFile)
            }

            // TODO(security): Optional external antivirus/CDR malware scanner hook can be integrated before saving uploaded JARs.
            post("/files/upload") {
                val relDir = call.request.queryParameters["path"] ?: ""
                val targetDir = SecurityGuards.resolveSafePath(initialConfig.serverRoot, relDir)
                    ?: return@post call.respond(HttpStatusCode.Forbidden, mapOf("error" to "Access Denied"))

                if (!targetDir.isDirectory) {
                    return@post call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Target directory does not exist"))
                }

                val multipart = call.receiveMultipart()
                var savedName: String? = null
                var errorMessage: String? = null

                multipart.forEachPart { part ->
                    if (part is PartData.FileItem && errorMessage == null && savedName == null) {
                        val safeName = SecurityGuards.sanitizeFileName(part.originalFileName ?: "")
                        val ext = safeName?.substringAfterLast('.', "")?.lowercase() ?: ""
                        if (safeName == null || ext !in allowedUploadExtensions) {
                            errorMessage = "Unsupported filename or extension. Allowed: ${allowedUploadExtensions.joinToString(", ")}"
                        } else {
                            val destFile = SecurityGuards.resolveSafePath(targetDir, safeName)
                            if (destFile == null) {
                                errorMessage = "Invalid destination path"
                            } else {
                                val tempFile = File.createTempFile("mcdash_upload_", ".part", targetDir)
                                try {
                                    var totalBytes = 0L
                                    val headerBytes = ByteArray(4)
                                    var headerRead = 0
                                    part.streamProvider().use { input ->
                                        FileOutputStream(tempFile).use { output ->
                                            val buf = ByteArray(16 * 1024)
                                            var r: Int
                                            while (input.read(buf).also { r = it } != -1) {
                                                if (headerRead < 4) {
                                                    val copyLen = minOf(4 - headerRead, r)
                                                    System.arraycopy(buf, 0, headerBytes, headerRead, copyLen)
                                                    headerRead += copyLen
                                                }
                                                totalBytes += r
                                                if (totalBytes > maxUploadBytes) {
                                                    throw IllegalStateException("File exceeds 64 MB upload limit")
                                                }
                                                output.write(buf, 0, r)
                                            }
                                        }
                                    }

                                    // Verify ZIP/JAR magic bytes (PK\x03\x04)
                                    if ((ext == "jar" || ext == "zip") &&
                                        (headerRead < 4 || headerBytes[0] != 0x50.toByte() || headerBytes[1] != 0x4B.toByte())
                                    ) {
                                        tempFile.delete()
                                        errorMessage = "Invalid archive header: file is not a valid .$ext archive"
                                    } else {
                                        if (destFile.exists()) destFile.delete()
                                        if (!tempFile.renameTo(destFile)) {
                                            tempFile.copyTo(destFile, overwrite = true)
                                            tempFile.delete()
                                        }
                                        // Ensure uploaded file is non-executable
                                        try {
                                            Files.setPosixFilePermissions(
                                                destFile.toPath(),
                                                setOf(
                                                    PosixFilePermission.OWNER_READ,
                                                    PosixFilePermission.OWNER_WRITE,
                                                    PosixFilePermission.GROUP_READ
                                                )
                                            )
                                        } catch (_: Exception) {}
                                        savedName = safeName
                                    }
                                } catch (e: Exception) {
                                    tempFile.delete()
                                    errorMessage = e.message ?: "Upload failed"
                                }
                            }
                        }
                    }
                    part.dispose()
                }

                if (errorMessage != null) {
                    call.respond(HttpStatusCode.BadRequest, mapOf("error" to errorMessage))
                } else if (savedName != null) {
                    call.respond(mapOf("status" to "ok", "fileName" to savedName))
                } else {
                    call.respond(HttpStatusCode.BadRequest, mapOf("error" to "No file provided"))
                }
            }

            get("/worlds") {
                val worlds = withContext(Dispatchers.IO) { bridge.getWorlds() }
                call.respond(worlds)
            }

            post("/worlds/action") {
                val params = readPayloadMap(call)
                val worldId = (params["worldId"] ?: "").trim()
                val action = (params["action"] ?: "").trim()
                val value = (params["value"] ?: "").trim()
                val result = withContext(Dispatchers.IO) { bridge.executeWorldAction(worldId, action, value) }
                call.respond(result)
            }

            get("/mods") {
                val addons = withContext(Dispatchers.IO) { bridge.getAddons() }
                call.respond(addons)
            }

            post("/mods/action") {
                val params = readPayloadMap(call)
                val folder = (params["folder"] ?: "mods").trim()
                val name = (params["name"] ?: "").trim()
                val action = (params["action"] ?: "").trim()
                val result = withContext(Dispatchers.IO) { bridge.toggleAddon(folder, name, action) }
                call.respond(result)
            }

            get("/backups") {
                val backups = withContext(Dispatchers.IO) { bridge.getBackups() }
                call.respond(backups)
            }

            post("/backups/create") {
                val result = withContext(Dispatchers.IO) { bridge.createBackup() }
                call.respond(result)
            }

            get("/backups/download") {
                val rawName = call.request.queryParameters["name"] ?: ""
                val safeName = SecurityGuards.sanitizeFileName(rawName)
                    ?: return@get call.respond(HttpStatusCode.BadRequest, mapOf("error" to "Invalid backup filename"))
                val backupDir = bridge.resolveBackupDirectory()
                val targetFile = SecurityGuards.resolveSafePath(backupDir, safeName)
                    ?: return@get call.respond(HttpStatusCode.Forbidden, mapOf("error" to "Access Denied"))

                if (!targetFile.isFile) {
                    return@get call.respond(HttpStatusCode.NotFound, mapOf("error" to "Backup file not found"))
                }
                call.response.header(
                    HttpHeaders.ContentDisposition,
                    ContentDisposition.Attachment.withParameter(ContentDisposition.Parameters.FileName, safeName).toString()
                )
                call.respondFile(targetFile)
            }

            post("/auth/password") {
                val params = readPayloadMap(call)
                val currentPass = params["currentPassword"] ?: ""
                val newPass = params["newPassword"] ?: ""

                if (!PasswordHasher.verifyPassword(currentPass.toCharArray(), currentPasswordHash)) {
                    return@post call.respond(HttpStatusCode.Unauthorized, mapOf("error" to "Current password is incorrect"))
                }
                if (newPass.length < 8 || newPass.length > 128) {
                    return@post call.respond(HttpStatusCode.BadRequest, mapOf("error" to "New password must be between 8 and 128 characters"))
                }

                val newHash = PasswordHasher.hashPassword(newPass.toCharArray())
                currentPasswordHash = newHash

                // Persist updated PBKDF2 hash to config.properties
                withContext(Dispatchers.IO) {
                    val cfgPath = System.getenv("MCDASH_CONFIG") ?: "config.properties"
                    val cfgFile = File(cfgPath)
                    if (cfgFile.isFile) {
                        val p = Properties()
                        FileInputStream(cfgFile).use { p.load(it) }
                        p.setProperty("auth.password", "")
                        p.setProperty("auth.password.hash", newHash)
                        FileOutputStream(cfgFile).use { p.store(it, "McDash.app Configuration (Password rotated)") }
                    }
                }

                sessionManager.invalidateAllForUser(initialConfig.authUser)
                val freshSession = sessionManager.createSession(initialConfig.authUser)
                SecurityGuards.writeSessionCookie(call, freshSession.id, initialConfig.sessionTtlSeconds.toInt())
                call.respond(mapOf("status" to "ok", "csrfToken" to freshSession.csrfToken))
            }

            webSocket("/ws/console") {
                val sid = SecurityGuards.readSessionId(call)
                val session = sessionManager.validateAndTouch(sid)
                if (session == null) {
                    close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Unauthorized"))
                    return@webSocket
                }

                // Verify Same-Origin on WebSocket upgrade if Origin header is present
                val origin = call.request.header(HttpHeaders.Origin)
                val hostHeader = call.request.header(HttpHeaders.Host)
                if (!origin.isNullOrBlank() && !hostHeader.isNullOrBlank()) {
                    val originHost = try { Url(origin).hostWithPort } catch (_: Exception) { "" }
                    if (originHost.isNotEmpty() && !originHost.equals(hostHeader, ignoreCase = true) &&
                        !originHost.substringBefore(':').equals(hostHeader.substringBefore(':'), ignoreCase = true)
                    ) {
                        close(CloseReason(CloseReason.Codes.VIOLATED_POLICY, "Origin mismatch"))
                        return@webSocket
                    }
                }

                // Send recent tail of logs/latest.log on initial connect
                withContext(Dispatchers.IO) {
                    val logFile = File(initialConfig.serverRoot, "logs/latest.log")
                    if (logFile.isFile) {
                        try {
                            val tailLines = readLastLines(logFile, 60)
                            for (line in tailLines) {
                                if (!line.contains("RCON Client") && line.isNotBlank()) {
                                    send(Frame.Text(bridge.stripFormatting(line)))
                                }
                            }
                        } catch (_: Exception) {}
                    }
                }

                wsConnections.add(this)
                try {
                    for (frame in incoming) {
                        if (frame is Frame.Text) {
                            val cmd = frame.readText().trim()
                            if (cmd.isNotEmpty() && cmd.length <= 512 && !cmd.contains('\n') && !cmd.contains('\r')) {
                                val res = withContext(Dispatchers.IO) { bridge.sendRconCommand(cmd) }
                                send(Frame.Text("[RCON Response] $res"))
                            }
                        }
                    }
                } catch (_: ClosedReceiveChannelException) {
                } catch (e: Exception) {
                    logger.debug("WebSocket closed: {}", e.message)
                } finally {
                    wsConnections.remove(this)
                }
            }
        }
    }
}

private fun readLastLines(file: File, maxLines: Int): List<String> {
    if (!file.isFile || file.length() == 0L) return emptyList()
    val readSize = file.length().coerceAtMost(64 * 1024L).toInt()
    RandomAccessFile(file, "r").use { raf ->
        raf.seek(file.length() - readSize)
        val buf = ByteArray(readSize)
        raf.readFully(buf)
        val text = String(buf, StandardCharsets.UTF_8)
        val lines = text.lines()
        val trimmed = if (file.length() > readSize && lines.size > 1) lines.drop(1) else lines
        return trimmed.filter { it.isNotBlank() }.takeLast(maxLines)
    }
}
