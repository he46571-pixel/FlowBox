package com.flowbox.feature.downloads

import com.flowbox.core.model.DownloadSourceType
import com.flowbox.core.model.MediaFormatOption
import com.flowbox.core.model.MediaInfo
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import java.util.Locale

internal object GoogleDriveLinkResolver {

    enum class DriveResourceKind {
        FILE,
        GOOGLE_DOC,
        GOOGLE_SHEET,
        GOOGLE_SLIDE,
        GOOGLE_DRAWING,
        FOLDER,
    }

    data class ParsedDriveLink(
        val id: String,
        val kind: DriveResourceKind,
        val originalUrl: String,
    )

    data class ResolvedDriveDownload(
        val downloadUrl: String,
        val fileName: String?,
        val contentLength: Long,
        val acceptsRanges: Boolean,
        val exportFormats: List<MediaFormatOption> = emptyList(),
    )

    private val FILE_PATH_REGEX = Regex("""/file/d/([A-Za-z0-9_-]{10,})""")
    private val DOCS_PATH_REGEX = Regex("""/(document|spreadsheets|presentation|drawings)/d/([A-Za-z0-9_-]{10,})""")
    private val FOLDER_PATH_REGEX = Regex("""/drive/(?:u/\d+/)?folders/([A-Za-z0-9_-]{10,})""")
    private val FORM_ACTION_REGEX = Regex("""<form[^>]*id=["']download-form["'][^>]*action=["']([^"']+)["']""", RegexOption.IGNORE_CASE)
    private val ANY_DRIVE_ACTION_REGEX = Regex("""<form[^>]*action=["'](https://drive[^"']+)["']""", RegexOption.IGNORE_CASE)
    private val HIDDEN_INPUT_REGEX = Regex("""<input[^>]*type=["']hidden["'][^>]*name=["']([^"']+)["'][^>]*value=["']([^"']*)["']""", RegexOption.IGNORE_CASE)
    private val HIDDEN_INPUT_REV_REGEX = Regex("""<input[^>]*name=["']([^"']+)["'][^>]*value=["']([^"']*)["'][^>]*type=["']hidden["']""", RegexOption.IGNORE_CASE)
    private val CONFIRM_HREF_REGEX = Regex("""confirm=([0-9A-Za-z_-]+)""")
    private val HTML_FILENAME_REGEX = Regex("""class=["']uc-name-size["'][^>]*>\s*<a[^>]*>([^<]+)</a>""", RegexOption.IGNORE_CASE)

    fun isGoogleDriveOrDocsUrl(url: String): Boolean {
        val host = runCatching { URI(url.trim()).host?.lowercase(Locale.ROOT) }.getOrNull() ?: return false
        return host == "drive.google.com" ||
            host == "drive.usercontent.google.com" ||
            host == "docs.google.com"
    }

    fun parseDriveLink(url: String): ParsedDriveLink? {
        val trimmed = url.trim()
        val uri = runCatching { URI(trimmed) }.getOrNull() ?: return null
        val host = uri.host?.lowercase(Locale.ROOT) ?: return null
        val path = uri.path.orEmpty()

        if (host == "docs.google.com") {
            val match = DOCS_PATH_REGEX.find(path) ?: return null
            val kind = when (match.groupValues[1].lowercase(Locale.ROOT)) {
                "document" -> DriveResourceKind.GOOGLE_DOC
                "spreadsheets" -> DriveResourceKind.GOOGLE_SHEET
                "presentation" -> DriveResourceKind.GOOGLE_SLIDE
                "drawings" -> DriveResourceKind.GOOGLE_DRAWING
                else -> return null
            }
            return ParsedDriveLink(id = match.groupValues[2], kind = kind, originalUrl = trimmed)
        }

        if (host == "drive.google.com" || host == "drive.usercontent.google.com") {
            FOLDER_PATH_REGEX.find(path)?.let { folderMatch ->
                return ParsedDriveLink(
                    id = folderMatch.groupValues[1],
                    kind = DriveResourceKind.FOLDER,
                    originalUrl = trimmed,
                )
            }
            FILE_PATH_REGEX.find(path)?.let { fileMatch ->
                return ParsedDriveLink(
                    id = fileMatch.groupValues[1],
                    kind = DriveResourceKind.FILE,
                    originalUrl = trimmed,
                )
            }
            val idParam = extractQueryParam(uri.rawQuery, "id")
            if (!idParam.isNullOrBlank() && idParam.matches(Regex("""[A-Za-z0-9_-]{10,}"""))) {
                return ParsedDriveLink(id = idParam, kind = DriveResourceKind.FILE, originalUrl = trimmed)
            }
        }
        return null
    }

