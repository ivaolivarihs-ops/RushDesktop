package com.rush.desktop

import com.rush.flashcards.domain.util.RushJson
import com.sun.net.httpserver.HttpServer
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.awt.Desktop
import java.net.InetSocketAddress
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

@Serializable
data class DesktopOAuthTokens(
    val accessToken: String,
    val refreshToken: String? = null,
    val expiresAtMs: Long = 0L
)

/**
 * RFC 8252 loopback OAuth 2.0 + PKCE helper for Windows Desktop.
 * Requires a Google Cloud "Desktop App" OAuth Client ID provided via env var
 * `RUSH_GOOGLE_DESKTOP_CLIENT_ID` or entered by the user in Desktop Settings.
 * Zero secrets are embedded in source code.
 */
class DesktopOAuthHelper(
    private val http: OkHttpClient = OkHttpClient()
) {
    private val scope = "https://www.googleapis.com/auth/drive"
    private val json = RushJson.lenient

    fun resolveClientId(configuredClientId: String): String {
        val fromPrefs = configuredClientId.trim()
        if (fromPrefs.isNotEmpty()) return fromPrefs
        return System.getenv("RUSH_GOOGLE_DESKTOP_CLIENT_ID").orEmpty().trim()
    }

    fun loadTokens(): DesktopOAuthTokens? {
        val file = DesktopPaths.tokenFile
        if (!file.exists()) return null
        return runCatching { json.decodeFromString<DesktopOAuthTokens>(file.readText(Charsets.UTF_8)) }.getOrNull()
    }

    fun clearTokens() {
        runCatching { DesktopPaths.tokenFile.delete() }
    }

    private fun saveTokens(tokens: DesktopOAuthTokens) {
        DesktopPaths.tokenFile.writeText(json.encodeToString(tokens), Charsets.UTF_8)
    }

    fun getValidAccessToken(configuredClientId: String): String? {
        val tokens = loadTokens() ?: return null
        if (tokens.accessToken.isNotBlank() && System.currentTimeMillis() < tokens.expiresAtMs - 60_000L) {
            return tokens.accessToken
        }
        val refresh = tokens.refreshToken?.takeIf { it.isNotBlank() } ?: return null
        val clientId = resolveClientId(configuredClientId).takeIf { it.isNotBlank() } ?: return null
        return runCatching { refreshAccessToken(clientId, refresh) }.getOrNull()?.accessToken
    }

    fun signInInteractive(configuredClientId: String): DesktopOAuthTokens {
        val clientId = resolveClientId(configuredClientId)
        require(clientId.isNotBlank()) {
            "Configure your Google Cloud Desktop OAuth Client ID in Settings or set RUSH_GOOGLE_DESKTOP_CLIENT_ID."
        }
        val verifierBytes = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val codeVerifier = Base64.getUrlEncoder().withoutPadding().encodeToString(verifierBytes)
        val challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(
            MessageDigest.getInstance("SHA-256").digest(codeVerifier.toByteArray(Charsets.US_ASCII))
        )
        val state = Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(16).also { SecureRandom().nextBytes(it) })

        val codeFuture = CompletableFuture<String>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = server.address.port
        val redirectUri = "http://127.0.0.1:$port/callback"

        server.createContext("/callback") { ex ->
            val query = ex.requestURI.rawQuery.orEmpty().split("&").mapNotNull {
                val p = it.split("=", limit = 2)
                if (p.size == 2) p[0] to java.net.URLDecoder.decode(p[1], Charsets.UTF_8.name()) else null
            }.toMap()
            val responseHtml = if (query["state"] == state && !query["code"].isNullOrBlank()) {
                codeFuture.complete(query["code"])
                "<html><body style='font-family:sans-serif;text-align:center;padding:48px'><h2>RUSH connected to Google Drive</h2><p>You can close this tab and return to RUSH Desktop.</p></body></html>"
            } else {
                codeFuture.completeExceptionally(IllegalStateException(query["error"] ?: "Authorization cancelled"))
                "<html><body style='font-family:sans-serif;text-align:center;padding:48px'><h2>Authorization failed</h2><p>Return to RUSH Desktop to try again.</p></body></html>"
            }
            val bytes = responseHtml.toByteArray(Charsets.UTF_8)
            ex.responseHeaders.add("Content-Type", "text/html; charset=utf-8")
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val enc = { v: String -> URLEncoder.encode(v, Charsets.UTF_8.name()) }
            val authUrl = "https://accounts.google.com/o/oauth2/v2/auth" +
                "?client_id=${enc(clientId)}" +
                "&redirect_uri=${enc(redirectUri)}" +
                "&response_type=code" +
                "&scope=${enc(scope)}" +
                "&code_challenge=${enc(challenge)}" +
                "&code_challenge_method=S256" +
                "&state=${enc(state)}" +
                "&access_type=offline&prompt=consent"

            require(Desktop.isDesktopSupported()) { "System browser launch is unavailable on this OS." }
            Desktop.getDesktop().browse(URI(authUrl))
            val code = codeFuture.get(180, TimeUnit.SECONDS)

            val form = FormBody.Builder()
                .add("client_id", clientId)
                .add("code", code)
                .add("code_verifier", codeVerifier)
                .add("redirect_uri", redirectUri)
                .add("grant_type", "authorization_code")
                .build()
            val req = Request.Builder().url("https://oauth2.googleapis.com/token").post(form).build()
            http.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) error("Token exchange failed (HTTP ${resp.code}): ${body.take(200)}")
                val obj = json.parseToJsonElement(body).jsonObject
                val expiresIn = obj["expires_in"]?.jsonPrimitive?.longOrNull ?: 3600L
                val tokens = DesktopOAuthTokens(
                    accessToken = obj["access_token"]!!.jsonPrimitive.content,
                    refreshToken = obj["refresh_token"]?.jsonPrimitive?.contentOrNull,
                    expiresAtMs = System.currentTimeMillis() + expiresIn * 1000L
                )
                saveTokens(tokens)
                return tokens
            }
        } finally {
            server.stop(0)
        }
    }

    private fun refreshAccessToken(clientId: String, refreshToken: String): DesktopOAuthTokens {
        val form = FormBody.Builder()
            .add("client_id", clientId)
            .add("refresh_token", refreshToken)
            .add("grant_type", "refresh_token")
            .build()
        val req = Request.Builder().url("https://oauth2.googleapis.com/token").post(form).build()
        http.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) error("Token refresh failed (HTTP ${resp.code})")
            val obj = json.parseToJsonElement(body).jsonObject
            val expiresIn = obj["expires_in"]?.jsonPrimitive?.longOrNull ?: 3600L
            val tokens = DesktopOAuthTokens(
                accessToken = obj["access_token"]!!.jsonPrimitive.content,
                refreshToken = obj["refresh_token"]?.jsonPrimitive?.contentOrNull ?: refreshToken,
                expiresAtMs = System.currentTimeMillis() + expiresIn * 1000L
            )
            saveTokens(tokens)
            return tokens
        }
    }
}
