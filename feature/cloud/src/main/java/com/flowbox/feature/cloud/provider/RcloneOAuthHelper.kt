package com.flowbox.feature.cloud.provider

import com.flowbox.core.data.GoogleOAuthCallbackBus
import fi.iki.elonen.NanoHTTPD
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

data class ParsedRcloneDriveConfig(
    val remoteName: String? = null,
    val clientId: String? = null,
    val clientSecret: String? = null,
    val accessToken: String? = null,
    val refreshToken: String? = null,
    val rootFolderId: String? = null,
)

object RcloneConfigParser {
    private val json = Json { ignoreUnknownKeys = true }
    private val JSON_BLOCK_REGEX = Regex("""\{[\s\S]*"(?:access_token|refresh_token)"[\s\S]*\}""")
    private val SECTION_HEADER_REGEX = Regex("""^\[([^\]]+)\]\s*$""")

    @Serializable
    private data class RcloneTokenPayload(
        @SerialName("access_token") val accessToken: String? = null,
        @SerialName("refresh_token") val refreshToken: String? = null,
    )

    private class SectionBuilder(var remoteName: String? = null) {
        var type: String? = null
        var clientId: String? = null
        var clientSecret: String? = null
        var rootFolderId: String? = null
        var tokenJsonRaw: String? = null
        val rawSectionText = StringBuilder()

        fun build(allowBareJsonFallback: Boolean): ParsedRcloneDriveConfig? {
            if (type != null && !type.equals("drive", ignoreCase = true)) {
                return null
            }
            val jsonCandidate = tokenJsonRaw ?: if (allowBareJsonFallback) {
                JSON_BLOCK_REGEX.find(rawSectionText.toString())?.value
            } else {
                null
            }
            val parsedToken = jsonCandidate?.let { rawJson ->
                runCatching { json.decodeFromString<RcloneTokenPayload>(rawJson) }.getOrNull()
            }
            val access = parsedToken?.accessToken?.takeIf { it.isNotBlank() }
            val refresh = parsedToken?.refreshToken?.takeIf { it.isNotBlank() }
            if (clientId == null && access == null && refresh == null) {
                return null
            }
            return ParsedRcloneDriveConfig(
                remoteName = remoteName,
                clientId = clientId,
                clientSecret = clientSecret,
                accessToken = access,
                refreshToken = refresh,
                rootFolderId = rootFolderId,
            )
        }
    }

    fun parseAll(rawText: String): List<ParsedRcloneDriveConfig> {
        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return emptyList()

        val lines = trimmed.lines()
        val hasSectionHeaders = lines.any { SECTION_HEADER_REGEX.matches(it.trim()) }
        if (!hasSectionHeaders) {
            val builder = SectionBuilder(remoteName = null)
            builder.rawSectionText.append(trimmed)
            for (line in lines) {
                parseKeyValueLine(line.trim(), builder)
            }
            return listOfNotNull(builder.build(allowBareJsonFallback = true))
        }

        val sections = mutableListOf<SectionBuilder>()
        var current: SectionBuilder? = null
        for (line in lines) {
            val clean = line.trim()
            if (clean.isEmpty() || clean.startsWith("#") || clean.startsWith(";")) continue
            val hdrMatch = SECTION_HEADER_REGEX.find(clean)
            if (hdrMatch != null) {
                current = SectionBuilder(remoteName = hdrMatch.groupValues[1].trim())
                sections += current
                continue
            }
            val target = current ?: continue
            target.rawSectionText.appendLine(clean)
            parseKeyValueLine(clean, target)
        }

        return sections.mapNotNull { it.build(allowBareJsonFallback = false) }
    }

    fun parse(rawText: String): ParsedRcloneDriveConfig? = parseAll(rawText).firstOrNull()

