package com.flowbox.feature.browser

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONTokener
import java.io.File
import java.net.URI
import java.util.Locale
import java.util.concurrent.TimeUnit

data class RawExtractedImage(
    val url: String,
    val srcset: String = "",
    val width: Int = 0,
    val height: Int = 0,
    val alt: String = "",
)

data class GrabbedImageItem(
    val id: String,
    val url: String,
    val width: Int = 0,
    val height: Int = 0,
    val alt: String = "",
    val selected: Boolean = true,
)

data class ImageBatchSaveResult(
    val savedCount: Int,
    val failedCount: Int,
)

/**
 * Pure Kotlin image URL extraction, srcset selection, and icon/tracker filtering helpers.
 */
object BrowserImageFilter {
    const val MIN_IMAGE_DIMENSION_PX = 150

    const val IMAGE_EXTRACTION_JS = """
        (function() {
          try {
            var out = [];
            var imgs = document.querySelectorAll('img');
            var limit = Math.min(imgs.length, 250);
            for (var i = 0; i < limit; i++) {
              var img = imgs[i];
              var natW = img.naturalWidth || 0;
              var natH = img.naturalHeight || 0;
              var attrW = parseInt(img.getAttribute('width') || '0', 10) || 0;
              var attrH = parseInt(img.getAttribute('height') || '0', 10) || 0;
              var rect = img.getBoundingClientRect ? img.getBoundingClientRect() : { width: 0, height: 0 };
              if (img.complete && natW > 0 && (natW < 150 || natH < 150)) continue;
              if (natW === 0 && ((attrW > 0 && attrW < 150) || (attrH > 0 && attrH < 150))) continue;
              if (natW === 0 && rect.width > 0 && rect.height > 0 && (rect.width < 150 || rect.height < 150)) continue;

              var rawSrc = img.currentSrc || img.getAttribute('src') || img.getAttribute('data-src') || img.getAttribute('data-original') || img.getAttribute('data-lazy-src') || '';
              var srcset = img.getAttribute('srcset') || img.getAttribute('data-srcset') || '';
              if (!srcset && img.parentElement && img.parentElement.tagName === 'PICTURE') {
                var sources = img.parentElement.querySelectorAll('source[srcset]');
                if (sources.length > 0) {
                  srcset = sources[0].getAttribute('srcset') || '';
                }
              }
              var resolvedUrl = '';
              if (rawSrc) {
                try { resolvedUrl = new URL(rawSrc, window.location.href).href; } catch (e) { resolvedUrl = rawSrc; }
              }
              out.push({
                url: resolvedUrl,
                srcset: srcset,
                width: natW > 0 ? natW : attrW,
                height: natH > 0 ? natH : attrH,
                alt: (img.getAttribute('alt') || '').slice(0, 100)
              });
            }
            return JSON.stringify(out);
          } catch (err) {
            return '[]';
          }
        })();
    """

    private val ICON_EXTENSIONS = setOf("svg", "ico", "cur")

    private val TINY_BADGE_OR_TRACKER_PATTERNS = listOf(
        Regex("""(^|[./_-])(favicon|apple-touch-icon|1x1|spacer|blank|beacon|pixel|sprite|emoticon|smilies)([./_-]|$)""", RegexOption.IGNORE_CASE),
        Regex("""(^|/)((icons?|badges?|emoji)s?)(/|$)""", RegexOption.IGNORE_CASE),
        Regex("""(?:^|[^0-9])(1[0-9]|2[0-9]|3[0-9]|4[0-9]|5[0-9]|6[0-9]|7[0-9]|8[0-9]|9[0-9]|1[0-4][0-9])x\1(?:[^0-9]|$)"""),
    )

    private val QUERY_SMALL_DIM_REGEX = Regex("""(?:^|&)(?:w|width|h|height|size)=(\d+)(?:&|$)""", RegexOption.IGNORE_CASE)

    private val SRCSET_TOKEN_SPLIT_REGEX = Regex("""(?<=\d[wx])\s*,\s*|,\s+""", RegexOption.IGNORE_CASE)
    private val SRCSET_DESCRIPTOR_REGEX = Regex("""^(\S+)(?:\s+(\d+(?:\.\d+)?)(w|x))?$""", RegexOption.IGNORE_CASE)