    fun buildExportUrl(parsed: ParsedDriveLink, requestedContainer: String?): Pair<String, String> {
        val id = parsed.id
        return when (parsed.kind) {
            DriveResourceKind.GOOGLE_DOC -> when (requestedContainer?.lowercase(Locale.ROOT)) {
                "docx" -> "https://docs.google.com/document/d/$id/export?format=docx" to "docx"
                else -> "https://docs.google.com/document/d/$id/export?format=pdf" to "pdf"
            }
            DriveResourceKind.GOOGLE_SHEET -> when (requestedContainer?.lowercase(Locale.ROOT)) {
                "pdf" -> "https://docs.google.com/spreadsheets/d/$id/export?format=pdf" to "pdf"
                else -> "https://docs.google.com/spreadsheets/d/$id/export?format=xlsx" to "xlsx"
            }
            DriveResourceKind.GOOGLE_SLIDE -> when (requestedContainer?.lowercase(Locale.ROOT)) {
                "pptx" -> "https://docs.google.com/presentation/d/$id/export/pptx" to "pptx"
                else -> "https://docs.google.com/presentation/d/$id/export/pdf" to "pdf"
            }
            DriveResourceKind.GOOGLE_DRAWING -> "https://docs.google.com/drawings/d/$id/export/png" to "png"
            else -> "https://drive.google.com/uc?export=download&id=$id" to "bin"
        }
    }

    fun workspaceFormatOptions(kind: DriveResourceKind): List<MediaFormatOption> = when (kind) {
        DriveResourceKind.GOOGLE_DOC -> listOf(
            MediaFormatOption("gdrive_pdf", "匯出 PDF", "pdf", "Document", isQuickPreset = true),
            MediaFormatOption("gdrive_docx", "匯出 DOCX", "docx", "Word", isQuickPreset = true),
        )
        DriveResourceKind.GOOGLE_SHEET -> listOf(
            MediaFormatOption("gdrive_xlsx", "匯出 XLSX", "xlsx", "Excel", isQuickPreset = true),
            MediaFormatOption("gdrive_pdf", "匯出 PDF", "pdf", "Document", isQuickPreset = true),
        )
        DriveResourceKind.GOOGLE_SLIDE -> listOf(
            MediaFormatOption("gdrive_pdf", "匯出 PDF", "pdf", "Slides", isQuickPreset = true),
            MediaFormatOption("gdrive_pptx", "匯出 PPTX", "pptx", "PowerPoint", isQuickPreset = true),
        )
        DriveResourceKind.GOOGLE_DRAWING -> listOf(
            MediaFormatOption("gdrive_png", "匯出 PNG", "png", "Image", isQuickPreset = true),
        )
        else -> emptyList()
    }

    fun probeAsMediaInfo(
        client: OkHttpClient,
        url: String,
        cookieHeader: String?,
        customHeaders: Map<String, String>,
    ): MediaInfo {
        val parsed = parseDriveLink(url)
            ?: throw IOException("無法辨識此 Google 雲端連結格式：$url")

        if (parsed.kind == DriveResourceKind.FOLDER) {
            throw IOException("此為 Google 雲端資料夾連結：單檔下載器僅支援單一檔案或線上文件。請切換到「雲端」分頁掛載 Google Drive 即可下載整個資料夾。")
        }

        if (parsed.kind != DriveResourceKind.FILE) {
            val formats = workspaceFormatOptions(parsed.kind)
            return MediaInfo(
                url = url,
                title = "Google_Drive_${parsed.id.take(10)}",
                sourceType = DownloadSourceType.DIRECT_HTTP,
                availableFormats = formats,
            )
        }

        val resolved = resolveDownloadTarget(client, url, requestedContainer = null, cookieHeader = cookieHeader, customHeaders = customHeaders)
        val rawName = resolved.fileName?.takeIf { it.isNotBlank() } ?: "GoogleDrive_${parsed.id.take(12)}.bin"
        val cleanName = DownloadSecuritySanitizer.sanitizeFileName(rawName, fallbackExt = "bin")
        val ext = cleanName.substringAfterLast('.', "bin").lowercase(Locale.ROOT).ifBlank { "bin" }
        val fmt = MediaFormatOption(
            id = "direct_$ext",
            label = "原始檔案 ${ext.uppercase(Locale.ROOT)}",
            container = ext,
            resolutionLabel = "Google Drive",
            estimatedBytes = resolved.contentLength.takeIf { it > 0L },
            isQuickPreset = true,
        )
        return MediaInfo(
            url = url,
            title = cleanName,
            sourceType = DownloadSourceType.DIRECT_HTTP,
            availableFormats = listOf(fmt),
        )
    }

