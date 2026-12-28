package org.astravia.android.domain.cloud

import io.ktor.http.URLBuilder
import io.ktor.http.Url
import io.ktor.http.encodeURLQueryComponent
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi
import kotlin.random.Random
import kotlinx.serialization.Serializable
import org.bouncycastle.crypto.digests.SHA256Digest

@Serializable
data class PendingOAuthSession(
    val state: String,
    val codeVerifier: String,
    val serverUrl: String,
    val createdAtMs: Long,
)

data class OAuthCallbackParams(
    val code: String,
    val state: String,
)

/**
 * Pure KMP helper for MouliMouli browser-based OAuth S256 PKCE authorization.
 *
 * Uses the existing `astravia://oauth/callback` redirect URI allowed by the backend
 * so the browser never places plaintext tokens in the callback URL.
 */
@OptIn(ExperimentalEncodingApi::class)
object CloudOAuthPkce {
    const val REDIRECT_URI = "astravia://oauth/callback"
    const val SESSION_TTL_MS = 10 * 60 * 1000L

    private val base64Url = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)

    fun normalizeServerUrl(serverUrl: String): String {
        val trimmed = serverUrl.trim().trimEnd('/')
        if (trimmed.isBlank() || trimmed.any { it.isWhitespace() }) return DEFAULT_CLOUD_SERVER_URL
        val hasHttpScheme =
            trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)
        if (trimmed.contains("://") && !hasHttpScheme) return DEFAULT_CLOUD_SERVER_URL
        val candidate = if (hasHttpScheme) trimmed else "https://$trimmed"
        return runCatching {
            val parsed = Url(candidate)
            val scheme = parsed.protocol.name.lowercase()
            if ((scheme == "http" || scheme == "https") && parsed.host.isNotBlank()) candidate else null
        }.getOrNull() ?: DEFAULT_CLOUD_SERVER_URL
    }

    fun createAuthorizeSession(
        serverUrl: String,
        clientVersion: String,
        deviceId: String,
        deviceName: String,
        nowMs: Long,
        platform: String = "android",
    ): Pair<PendingOAuthSession, String> {
        val cleanServer = normalizeServerUrl(serverUrl)
        val verifier = randomUrlSafeToken(32)
        val state = randomUrlSafeToken(24)
        val challenge = sha256Base64Url(verifier)
        val clientRedirect = "$REDIRECT_URI?state=${state.encodeURLQueryComponent()}"
        fun buildUrl(base: String): String =
            URLBuilder("$base/auth/deep-link").apply {
                parameters.append("client_redirect", clientRedirect)
                parameters.append("client", "mobile")
                parameters.append("client_version", clientVersion)
                parameters.append("device_id", deviceId)
                parameters.append("device_name", deviceName)
                parameters.append("platform", platform)
                parameters.append("code_challenge", challenge)
                parameters.append("code_challenge_method", "S256")
            }.buildString()
        val resolvedServer: String
        val url: String
        val built = runCatching { buildUrl(cleanServer) }.getOrNull()
        if (built != null) {
            resolvedServer = cleanServer
            url = built
        } else {
            resolvedServer = DEFAULT_CLOUD_SERVER_URL
            url = buildUrl(DEFAULT_CLOUD_SERVER_URL)
        }
        val session =
            PendingOAuthSession(
                state = state,
                codeVerifier = verifier,
                serverUrl = resolvedServer,
                createdAtMs = nowMs,
            )
        return session to url
    }

    fun sha256Base64Url(input: String): String {
        val bytes = input.encodeToByteArray()
        val digest = SHA256Digest()
        digest.update(bytes, 0, bytes.size)
        val out = ByteArray(digest.digestSize)
        digest.doFinal(out, 0)
        return base64Url.encode(out)
    }

    fun parseCallbackUri(rawUri: String): OAuthCallbackParams? {
        val parsed = runCatching { Url(rawUri.trim()) }.getOrNull() ?: return null
        if (!parsed.protocol.name.equals("astravia", ignoreCase = true)) return null
        if (!parsed.host.equals("oauth", ignoreCase = true)) return null
        val path = parsed.encodedPath.trimEnd('/')
        if (!path.equals("/callback", ignoreCase = true)) return null
        val code = parsed.parameters["code"]?.trim().orEmpty()
        val state = parsed.parameters["state"]?.trim().orEmpty()
        if (code.isEmpty() || state.isEmpty()) return null
        return OAuthCallbackParams(code = code, state = state)
    }

    private fun randomUrlSafeToken(byteCount: Int): String {
        val bytes = Random.nextBytes(byteCount)
        return base64Url.encode(bytes)
    }
}