    fun resolveImageUrl(rawUrl: String?, baseUrl: String?): String? {
        val trimmed = rawUrl?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val lower = trimmed.lowercase(Locale.ROOT)
        if (lower.startsWith("data:") ||
            lower.startsWith("blob:") ||
            lower.startsWith("javascript:") ||
            lower.startsWith("file:") ||
            lower.startsWith("about:")
        ) {
            return null
        }

        val resolved = when {
            trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            trimmed.startsWith("//") -> {
                val scheme = baseUrl
                    ?.let { runCatching { URI(it).scheme }.getOrNull() }
                    ?.takeIf { it.equals("http", ignoreCase = true) || it.equals("https", ignoreCase = true) }
                    ?: "https"
                "$scheme:$trimmed"
            }
            !baseUrl.isNullOrBlank() -> {
                runCatching { URI(baseUrl).resolve(trimmed).toString() }.getOrNull()
            }
            else -> null
        } ?: return null

        return resolved.takeIf { BrowserUrlFormatter.isAllowedWebViewUrl(it) }
    }

    fun pickBestSrcsetUrl(srcset: String?, baseUrl: String?): String? {
        val raw = srcset?.trim().orEmpty()
        if (raw.isEmpty()) return null

        var bestUrl: String? = null
        var bestScore = -1.0

        val entries = raw.split(SRCSET_TOKEN_SPLIT_REGEX)
        for (entry in entries) {
            val token = entry.trim()
            if (token.isEmpty()) continue
            val match = SRCSET_DESCRIPTOR_REGEX.matchEntire(token) ?: continue
            val candidateRaw = match.groupValues[1]
            val resolved = resolveImageUrl(candidateRaw, baseUrl) ?: continue
            val value = match.groupValues[2].toDoubleOrNull()
            val unit = match.groupValues[3].lowercase(Locale.ROOT)
            val score = when {
                value != null && unit == "w" -> value
                value != null && unit == "x" -> value * 1000.0
                else -> 1.0
            }
            if (score >= bestScore) {
                bestScore = score
                bestUrl = resolved
            }
        }
        return bestUrl
    }

    fun isTinyBadgeOrTracker(
        url: String,
        width: Int,
        height: Int,
        alt: String = "",
        minDimensionPx: Int = MIN_IMAGE_DIMENSION_PX,
    ): Boolean {
        if ((width > 0 && width < minDimensionPx) || (height > 0 && height < minDimensionPx)) {
            return true
        }
        if (BrowserAdBlocker.shouldBlockRequest(url, isForMainFrame = false)) {
            return true
        }

        val parsed = runCatching { URI(url) }.getOrNull() ?: return true
        val path = parsed.rawPath?.lowercase(Locale.ROOT).orEmpty()
        val ext = path.substringAfterLast('/', "").substringAfterLast('.', "")
        if (ext in ICON_EXTENSIONS) return true

        val query = parsed.rawQuery?.lowercase(Locale.ROOT).orEmpty()
        val hasKnownLargeDimensions = width >= minDimensionPx && height >= minDimensionPx
        if (!hasKnownLargeDimensions) {
            if (TINY_BADGE_OR_TRACKER_PATTERNS.any { it.containsMatchIn(path) }) {
                return true
            }
            val smallDimMatch = QUERY_SMALL_DIM_REGEX.find(query)
            val queryDim = smallDimMatch?.groupValues?.getOrNull(1)?.toIntOrNull()
            if (queryDim != null && queryDim in 1 until minDimensionPx) {
                return true
            }
        } else {
            // Even when dimensions are reported, reject explicit 1x1 / pixel / beacon trackers
            if (path.contains("1x1") || path.contains("pixel") || path.contains("beacon")) {
                return true
            }
        }

        val lowerAlt = alt.trim().lowercase(Locale.ROOT)
        if (!hasKnownLargeDimensions && (lowerAlt == "badge" || lowerAlt == "icon" || lowerAlt == "emoji")) {
            return true
        }
        return false
    }