    fun resolveDownloadTarget(
        client: OkHttpClient,
        rawUrl: String,
        requestedContainer: String?,
        cookieHeader: String?,
        customHeaders: Map<String, String>,
    ): ResolvedDriveDownload {
        val parsed = parseDriveLink(rawUrl)
            ?: throw IOException("無效的 Google 雲端連結：$rawUrl")
        if (parsed.kind == DriveResourceKind.FOLDER) {
            throw IOException("此為 Google 雲端資料夾連結，請改由「雲端空間」掛載 Google Drive 後使用「下載整個資料夾」。")
        }

        val (initialUrl, fallbackExt) = if (parsed.kind != DriveResourceKind.FILE) {
            buildExportUrl(parsed, requestedContainer)
        } else {
            "https://drive.usercontent.google.com/download?id=${parsed.id}&export=download&confirm=t" to "bin"
        }

        val candidates = if (parsed.kind == DriveResourceKind.FILE) {
            listOf(initialUrl, "https://drive.google.com/uc?export=download&id=${parsed.id}")
        } else {
            listOf(initialUrl)
        }

        var lastError: Throwable? = null
        for (candidateUrl in candidates) {
            val attempt = runCatching {
                inspectOrConfirmDriveResponse(client, candidateUrl, parsed.id, fallbackExt, cookieHeader, customHeaders)
            }
            if (attempt.isSuccess) return attempt.getOrThrow()
            lastError = attempt.exceptionOrNull()
        }
        throw (lastError ?: IOException("無法取得 Google 雲端檔案下載串流"))
    }

    private fun inspectOrConfirmDriveResponse(
        client: OkHttpClient,
        targetUrl: String,
        fileId: String,
        fallbackExt: String,
        cookieHeader: String?,
        customHeaders: Map<String, String>,
    ): ResolvedDriveDownload {
        val probeReq = buildGetRequest(targetUrl, cookieHeader, customHeaders)
        client.newCall(probeReq).execute().use { resp ->
            val finalUrl = resp.request.url.toString()
            val finalHost = resp.request.url.host.lowercase(Locale.ROOT)
            if (finalHost.contains("accounts.google.com")) {
                throw IOException("此 Google 雲端檔案需要登入權限，請先在「瀏覽器」分頁登入 Google 後重試。")
            }
            if (!resp.isSuccessful) {
                throw IOException("Google 雲端回應錯誤 (${resp.code})")
            }
            val contentType = resp.header("Content-Type").orEmpty().lowercase(Locale.ROOT)
            val dispositionName = parseContentDisposition(resp.header("Content-Disposition"))
            if (!contentType.startsWith("text/html")) {
                val contentLength = resp.header("Content-Length")?.toLongOrNull() ?: -1L
                val acceptRanges = resp.header("Accept-Ranges")?.equals("bytes", ignoreCase = true) == true
                return ResolvedDriveDownload(
                    downloadUrl = finalUrl,
                    fileName = dispositionName ?: "GoogleDrive_${fileId.take(12)}.$fallbackExt",
                    contentLength = contentLength,
                    acceptsRanges = acceptRanges,
                )
            }

            // Google Drive returned an HTML page (usually virus-scan confirmation for >100MB files or access denied)
            val html = readHtmlPrefix(resp)
            if (html.contains("Sign in", ignoreCase = true) ||
                html.contains("You need access", ignoreCase = true) ||
                html.contains("需要存取權", ignoreCase = true)
            ) {
                throw IOException("無權存取此 Google 雲端檔案，請將檔案設為「知道連結的任何人皆可查看」或先於瀏覽器登入 Google。")
            }

            val confirmedUrl = extractConfirmedDownloadUrl(html, fileId)
                ?: throw IOException("Google 雲端回傳網頁而非檔案（可能檔案過大、已達下載上限或權限不足）。")
            val htmlName = HTML_FILENAME_REGEX.find(html)?.groupValues?.getOrNull(1)?.trim()

            // Verify confirmed URL headers briefly
            val headReq = Request.Builder().url(confirmedUrl).head().apply {
                if (!cookieHeader.isNullOrBlank()) addHeader("Cookie", cookieHeader)
            }.build()
            var confirmedLength = -1L
            var confirmedRanges = false
            var confirmedDispositionName = htmlName
            runCatching {
                client.newCall(headReq).execute().use { headResp ->
                    if (headResp.isSuccessful) {
                        confirmedLength = headResp.header("Content-Length")?.toLongOrNull() ?: -1L
                        confirmedRanges = headResp.header("Accept-Ranges")?.equals("bytes", ignoreCase = true) == true
                        parseContentDisposition(headResp.header("Content-Disposition"))?.let {
                            confirmedDispositionName = it
                        }
                    }
                }
            }
            return ResolvedDriveDownload(
                downloadUrl = confirmedUrl,
                fileName = confirmedDispositionName ?: "GoogleDrive_${fileId.take(12)}.$fallbackExt",
                contentLength = confirmedLength,
                acceptsRanges = confirmedRanges,
            )
        }
    }

