package de.erkoke.mcdash

import com.fasterxml.jackson.databind.ObjectMapper
import nl.vv32.rcon.Rcon
import org.slf4j.LoggerFactory
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import kotlin.concurrent.withLock

data class ServerPlatformInfo(
    val loader: String,
    val version: String,
    val addonsLabel: String,
    val rconOnline: Boolean,
    val levelName: String,
    val maxPlayers: Int
)

class MinecraftBridge(private val config: AppConfig) {
    private val logger = LoggerFactory.getLogger("McDash.Bridge")
    private val mapper = ObjectMapper()
    private val rconLock = ReentrantLock()
    private val backupLock = ReentrantLock()

    private val ansiRegex = Regex("\u001B\\[[;\\d]*m")
    private val mcFormatRegex = Regex("§[0-9a-fk-orA-FK-OR]")
    private val validPlayerNameRegex = Regex("^[A-Za-z0-9_.]{1,32}$")
    private val validWorldIdRegex = Regex("^[a-z0-9_.-]+:[a-z0-9_./-]+$")

    val playerJoinTimes = ConcurrentHashMap<String, Long>()
    val playerIpCache = ConcurrentHashMap<String, String>()
    val playerUuidCache = ConcurrentHashMap<String, String>()

    @Volatile var lastRconOk: Boolean = false
    @Volatile private var cachedTps: Double = 20.0
    @Volatile private var lastTpsCheckMs: Long = 0L
    @Volatile private var cachedWorldTime: String = "Day"
    @Volatile private var lastWorldTimeCheckMs: Long = 0L
    @Volatile private var currentWeather: String = "Clear"
    @Volatile private var currentDifficulty: String = config.configuredDifficulty

    fun stripFormatting(input: String): String {
        return input.replace(ansiRegex, "").replace(mcFormatRegex, "").trim()
    }

    fun sendRconCommand(command: String): String {
        val cleanCmd = command.trim()
        if (cleanCmd.isEmpty() || cleanCmd.contains('\n') || cleanCmd.contains('\r') || cleanCmd.contains('\u0000')) {
            return "Error: Invalid command format"
        }
        if (config.rconPassword.isEmpty()) {
            lastRconOk = false
            return "Error: RCON password is not configured (enable RCON in server.properties or config.properties)"
        }
        return rconLock.withLock {
            try {
                Rcon.open(config.rconHost, config.rconPort).use { rcon ->
                    if (!rcon.authenticate(config.rconPassword)) {
                        lastRconOk = false
                        return@withLock "Error: RCON authentication failed"
                    }
                    lastRconOk = true
                    val raw = rcon.sendCommand(cleanCmd) ?: ""
                    stripFormatting(raw)
                }
            } catch (e: Exception) {
                lastRconOk = false
                "Error: RCON unreachable (${e.message ?: "connection refused"})"
            }
        }
    }

    fun detectPlatform(): ServerPlatformInfo {
        val root = config.serverRoot
        val loader = when (config.configuredServerType) {
            "vanilla" -> "Vanilla"
            "paper" -> "Paper"
            "purpur" -> "Purpur"
            "spigot", "bukkit" -> "Spigot"
            "fabric" -> "Fabric"
            "forge" -> "Forge"
            "neoforge" -> "NeoForge"
            else -> autoDetectLoader(root)
        }

        val version = detectMinecraftVersion(root)
        val hasPluginsDir = File(root, "plugins").isDirectory &&
            (File(root, "plugins").listFiles()?.any { it.name.endsWith(".jar") || it.name.endsWith(".jar.disabled") } == true)
        val hasModsDir = File(root, "mods").isDirectory &&
            (File(root, "mods").listFiles()?.any { it.name.endsWith(".jar") || it.name.endsWith(".jar.disabled") } == true)

        val addonsLabel = when {
            hasPluginsDir && hasModsDir -> "Mods & Plugins"
            loader in listOf("Paper", "Purpur", "Spigot") || hasPluginsDir -> "Plugins"
            loader in listOf("Fabric", "Forge", "NeoForge") || hasModsDir -> "Mods"
            else -> "Datapacks & Addons"
        }

        return ServerPlatformInfo(
            loader = loader,
            version = version,
            addonsLabel = addonsLabel,
            rconOnline = probeRconStatus(),
            levelName = config.levelName,
            maxPlayers = config.maxPlayers
        )
    }

    private fun probeRconStatus(): Boolean {
        if (config.rconPassword.isEmpty()) return false
        val res = sendRconCommand("list")
        return !res.startsWith("Error:")
    }