    private fun parseKeyValueLine(clean: String, target: SectionBuilder) {
        if (clean.isEmpty() || clean.startsWith("#") || clean.startsWith(";")) return
        val eqIdx = clean.indexOf('=')
        if (eqIdx > 0) {
            val key = clean.substring(0, eqIdx).trim().lowercase()
            val value = clean.substring(eqIdx + 1).trim()
            if (value.isEmpty()) return
            when (key) {
                "type" -> target.type = value
                "client_id" -> target.clientId = value
                "client_secret" -> target.clientSecret = value
                "token" -> target.tokenJsonRaw = value
                "root_folder_id" -> target.rootFolderId = value
                "team_drive" -> if (target.rootFolderId.isNullOrBlank()) target.rootFolderId = value
            }
        }
    }
}

/**
 * Localhost loopback OAuth listener matching rclone's default `http://127.0.0.1:53682/` flow.
 * Allows Desktop / rclone OAuth Client IDs to complete sign-in in Chrome Custom Tabs and return directly to FlowBox.
 */
class RcloneLoopbackOAuthServer(
    private val expectedState: String,
    port: Int = DEFAULT_RCLONE_PORT,
    private val redirectUriProvider: (Int) -> String = { p -> "http://127.0.0.1:$p/" },
) : NanoHTTPD("127.0.0.1", port) {

    private val shutdownScheduler = Executors.newSingleThreadScheduledExecutor()

    override fun serve(session: IHTTPSession): Response {
        val code = session.parameters["code"]?.firstOrNull()?.trim()
        val error = session.parameters["error"]?.firstOrNull()?.trim()
        val state = session.parameters["state"]?.firstOrNull()?.trim()

        if (code.isNullOrBlank() && error.isNullOrBlank()) {
            return newFixedLengthResponse(
                Response.Status.OK,
                "text/html; charset=utf-8",
                "<html><body style='font-family:sans-serif;padding:24px;'><h3>FlowBox rclone OAuth 等待授權中</h3><p>請在瀏覽器完成 Google 登入授權。</p></body></html>",
            )
        }

        val stateValid = state != null && MessageDigest.isEqual(
            expectedState.toByteArray(Charsets.UTF_8),
            state.toByteArray(Charsets.UTF_8),
        )
        if (!stateValid) {
            GoogleOAuthCallbackBus.publishRedirect(
                code = null,
                error = "OAuth state 驗證不符，請重新授權",
                redirectUri = redirectUriProvider(listeningPort),
                state = state,
            )
            scheduleStop()
            return newFixedLengthResponse(
                Response.Status.FORBIDDEN,
                "text/html; charset=utf-8",
                "<html><body style='font-family:sans-serif;padding:24px;'><h3>授權驗證失敗 (State Mismatch)</h3></body></html>",
            )
        }

        GoogleOAuthCallbackBus.publishRedirect(
            code = code,
            error = error,
            redirectUri = redirectUriProvider(listeningPort),
            state = state,
        )
        scheduleStop()
        val bodyHtml = if (!code.isNullOrBlank()) {
            "<html><meta charset='utf-8'><body style='font-family:sans-serif;text-align:center;padding:36px;background:#F5EFE6;color:#3B281E;'><h2>✅ Google Drive 授權成功</h2><p>請關閉此分頁或切換回 <b>FlowBox</b>，權杖將自動匯入。</p></body></html>"
        } else {
            "<html><meta charset='utf-8'><body style='font-family:sans-serif;text-align:center;padding:36px;'><h2>授權未完成</h2><p>$error</p></body></html>"
        }
        return newFixedLengthResponse(Response.Status.OK, "text/html; charset=utf-8", bodyHtml)
    }

    private fun scheduleStop() {
        runCatching {
            shutdownScheduler.schedule({
                runCatching { stop() }
            }, 1200, TimeUnit.MILLISECONDS)
        }
    }

    override fun stop() {
        super.stop()
        runCatching { shutdownScheduler.shutdownNow() }
    }

    companion object {
        const val DEFAULT_RCLONE_PORT = 53682

        fun startWithFallback(expectedState: String): RcloneLoopbackOAuthServer? {
            runCatching {
                return RcloneLoopbackOAuthServer(expectedState, DEFAULT_RCLONE_PORT).apply {
                    start(5_000, false)
                }
            }
            return runCatching {
                RcloneLoopbackOAuthServer(expectedState, 0).apply {
                    start(5_000, false)
                }
            }.getOrNull()
        }
    }
}
