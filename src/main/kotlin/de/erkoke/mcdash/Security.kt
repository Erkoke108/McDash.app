package de.erkoke.mcdash

import io.ktor.http.*
import io.ktor.server.application.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import java.io.File
import java.nio.file.Path
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

data class AdminSession(
    val id: String,
    val username: String,
    val csrfToken: String,
    val createdAtMs: Long,
    @Volatile var lastSeenMs: Long
)

class SessionManager(private val ttlSeconds: Long) {
    // TODO(security): Optional OAuth2/OIDC and TOTP MFA support can be added here for multi-admin teams.
    // TODO(security): Optional HaveIBeenPwned k-anonymity check can be added on password rotation.
    private val secureRandom = SecureRandom()
    private val sessions = ConcurrentHashMap<String, AdminSession>()

    fun createSession(username: String): AdminSession {
        cleanupExpired()
        val id = randomToken(32)
        val csrf = randomToken(24)
        val now = System.currentTimeMillis()
        val session = AdminSession(id, username, csrf, now, now)
        sessions[id] = session
        return session
    }

    fun validateAndTouch(sessionId: String?): AdminSession? {
        if (sessionId.isNullOrBlank()) return null
        val session = sessions[sessionId] ?: return null
        val now = System.currentTimeMillis()
        if (now - session.lastSeenMs > ttlSeconds * 1000L) {
            sessions.remove(sessionId)
            return null
        }
        session.lastSeenMs = now
        return session
    }

    fun validateCsrf(session: AdminSession, providedToken: String?): Boolean {
        if (providedToken.isNullOrBlank()) return false
        return MessageDigest.isEqual(
            session.csrfToken.toByteArray(Charsets.UTF_8),
            providedToken.toByteArray(Charsets.UTF_8)
        )
    }

    fun invalidate(sessionId: String?) {
        if (!sessionId.isNullOrBlank()) {
            sessions.remove(sessionId)
        }
    }

    fun invalidateAllForUser(username: String) {
        sessions.entries.removeIf { it.value.username == username }
    }

    private fun cleanupExpired() {
        val now = System.currentTimeMillis()
        sessions.entries.removeIf { now - it.value.lastSeenMs > ttlSeconds * 1000L }
    }

    private fun randomToken(bytes: Int): String {
        val buf = ByteArray(bytes)
        secureRandom.nextBytes(buf)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(buf)
    }
}

class RateLimiter {
    private data class Bucket(var count: Int, var resetAtMs: Long)
    private val buckets = ConcurrentHashMap<String, Bucket>()

    fun allow(key: String, maxRequests: Int, windowMs: Long): Boolean {
        val now = System.currentTimeMillis()
        if (buckets.size > 4096) {
            buckets.entries.removeIf { now > it.value.resetAtMs }
        }
        var allowed = true
        buckets.compute(key) { _, existing ->
            if (existing == null || now > existing.resetAtMs) {
                Bucket(1, now + windowMs)
            } else {
                if (existing.count >= maxRequests) {
                    allowed = false
                    existing
                } else {
                    existing.count += 1
                    existing
                }
            }
        }
        return allowed
    }
}

object SecurityGuards {
    private const val HTTPS_COOKIE_NAME = "__Host-mcdash_session"
    private const val HTTP_COOKIE_NAME = "mcdash_session"

    val CSP_POLICY = listOf(
        "default-src 'self'",
        "script-src 'self' https://cdn.jsdelivr.net",
        "style-src 'self' https://fonts.googleapis.com",
        "font-src 'self' https://fonts.gstatic.com",
        "img-src 'self' data: https://mc-heads.net https://flagcdn.com",
        "connect-src 'self' ws: wss:",
        "object-src 'none'",
        "base-uri 'self'",
        "frame-ancestors 'none'",
        "form-action 'self'"
    ).joinToString("; ")