    fun filterAndNormalizeImages(
        candidates: List<RawExtractedImage>,
        pageUrl: String?,
        minDimensionPx: Int = MIN_IMAGE_DIMENSION_PX,
    ): List<GrabbedImageItem> {
        val byCanonicalUrl = LinkedHashMap<String, GrabbedImageItem>()

        for (candidate in candidates) {
            val fromSrcset = pickBestSrcsetUrl(candidate.srcset, pageUrl)
            val fromSrc = resolveImageUrl(candidate.url, pageUrl)
            val chosenUrl = fromSrcset ?: fromSrc ?: continue

            if (isTinyBadgeOrTracker(
                    url = chosenUrl,
                    width = candidate.width,
                    height = candidate.height,
                    alt = candidate.alt,
                    minDimensionPx = minDimensionPx,
                )
            ) {
                continue
            }

            val canonicalKey = chosenUrl.substringBefore('#')
            val existing = byCanonicalUrl[canonicalKey]
            val area = candidate.width.toLong() * candidate.height.toLong()
            val existingArea = existing?.let { it.width.toLong() * it.height.toLong() } ?: -1L
            if (existing == null || area > existingArea) {
                byCanonicalUrl[canonicalKey] = GrabbedImageItem(
                    id = "img_${canonicalKey.hashCode().toUInt()}_${byCanonicalUrl.size}",
                    url = chosenUrl,
                    width = candidate.width,
                    height = candidate.height,
                    alt = candidate.alt,
                    selected = true,
                )
            }
        }

        return byCanonicalUrl.values.toList()
    }

    fun inferFileExtension(url: String, contentType: String?): String {
        val mime = contentType?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
        when (mime) {
            "image/jpeg", "image/jpg" -> return "jpg"
            "image/png" -> return "png"
            "image/webp" -> return "webp"
            "image/gif" -> return "gif"
            "image/avif" -> return "avif"
            "image/bmp" -> return "bmp"
        }
        val pathExt = runCatching { URI(url).rawPath }.getOrNull()
            ?.substringAfterLast('/', "")
            ?.substringAfterLast('.', "")
            ?.lowercase(Locale.ROOT)
        if (pathExt != null && pathExt in setOf("jpg", "jpeg", "png", "webp", "gif", "avif", "bmp")) {
            return if (pathExt == "jpeg") "jpg" else pathExt
        }
        return "jpg"
    }

    fun inferMimeType(extension: String): String = when (extension.lowercase(Locale.ROOT)) {
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "avif" -> "image/avif"
        "bmp" -> "image/bmp"
        else -> "image/jpeg"
    }
}

/**
 * Android WebView JS payload parser & MediaStore saver for Pictures/FlowBox.
 */
object BrowserImageDownloader {
    private const val MAX_IMAGE_BYTES = 50L * 1024L * 1024L

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    fun parseJsImagesPayload(rawJsResult: String?, pageUrl: String?): List<GrabbedImageItem> {
        val trimmed = rawJsResult?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed == "null") return emptyList()

        val jsonText = runCatching {
            val tokenerValue = JSONTokener(trimmed).nextValue()
            when (tokenerValue) {
                is String -> tokenerValue
                is JSONArray -> tokenerValue.toString()
                else -> "[]"
            }
        }.getOrNull() ?: return emptyList()