    private fun autoDetectLoader(root: File): String {
        if (File(root, "libraries/net/neoforged").isDirectory ||
            root.listFiles()?.any { it.name.startsWith("neoforge", ignoreCase = true) } == true
        ) return "NeoForge"
        if (File(root, "libraries/net/minecraftforge").isDirectory ||
            root.listFiles()?.any { it.name.startsWith("forge-", ignoreCase = true) } == true
        ) return "Forge"
        if (File(root, ".fabric").isDirectory || File(root, "fabric-server-launch.jar").isFile) return "Fabric"
        if (File(root, "purpur.yml").isFile) return "Purpur"
        if (File(root, "config/paper-global.yml").isFile || File(root, "paper.yml").isFile) return "Paper"
        if (File(root, "spigot.yml").isFile || File(root, "bukkit.yml").isFile) return "Spigot"
        return "Vanilla"
    }

    private fun detectMinecraftVersion(root: File): String {
        val versionHistory = File(root, "version_history.json")
        if (versionHistory.isFile) {
            try {
                val node = mapper.readTree(versionHistory)
                val current = node.get("currentVersion")?.asText()
                if (!current.isNullOrBlank()) {
                    val mcMatch = Regex("MC:\\s*([0-9.]+)").find(current)
                    return mcMatch?.groupValues?.get(1) ?: current.take(24)
                }
            } catch (_: Exception) {}
        }

        val versionsDir = File(root, "versions")
        if (versionsDir.isDirectory) {
            val sub = versionsDir.listFiles()?.firstOrNull { it.isDirectory }?.name
            if (!sub.isNullOrBlank()) return sub
        }

        val logFile = File(root, "logs/latest.log")
        if (logFile.isFile) {
            try {
                logFile.useLines { lines ->
                    for (line in lines.take(80)) {
                        val m1 = Regex("Starting minecraft server version ([0-9.]+(?:-[A-Za-z0-9.]+)?)").find(line)
                        if (m1 != null) return m1.groupValues[1]
                        val m2 = Regex("--fml\\.mcVersion,\\s*([0-9.]+)").find(line)
                        if (m2 != null) return m2.groupValues[1]
                    }
                }
            } catch (_: Exception) {}
        }
        return "Universal"
    }

    fun refreshUuidCache() {
        val cacheFile = File(config.serverRoot, "usercache.json")
        if (!cacheFile.isFile) return
        try {
            val json = mapper.readTree(cacheFile)
            if (json.isArray) {
                json.forEach { node ->
                    val name = node.get("name")?.asText()
                    val uuid = node.get("uuid")?.asText()
                    if (!name.isNullOrBlank() && !uuid.isNullOrBlank()) {
                        playerUuidCache[name] = uuid
                    }
                }
            }
        } catch (e: Exception) {
            logger.debug("Could not parse usercache.json: {}", e.message)
        }
    }