    fun isSecureRequest(call: ApplicationCall): Boolean {
        val forwardedProto = call.request.header("X-Forwarded-Proto")
        return call.request.local.scheme.equals("https", ignoreCase = true) ||
            forwardedProto.equals("https", ignoreCase = true)
    }

    fun readSessionId(call: ApplicationCall): String? {
        return call.request.cookies[HTTPS_COOKIE_NAME] ?: call.request.cookies[HTTP_COOKIE_NAME]
    }

    fun writeSessionCookie(call: ApplicationCall, sessionId: String, maxAgeSeconds: Int) {
        val secure = isSecureRequest(call)
        val name = if (secure) HTTPS_COOKIE_NAME else HTTP_COOKIE_NAME
        call.response.cookies.append(
            Cookie(
                name = name,
                value = sessionId,
                maxAge = maxAgeSeconds,
                path = "/",
                httpOnly = true,
                secure = secure,
                extensions = mapOf("SameSite" to "Strict")
            )
        )
    }

    fun clearSessionCookies(call: ApplicationCall) {
        val secure = isSecureRequest(call)
        for (name in listOf(HTTPS_COOKIE_NAME, HTTP_COOKIE_NAME)) {
            if (name == HTTPS_COOKIE_NAME && !secure) continue
            call.response.cookies.append(
                Cookie(
                    name = name,
                    value = "",
                    maxAge = 0,
                    path = "/",
                    httpOnly = true,
                    secure = secure,
                    extensions = mapOf("SameSite" to "Strict")
                )
            )
        }
    }

    fun applySecurityHeaders(call: ApplicationCall, isApiRoute: Boolean) {
        call.response.headers.append("X-Content-Type-Options", "nosniff", safeOnly = false)
        call.response.headers.append("X-Frame-Options", "DENY", safeOnly = false)
        call.response.headers.append("Referrer-Policy", "strict-origin-when-cross-origin", safeOnly = false)
        call.response.headers.append("Permissions-Policy", "camera=(), microphone=(), geolocation=()", safeOnly = false)
        call.response.headers.append("Content-Security-Policy", CSP_POLICY, safeOnly = false)
        if (isApiRoute) {
            call.response.headers.append(HttpHeaders.CacheControl, "no-store", safeOnly = false)
        }
    }

    /**
     * Resolves a user-supplied relative path safely inside [serverRoot], preventing traversal
     * and sibling-directory prefix bypasses (e.g., `/srv/mc-evil` vs `/srv/mc`).
     */
    fun resolveSafePath(serverRoot: File, relativePath: String): File? {
        if (relativePath.contains('\u0000')) return null
        val normalizedRel = relativePath.replace('\\', '/').trimStart('/')
        return try {
            val canonicalRoot = serverRoot.canonicalFile
            val rootPrefix = canonicalRoot.path + File.separator
            val candidate = File(canonicalRoot, normalizedRel).canonicalFile
            val rootNio: Path = canonicalRoot.toPath()
            val candidateNio: Path = candidate.toPath()
            if ((candidate.path == canonicalRoot.path || candidate.path.startsWith(rootPrefix)) &&
                candidateNio.startsWith(rootNio)
            ) {
                candidate
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun sanitizeFileName(rawName: String): String? {
        val base = File(rawName.replace('\\', '/')).name.trim()
        if (base.isEmpty() || base == "." || base == ".." || base.length > 128) return null
        if (!Regex("^[A-Za-z0-9._ -]+$").matches(base)) return null
        return base
    }

    fun maskIpAddress(ip: String, maskEnabled: Boolean): String {
        if (!maskEnabled || ip.isBlank() || ip == "Hidden" || ip == "Local") return ip
        if (ip.contains('.')) {
            val parts = ip.split('.')
            if (parts.size == 4) {
                return "${parts[0]}.${parts[1]}.***.***"
            }
        }
        if (ip.contains(':')) {
            val parts = ip.split(':').filter { it.isNotEmpty() }
            return if (parts.size >= 2) "${parts.first()}:****:${parts.last()}" else "***:***"
        }
        return "***.***"
    }
}