        val array = runCatching { JSONArray(jsonText) }.getOrNull() ?: return emptyList()
        val rawList = ArrayList<RawExtractedImage>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            rawList += RawExtractedImage(
                url = obj.optString("url"),
                srcset = obj.optString("srcset"),
                width = obj.optInt("width", 0),
                height = obj.optInt("height", 0),
                alt = obj.optString("alt"),
            )
        }
        return BrowserImageFilter.filterAndNormalizeImages(rawList, pageUrl)
    }

    suspend fun saveImagesToGallery(
        context: Context,
        images: List<GrabbedImageItem>,
        pageUrl: String?,
        userAgent: String?,
        cookieResolver: suspend (String) -> String?,
    ): ImageBatchSaveResult = withContext(Dispatchers.IO) {
        var saved = 0
        var failed = 0
        val stamp = System.currentTimeMillis()

        images.forEachIndexed { index, item ->
            val ok = runCatching {
                saveSingleImage(
                    context = context,
                    imageUrl = item.url,
                    pageUrl = pageUrl,
                    userAgent = userAgent,
                    cookieHeader = cookieResolver(item.url),
                    displayBaseName = "FlowBox_${stamp}_${index + 1}",
                )
            }.getOrDefault(false)
            if (ok) saved += 1 else failed += 1
        }
        ImageBatchSaveResult(savedCount = saved, failedCount = failed)
    }

    private fun saveSingleImage(
        context: Context,
        imageUrl: String,
        pageUrl: String?,
        userAgent: String?,
        cookieHeader: String?,
        displayBaseName: String,
    ): Boolean {
        if (!BrowserUrlFormatter.isAllowedWebViewUrl(imageUrl)) return false

        val requestBuilder = Request.Builder()
            .url(imageUrl)
            .header("Accept", "image/avif,image/webp,image/apng,image/*,*/*;q=0.8")
        if (!userAgent.isNullOrBlank()) {
            requestBuilder.header("User-Agent", userAgent)
        }
        if (!pageUrl.isNullOrBlank() && BrowserUrlFormatter.isAllowedWebViewUrl(pageUrl)) {
            requestBuilder.header("Referer", pageUrl)
        }
        if (!cookieHeader.isNullOrBlank()) {
            requestBuilder.header("Cookie", cookieHeader)
        }

        httpClient.newCall(requestBuilder.build()).execute().use { response ->
            if (!response.isSuccessful) return false
            val contentType = response.header("Content-Type")
            if (contentType != null && contentType.startsWith("text/", ignoreCase = true)) {
                return false
            }
            val body = response.body ?: return false
            val contentLength = body.contentLength()
            if (contentLength > MAX_IMAGE_BYTES) return false

            val ext = BrowserImageFilter.inferFileExtension(imageUrl, contentType)
            val mime = BrowserImageFilter.inferMimeType(ext)
            val fileName = "$displayBaseName.$ext"

            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                saveViaMediaStoreQ(context, fileName, mime, body.byteStream())
            } else {
                saveViaLegacyPicturesDir(context, fileName, mime, body.byteStream())
            }
        }
    }

    private fun saveViaMediaStoreQ(
        context: Context,
        fileName: String,
        mimeType: String,
        inputStream: java.io.InputStream,
    ): Boolean {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, mimeType)
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/FlowBox")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
        return try {
            val copiedBytes = resolver.openOutputStream(uri)?.use { output ->
                copyWithLimit(inputStream, output, MAX_IMAGE_BYTES)
            } ?: -1L
            if (copiedBytes <= 0L) {
                resolver.delete(uri, null, null)
                false
            } else {
                val doneValues = ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }
                resolver.update(uri, doneValues, null, null)
                true
            }
        } catch (t: Throwable) {
            runCatching { resolver.delete(uri, null, null) }
            false
        }
    }

    @Suppress("DEPRECATION")
    private fun saveViaLegacyPicturesDir(
        context: Context,
        fileName: String,
        mimeType: String,
        inputStream: java.io.InputStream,
    ): Boolean {
        val picturesDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
        val targetDir = File(picturesDir, "FlowBox").apply { mkdirs() }
        val targetFile = File(targetDir, fileName)
        val copiedBytes = targetFile.outputStream().use { output ->
            copyWithLimit(inputStream, output, MAX_IMAGE_BYTES)
        }
        if (copiedBytes <= 0L) {
            targetFile.delete()
            return false
        }
        MediaScannerConnection.scanFile(
            context,
            arrayOf(targetFile.absolutePath),
            arrayOf(mimeType),
            null,
        )
        return true
    }

    private fun copyWithLimit(
        input: java.io.InputStream,
        output: java.io.OutputStream,
        maxBytes: Long,
    ): Long {
        val buf = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buf)
            if (read <= 0) break
            total += read
            if (total > maxBytes) return -1L
            output.write(buf, 0, read)
        }
        output.flush()
        return total
    }
}