    /**
     * Parses Vanilla/Paper/Fabric `[HH:mm:ss]`, Forge/NeoForge `[ddMMMyyyy HH:mm:ss.SSS]`,
     * and ISO `[yyyy-MM-dd HH:mm:ss]` log formats universally.
     */
    fun refreshLogCaches() {
        val logFile = File(config.serverRoot, "logs/latest.log")
        if (!logFile.isFile) return
        try {
            val forgeSdf = SimpleDateFormat("ddMMMyyyy HH:mm:ss.SSS", Locale.ENGLISH)
            val isoSdf = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ENGLISH)
            val timeFormatter = DateTimeFormatter.ofPattern("HH:mm:ss")
            val zone = ZoneId.systemDefault()

            logFile.useLines { lines ->
                lines.forEach { rawLine ->
                    val line = stripFormatting(rawLine)
                    if (line.contains("UUID of player ")) {
                        val after = line.substringAfter("UUID of player ").trim()
                        val pName = after.substringBefore(" is ").trim()
                        val pUuid = after.substringAfter(" is ").trim()
                        if (validPlayerNameRegex.matches(pName) && pUuid.length >= 32) {
                            playerUuidCache[pName] = pUuid
                        }
                    } else if (line.contains("logged in with entity id")) {
                        val tsMs = parseLogTimestamp(line, forgeSdf, isoSdf, timeFormatter, zone)
                        val msgPart = line.substringAfter("]: ", line)
                        val namePart = msgPart.substringBefore("[/").trim()
                        val ipPart = msgPart.substringAfter("[/", "").substringBefore(":").trim()
                        if (validPlayerNameRegex.matches(namePart)) {
                            playerJoinTimes[namePart] = tsMs
                            if (ipPart.isNotEmpty()) {
                                playerIpCache[namePart] = ipPart
                            }
                        }
                    } else if (line.contains(" left the game") || line.contains(" lost connection:")) {
                        val msgPart = line.substringAfter("]: ", line)
                        val namePart = msgPart.substringBefore(" left the game").substringBefore(" lost connection:").trim()
                        if (validPlayerNameRegex.matches(namePart)) {
                            playerJoinTimes.remove(namePart)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            logger.debug("Log parse warning: {}", e.message)
        }
    }

    private fun parseLogTimestamp(
        line: String,
        forgeSdf: SimpleDateFormat,
        isoSdf: SimpleDateFormat,
        timeFormatter: DateTimeFormatter,
        zone: ZoneId
    ): Long {
        if (!line.startsWith("[")) return System.currentTimeMillis()
        val bracket = line.substringAfter("[").substringBefore("]", "").trim()
        if (bracket.isEmpty()) return System.currentTimeMillis()
        return try {
            when {
                bracket.length == 8 && bracket[2] == ':' && bracket[5] == ':' -> {
                    val localTime = LocalTime.parse(bracket, timeFormatter)
                    var dt = LocalDate.now(zone).atTime(localTime).atZone(zone).toInstant().toEpochMilli()
                    if (dt > System.currentTimeMillis() + 60_000L) {
                        dt -= 86_400_000L
                    }
                    dt
                }
                bracket.matches(Regex("^\\d{2}[A-Za-z]{3}\\d{4} .*")) -> {
                    forgeSdf.parse(bracket)?.time ?: System.currentTimeMillis()
                }
                bracket.matches(Regex("^\\d{4}-\\d{2}-\\d{2} .*")) -> {
                    isoSdf.parse(bracket.take(19))?.time ?: System.currentTimeMillis()
                }
                else -> System.currentTimeMillis()
            }
        } catch (_: Exception) {
            System.currentTimeMillis()
        }
    }

    fun queryServerTps(): Double {
        val now = System.currentTimeMillis()
        if (now - lastTpsCheckMs < 15_000L) return cachedTps
        lastTpsCheckMs = now
        if (!lastRconOk && config.rconPassword.isEmpty()) return cachedTps

        // Try Paper/Spigot `tps` or Vanilla 1.20.3+ `tick query`
        val tpsRes = sendRconCommand("tps")
        if (!tpsRes.startsWith("Error:") && !tpsRes.contains("Unknown", ignoreCase = true)) {
            val match = Regex("([0-9]{1,2}\\.[0-9]{1,2})").find(tpsRes.substringAfter(":", tpsRes))
            val parsed = match?.groupValues?.get(1)?.toDoubleOrNull()
            if (parsed != null && parsed in 0.0..20.5) {
                cachedTps = parsed.coerceAtMost(20.0)
                return cachedTps
            }
        }

        val tickRes = sendRconCommand("tick query")
        if (!tickRes.startsWith("Error:") && tickRes.contains("mspt", ignoreCase = true)) {
            val msptMatch = Regex("Average time per tick:\\s*([0-9.]+)ms").find(tickRes)
            val mspt = msptMatch?.groupValues?.get(1)?.toDoubleOrNull()
            if (mspt != null && mspt > 0.0) {
                cachedTps = (1000.0 / mspt).coerceAtMost(20.0)
                return cachedTps
            }
        }
        return cachedTps
    }

    fun getOnlinePlayers(): List<Map<String, Any>> {
        refreshUuidCache()
        refreshLogCaches()

        val listResponse = sendRconCommand("list")
        if (listResponse.startsWith("Error:")) {
            return emptyList()
        }

        val names = parsePlayerListResponse(listResponse)
        playerJoinTimes.keys.retainAll(names.toSet())

        return names.map { name ->
            val joinTime = playerJoinTimes.computeIfAbsent(name) { System.currentTimeMillis() }
            val playtimeMs = (System.currentTimeMillis() - joinTime).coerceAtLeast(0L)
            val seconds = (playtimeMs / 1000) % 60
            val minutes = (playtimeMs / (1000 * 60)) % 60
            val hours = playtimeMs / (1000 * 60 * 60)
            val playtimeStr = String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds)

            val health = queryEntityDouble(name, "Health", 20.0)
            val hunger = queryEntityInt(name, "foodLevel", 20)
            val dimension = queryEntityDimension(name)
            val gamemode = queryEntityGamemode(name)
            val rawIp = playerIpCache[name] ?: "Hidden"

            mapOf(
                "name" to name,
                "uuid" to (playerUuidCache[name] ?: "Offline-UUID"),
                "ip" to SecurityGuards.maskIpAddress(rawIp, config.maskIps),
                "joinTime" to joinTime,
                "playtime" to playtimeStr,
                "health" to health,
                "hunger" to hunger,
                "world" to dimension,
                "gamemode" to gamemode
            )
        }
    }

    private fun parsePlayerListResponse(response: String): List<String> {
        val afterColon = if (response.contains("online:", ignoreCase = true)) {
            response.substringAfterLast("online:", response.substringAfter(":", ""))
        } else if (response.contains(":")) {
            response.substringAfter(":")
        } else {
            ""
        }
        return afterColon
            .split(",", "\n")
            .map { it.trim().substringAfterLast(" ") }
            .filter { it.isNotEmpty() && validPlayerNameRegex.matches(it) }
            .distinct()
    }

    private fun queryEntityDouble(player: String, nbtPath: String, fallback: Double): Double {
        if (!validPlayerNameRegex.matches(player)) return fallback
        val res = sendRconCommand("data get entity $player $nbtPath")
        if (res.startsWith("Error:") || res.contains("Unknown", ignoreCase = true)) return fallback
        val numStr = res.substringAfter("data:", "").replace("f", "").replace("d", "").trim()
        return numStr.toDoubleOrNull()?.let { Math.round(it * 10.0) / 10.0 } ?: fallback
    }

    private fun queryEntityInt(player: String, nbtPath: String, fallback: Int): Int {
        if (!validPlayerNameRegex.matches(player)) return fallback
        val res = sendRconCommand("data get entity $player $nbtPath")
        if (res.startsWith("Error:") || res.contains("Unknown", ignoreCase = true)) return fallback
        val numStr = res.substringAfter("data:", "").replace("s", "").replace("b", "").trim()
        return numStr.toIntOrNull() ?: fallback
    }

    private fun queryEntityDimension(player: String): String {
        if (!validPlayerNameRegex.matches(player)) return "Overworld"
        val res = sendRconCommand("data get entity $player Dimension")
        if (res.startsWith("Error:") || res.contains("Unknown", ignoreCase = true)) return "Overworld"
        val raw = res.substringAfter("data:", "").trim().trim('"')
        return when (raw) {
            "0", "minecraft:overworld" -> "Overworld"
            "-1", "minecraft:the_nether" -> "Nether"
            "1", "minecraft:the_end" -> "The End"
            else -> {
                if (raw.contains(":")) {
                    raw.substringAfterLast(":")
                        .split("_", "-", "/")
                        .joinToString(" ") { part -> part.replaceFirstChar { it.uppercase() } }
                } else {
                    "Overworld"
                }
            }
        }
    }

    private fun queryEntityGamemode(player: String): String {
        if (!validPlayerNameRegex.matches(player)) return "Survival"
        val res = sendRconCommand("data get entity $player playerGameType")
        if (res.startsWith("Error:") || res.contains("Unknown", ignoreCase = true)) return "Survival"
        return when (res.substringAfter("data:", "").trim().toIntOrNull()) {
            0 -> "Survival"
            1 -> "Creative"
            2 -> "Adventure"
            3 -> "Spectator"
            else -> "Survival"
        }
    }

    fun executePlayerAction(player: String, action: String): Map<String, Any> {
        if (!validPlayerNameRegex.matches(player)) {
            return mapOf("error" to "Invalid player name")
        }
        val cmd = when (action.lowercase()) {
            "kick" -> "kick $player Kicked by Administrator"
            "ban" -> "ban $player Banned by Administrator"
            "op" -> "op $player"
            "deop" -> "deop $player"
            "heal" -> "effect give $player minecraft:instant_health 1 5"
            else -> return mapOf("error" to "Unsupported player action")
        }
        return mapOf("response" to sendRconCommand(cmd))
    }

    fun getWorlds(): List<Map<String, Any>> {
        val now = System.currentTimeMillis()
        if (now - lastWorldTimeCheckMs > 15_000L && lastRconOk) {
            lastWorldTimeCheckMs = now
            val timeRes = sendRconCommand("time query daytime")
            val ticks = Regex("(\\d+)").find(timeRes)?.groupValues?.get(1)?.toLongOrNull()
            if (ticks != null) {
                cachedWorldTime = when ((ticks % 24000L)) {
                    in 0..1999 -> "Morning"
                    in 2000..5999 -> "Day"
                    in 6000..11599 -> "Noon"
                    in 11600..13499 -> "Sunset"
                    in 13500..17999 -> "Night"
                    else -> "Midnight"
                }
            }
        }

        val players = if (lastRconOk) getOnlinePlayers() else emptyList()
        val countByWorld = players.groupingBy { (it["world"] as? String ?: "Overworld").lowercase() }.eachCount()

        val root = config.serverRoot
        val mainWorldDir = File(root, config.levelName)
        val discovered = mutableListOf<Map<String, Any>>()

        discovered.add(
            buildWorldEntry(
                id = "minecraft:overworld",
                name = "Overworld (${config.levelName})",
                icon = "overworld",
                dir = mainWorldDir,
                playersCount = countByWorld["overworld"] ?: 0,
                time = cachedWorldTime,
                weather = currentWeather
            )
        )

        val netherDir = when {
            File(root, "${config.levelName}_nether").isDirectory -> File(root, "${config.levelName}_nether")
            else -> File(mainWorldDir, "DIM-1")
        }
        discovered.add(
            buildWorldEntry(
                id = "minecraft:the_nether",
                name = "The Nether",
                icon = "nether",
                dir = netherDir,
                playersCount = countByWorld["nether"] ?: 0,
                time = "Eternal",
                weather = "Dry"
            )
        )

        val endDir = when {
            File(root, "${config.levelName}_the_end").isDirectory -> File(root, "${config.levelName}_the_end")
            else -> File(mainWorldDir, "DIM1")
        }
        discovered.add(
            buildWorldEntry(
                id = "minecraft:the_end",
                name = "The End",
                icon = "end",
                dir = endDir,
                playersCount = countByWorld["the end"] ?: 0,
                time = "Void",
                weather = "Clear"
            )
        )

        // Discover custom modded dimensions under <level-name>/dimensions/<namespace>/<dim>
        val customDimsRoot = File(mainWorldDir, "dimensions")
        if (customDimsRoot.isDirectory) {
            customDimsRoot.listFiles()?.filter { it.isDirectory }?.take(6)?.forEach { nsDir ->
                nsDir.listFiles()?.filter { it.isDirectory }?.take(6)?.forEach { dimDir ->
                    val prettyName = dimDir.name.split("_", "-").joinToString(" ") { p -> p.replaceFirstChar { it.uppercase() } }
                    discovered.add(
                        buildWorldEntry(
                            id = "${nsDir.name}:${dimDir.name}",
                            name = "$prettyName (${nsDir.name})",
                            icon = "custom",
                            dir = dimDir,
                            playersCount = countByWorld[prettyName.lowercase()] ?: 0,
                            time = cachedWorldTime,
                            weather = currentWeather
                        )
                    )
                }
            }
        }

        // Discover extra Bukkit/Paper Multiverse worlds (sibling folders containing level.dat)
        val defaultNames = setOf(config.levelName, "${config.levelName}_nether", "${config.levelName}_the_end")
        root.listFiles()?.filter { it.isDirectory && it.name !in defaultNames && File(it, "level.dat").isFile }?.take(6)?.forEach { extraDir ->
            discovered.add(
                buildWorldEntry(
                    id = "minecraft:${extraDir.name.lowercase().replace(Regex("[^a-z0-9_.-]"), "_")}",
                    name = extraDir.name,
                    icon = "custom",
                    dir = extraDir,
                    playersCount = countByWorld[extraDir.name.lowercase()] ?: 0,
                    time = cachedWorldTime,
                    weather = currentWeather
                )
            )
        }

        return discovered
    }

    private fun buildWorldEntry(
        id: String,
        name: String,
        icon: String,
        dir: File,
        playersCount: Int,
        time: String,
        weather: String
    ): Map<String, Any> {
        val sizeMb = if (dir.isDirectory) (computeFolderSizeBounded(dir, maxDepth = 4) / (1024.0 * 1024.0)) else 0.0
        return mapOf(
            "id" to id,
            "name" to name,
            "icon" to icon,
            "players" to playersCount,
            "time" to time,
            "weather" to weather,
            "difficulty" to currentDifficulty,
            "sizeMb" to Math.round(sizeMb * 10.0) / 10.0
        )
    }

    fun executeWorldAction(worldId: String, action: String, value: String): Map<String, Any> {
        if (!validWorldIdRegex.matches(worldId)) {
            return mapOf("error" to "Invalid world identifier")
        }
        val cleanVal = value.lowercase().trim()
        val command = when (action.lowercase()) {
            "weather" -> {
                if (cleanVal !in setOf("clear", "rain", "thunder")) return mapOf("error" to "Invalid weather value")
                currentWeather = cleanVal.replaceFirstChar { it.uppercase() }
                "execute in $worldId run weather $cleanVal"
            }
            "time" -> {
                if (cleanVal !in setOf("day", "noon", "night", "midnight", "0", "6000", "13000", "18000")) {
                    return mapOf("error" to "Invalid time value")
                }
                cachedWorldTime = when (cleanVal) {
                    "0", "day" -> "Day"
                    "6000", "noon" -> "Noon"
                    "13000", "night" -> "Night"
                    "18000", "midnight" -> "Midnight"
                    else -> cachedWorldTime
                }
                "execute in $worldId run time set $cleanVal"
            }
            "difficulty" -> {
                if (cleanVal !in setOf("peaceful", "easy", "normal", "hard")) return mapOf("error" to "Invalid difficulty")
                currentDifficulty = cleanVal.replaceFirstChar { it.uppercase() }
                "difficulty $cleanVal"
            }
            "save" -> "save-all flush"
            else -> return mapOf("error" to "Unsupported world action")
        }

        var res = sendRconCommand(command)
        // Fallback for pre-1.13 servers without `execute in <dim> run`
        if (res.contains("Unknown", ignoreCase = true) && command.startsWith("execute in ")) {
            val legacyCmd = command.substringAfter(" run ")
            res = sendRconCommand(legacyCmd)
        }
        return mapOf("response" to res)
    }

    /**
     * Scans `plugins/`, `mods/`, and `<level-name>/datapacks/` and extracts real metadata
     * from Spigot/Paper `plugin.yml`, Fabric `fabric.mod.json`, Forge/NeoForge `mods.toml`, and `pack.mcmeta`.
     */
    fun getAddons(): List<Map<String, Any>> {
        val root = config.serverRoot
        val results = mutableListOf<Map<String, Any>>()

        val sources = listOf(
            Triple(File(root, "plugins"), "Plugin", listOf(".jar", ".jar.disabled")),
            Triple(File(root, "mods"), "Mod", listOf(".jar", ".jar.disabled")),
            Triple(File(root, "${config.levelName}/datapacks"), "Datapack", listOf(".zip", ".zip.disabled"))
        )

        for ((dir, kind, exts) in sources) {
            if (!dir.isDirectory) continue
            val files = dir.listFiles()?.filter { f ->
                f.isFile && exts.any { ext -> f.name.endsWith(ext, ignoreCase = true) }
            }?.sortedBy { it.name.lowercase() } ?: continue

            for (file in files) {
                val enabled = !file.name.endsWith(".disabled", ignoreCase = true)
                val meta = inspectArchiveMetadata(file, kind)
                results.add(
                    mapOf(
                        "fileName" to file.name,
                        "folder" to when (kind) {
                            "Plugin" -> "plugins"
                            "Mod" -> "mods"
                            else -> "${config.levelName}/datapacks"
                        },
                        "kind" to kind,
                        "name" to meta.name,
                        "version" to meta.version,
                        "author" to meta.author,
                        "description" to meta.description,
                        "size" to file.length(),
                        "enabled" to enabled
                    )
                )
            }
        }
        return results
    }

    private data class AddonMeta(val name: String, val version: String, val author: String, val description: String)

    private fun inspectArchiveMetadata(file: File, kind: String): AddonMeta {
        val fallbackName = file.name
            .removeSuffix(".disabled")
            .removeSuffix(".jar")
            .removeSuffix(".zip")

        return try {
            ZipFile(file).use { zip ->
                // 1. Paper / Spigot / Bukkit plugin.yml
                val pluginYml = zip.getEntry("paper-plugin.yml") ?: zip.getEntry("plugin.yml") ?: zip.getEntry("bungee.yml")
                if (pluginYml != null) {
                    val text = zip.getInputStream(pluginYml).bufferedReader().use { it.readText() }
                    return parseYamlPluginMeta(text, fallbackName, kind)
                }

                // 2. Fabric / Quilt fabric.mod.json
                val fabricJson = zip.getEntry("fabric.mod.json") ?: zip.getEntry("quilt.mod.json")
                if (fabricJson != null) {
                    val node = mapper.readTree(zip.getInputStream(fabricJson))
                    val name = node.get("name")?.asText()?.ifBlank { null } ?: fallbackName
                    val version = node.get("version")?.asText()?.ifBlank { null } ?: "1.0"
                    val desc = node.get("description")?.asText()?.ifBlank { null } ?: "$kind archive (${file.name})"
                    val authorsNode = node.get("authors")
                    val author = if (authorsNode != null && authorsNode.isArray && authorsNode.size() > 0) {
                        val first = authorsNode[0]
                        if (first.isTextual) first.asText() else first.get("name")?.asText() ?: "Community"
                    } else "Community"
                    return AddonMeta(name, version, author, desc)
                }

                // 3. NeoForge / Forge mods.toml
                val modsToml = zip.getEntry("META-INF/neoforge.mods.toml") ?: zip.getEntry("META-INF/mods.toml")
                if (modsToml != null) {
                    val text = zip.getInputStream(modsToml).bufferedReader().use { it.readText() }
                    val manifestVersion = zip.getEntry("META-INF/MANIFEST.MF")?.let { mf ->
                        val mfText = zip.getInputStream(mf).bufferedReader().use { it.readText() }
                        Regex("Implementation-Version:\\s*([^\\r\\n]+)").find(mfText)?.groupValues?.get(1)?.trim()
                    }
                    return parseTomlModMeta(text, fallbackName, manifestVersion, kind)
                }

                // 4. Vanilla Datapack pack.mcmeta
                val mcmeta = zip.getEntry("pack.mcmeta")
                if (mcmeta != null) {
                    val node = mapper.readTree(zip.getInputStream(mcmeta))
                    val descNode = node.path("pack").path("description")
                    val desc = if (descNode.isTextual) descNode.asText() else "Minecraft Vanilla Datapack"
                    val fmt = node.path("pack").path("pack_format").asInt(0)
                    return AddonMeta(fallbackName, if (fmt > 0) "Format $fmt" else "Datapack", "Minecraft", stripFormatting(desc))
                }

                AddonMeta(fallbackName, guessVersionFromFilename(fallbackName), kind, "$kind package (${file.name})")
            }
        } catch (_: Exception) {
            AddonMeta(fallbackName, guessVersionFromFilename(fallbackName), kind, "$kind package (${file.name})")
        }
    }

    private fun parseYamlPluginMeta(yaml: String, fallbackName: String, kind: String): AddonMeta {
        fun findScalar(key: String): String? {
            val m = Regex("(?m)^$key:\\s*['\"]?([^'\"\\r\\n#]+)['\"]?").find(yaml)
            return m?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }
        }
        val name = findScalar("name") ?: fallbackName
        val version = findScalar("version") ?: guessVersionFromFilename(fallbackName)
        val author = findScalar("author")
            ?: Regex("(?m)^authors:\\s*\\[([^\\]]+)\\]").find(yaml)?.groupValues?.get(1)?.split(",")?.firstOrNull()?.trim(' ', '\'', '"')
            ?: kind
        val desc = findScalar("description") ?: "Server $kind ($name)"
        return AddonMeta(name, version, author, desc)
    }

    private fun parseTomlModMeta(toml: String, fallbackName: String, manifestVer: String?, kind: String): AddonMeta {
        fun findToml(key: String): String? {
            val m = Regex("(?m)^\\s*$key\\s*=\\s*\"([^\"]+)\"").find(toml)
            return m?.groupValues?.get(1)?.trim()?.takeIf { it.isNotEmpty() }
        }
        val name = findToml("displayName") ?: fallbackName
        val rawVer = findToml("version") ?: ""
        val version = if (rawVer.contains("\${file.jarVersion}") || rawVer.isBlank()) {
            manifestVer ?: guessVersionFromFilename(fallbackName)
        } else rawVer
        val author = findToml("authors") ?: kind
        val descMatch = Regex("description\\s*=\\s*'''([\\s\\S]*?)'''").find(toml)?.groupValues?.get(1)?.trim()
            ?: findToml("description")
            ?: "Server $kind ($name)"
        return AddonMeta(name, version, author, descMatch.replace(Regex("\\s+"), " ").take(220))
    }

    private fun guessVersionFromFilename(baseName: String): String {
        val m = Regex("([0-9]+\\.[0-9]+(?:\\.[0-9]+)?(?:-[A-Za-z0-9.]+)?)").findAll(baseName).lastOrNull()
        return m?.groupValues?.get(1)?.take(18) ?: "1.0"
    }

    fun toggleAddon(folder: String, fileName: String, action: String): Map<String, Any> {
        val allowedFolders = setOf("plugins", "mods", "${config.levelName}/datapacks")
        if (folder !in allowedFolders) {
            return mapOf("error" to "Invalid addon directory")
        }
        val safeName = SecurityGuards.sanitizeFileName(fileName) ?: return mapOf("error" to "Invalid filename")
        val targetDir = SecurityGuards.resolveSafePath(config.serverRoot, folder) ?: return mapOf("error" to "Access denied")
        val sourceFile = SecurityGuards.resolveSafePath(targetDir, safeName) ?: return mapOf("error" to "Access denied")

        if (!sourceFile.isFile) {
            return mapOf("error" to "Addon file not found")
        }

        val destName = when (action.lowercase()) {
            "disable" -> if (safeName.endsWith(".disabled")) safeName else "$safeName.disabled"
            "enable" -> safeName.removeSuffix(".disabled")
            else -> return mapOf("error" to "Invalid action")
        }

        val destFile = SecurityGuards.resolveSafePath(targetDir, destName) ?: return mapOf("error" to "Invalid target filename")
        if (sourceFile.canonicalPath == destFile.canonicalPath) {
            return mapOf("status" to "unchanged", "fileName" to destName)
        }
        if (destFile.exists()) {
            return mapOf("error" to "Target file '$destName' already exists")
        }
        return if (sourceFile.renameTo(destFile)) {
            mapOf("status" to "ok", "fileName" to destName, "restartRequired" to true)
        } else {
            mapOf("error" to "Could not rename addon file")
        }
    }

    fun resolveBackupDirectory(): File {
        val root = config.serverRoot
        if (!config.backupDirName.equals("auto", ignoreCase = true) && config.backupDirName.isNotBlank()) {
            return SecurityGuards.resolveSafePath(root, config.backupDirName) ?: File(root, "backups")
        }
        for (candidate in listOf("backups", "ftbbackups3", "simplebackups")) {
            val dir = File(root, candidate)
            if (dir.isDirectory) return dir
        }
        return File(root, "backups")
    }

    fun getBackups(): List<Map<String, Any>> {
        val backupDir = resolveBackupDirectory()
        if (!backupDir.isDirectory) return emptyList()
        val archives = backupDir.listFiles { f ->
            f.isFile && (f.name.endsWith(".zip", true) || f.name.endsWith(".tar.gz", true) || f.name.endsWith(".tgz", true))
        } ?: return emptyList()

        return archives.map { f ->
            mapOf(
                "name" to f.name,
                "size" to f.length(),
                "date" to f.lastModified(),
                "modified" to f.lastModified()
            )
        }.sortedByDescending { it["date"] as Long }
    }

    fun createBackup(): Map<String, Any> {
        if (!backupLock.tryLock()) {
            return mapOf("error" to "A backup is already in progress")
        }
        try {
            // Flush world chunks via RCON if server is online
            val rconFlush = sendRconCommand("save-all flush")

            val useCustomCommand = config.backupMode == "command" ||
                (config.backupMode == "auto" && !config.backupCommand.startsWith("save-all", ignoreCase = true))

            if (useCustomCommand) {
                val cmdRes = sendRconCommand(config.backupCommand)
                return mapOf("status" to "ok", "mode" to "command", "response" to cmdRes)
            }

            // Built-in universal ZIP backup (works on Vanilla, Paper, Spigot, Fabric, Forge & NeoForge!)
            val backupDir = resolveBackupDirectory()
            if (!backupDir.exists()) backupDir.mkdirs()

            val worldDirs = listOf(
                File(config.serverRoot, config.levelName),
                File(config.serverRoot, "${config.levelName}_nether"),
                File(config.serverRoot, "${config.levelName}_the_end")
            ).filter { it.isDirectory }

            if (worldDirs.isEmpty()) {
                return mapOf("error" to "World folder '${config.levelName}' was not found in ${config.serverRoot.name}")
            }

            val stamp = SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date())
            val safeLevel = config.levelName.replace(Regex("[^A-Za-z0-9_-]"), "_")
            val outZip = File(backupDir, "${safeLevel}_$stamp.zip")

            ZipOutputStream(BufferedOutputStream(FileOutputStream(outZip))).use { zos ->
                for (wDir in worldDirs) {
                    zipDirectoryRecursive(wDir, wDir.name, zos)
                }
                val serverProps = File(config.serverRoot, "server.properties")
                if (serverProps.isFile) {
                    zos.putNextEntry(ZipEntry("server.properties"))
                    serverProps.inputStream().use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }

            return mapOf(
                "status" to "ok",
                "mode" to "builtin",
                "fileName" to outZip.name,
                "size" to outZip.length(),
                "rconFlush" to rconFlush
            )
        } catch (e: Exception) {
            logger.error("Backup creation failed", e)
            return mapOf("error" to "Backup failed: ${e.message}")
        } finally {
            backupLock.unlock()
        }
    }

    private fun zipDirectoryRecursive(dir: File, basePrefix: String, zos: ZipOutputStream) {
        val children = dir.listFiles() ?: return
        val buffer = ByteArray(16 * 1024)
        for (child in children) {
            if (child.name == "session.lock") continue
            val entryPath = "$basePrefix/${child.name}"
            if (child.isDirectory) {
                zipDirectoryRecursive(child, entryPath, zos)
            } else if (child.isFile) {
                try {
                    zos.putNextEntry(ZipEntry(entryPath))
                    child.inputStream().use { input ->
                        var read: Int
                        while (input.read(buffer).also { read = it } != -1) {
                            zos.write(buffer, 0, read)
                        }
                    }
                    zos.closeEntry()
                } catch (_: Exception) {
                    // Ignore transient locked files while server is live
                }
            }
        }
    }

    private fun computeFolderSizeBounded(dir: File, maxDepth: Int): Long {
        if (maxDepth < 0 || !dir.exists()) return 0L
        if (dir.isFile) return dir.length()
        var total = 0L
        val list = dir.listFiles() ?: return 0L
        for (f in list) {
            total += if (f.isFile) f.length() else computeFolderSizeBounded(f, maxDepth - 1)
        }
        return total
    }
}