    internal fun extractConfirmedDownloadUrl(html: String, fileId: String): String? {
        val action = FORM_ACTION_REGEX.find(html)?.groupValues?.getOrNull(1)
            ?: ANY_DRIVE_ACTION_REGEX.find(html)?.groupValues?.getOrNull(1)
        if (!action.isNullOrBlank()) {
            val baseHttp = action.replace("&amp;", "&").toHttpUrlOrNull()
            if (baseHttp != null) {
                val builder = baseHttp.newBuilder()
                val seenParams = mutableSetOf<String>()
                (HIDDEN_INPUT_REGEX.findAll(html) + HIDDEN_INPUT_REV_REGEX.findAll(html)).forEach { match ->
                    val name = match.groupValues[1]
                    val value = match.groupValues[2]
                    if (seenParams.add(name)) {
                        builder.setQueryParameter(name, value)
                    }
                }
                if ("id" !in seenParams) builder.setQueryParameter("id", fileId)
                if ("export" !in seenParams) builder.setQueryParameter("export", "download")
                if ("confirm" !in seenParams) builder.setQueryParameter("confirm", "t")
                return builder.build().toString()
            }
        }

        val confirmToken = CONFIRM_HREF_REGEX.find(html)?.groupValues?.getOrNull(1)
        if (!confirmToken.isNullOrBlank()) {
            return "https://drive.usercontent.google.com/download?id=$fileId&export=download&confirm=$confirmToken"
        }
        return null
    }

    private fun readHtmlPrefix(resp: okhttp3.Response): String {
        val stream = resp.body?.byteStream() ?: return ""
        val buf = ByteArray(256 * 1024)
        var total = 0
        while (total < buf.size) {
            val read = stream.read(buf, total, buf.size - total)
            if (read <= 0) break
            total += read
        }
        return String(buf, 0, total, Charsets.UTF_8)
    }

    private fun buildGetRequest(
        url: String,
        cookieHeader: String?,
        customHeaders: Map<String, String>,
    ): Request = Request.Builder().url(url).get().apply {
        addHeader("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36")
        if (!cookieHeader.isNullOrBlank()) addHeader("Cookie", cookieHeader)
        customHeaders.forEach { (k, v) ->
            DownloadSecuritySanitizer.sanitizeHeaderPair(k, v)?.let { (safeK, safeV) ->
                addHeader(safeK, safeV)
            }
        }
    }.build()

    private fun parseContentDisposition(header: String?): String? {
        if (header.isNullOrBlank()) return null
        val match = Regex("""filename\*?=(?:UTF-8'')?"?([^";]+)"?""", RegexOption.IGNORE_CASE).find(header)
        val raw = match?.groupValues?.getOrNull(1)?.trim() ?: return null
        return runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
    }

    private fun extractQueryParam(rawQuery: String?, key: String): String? {
        if (rawQuery.isNullOrBlank()) return null
        return rawQuery.split('&').firstNotNullOfOrNull { pair ->
            val k = pair.substringBefore('=')
            if (k == key) {
                val v = pair.substringAfter('=', "")
                runCatching { URLDecoder.decode(v, "UTF-8") }.getOrDefault(v)
            } else {
                null
            }
        }
    }
}
