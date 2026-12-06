package com.flowbox.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.core.content.IntentCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.flowbox.core.designsystem.FlowBoxTheme
import com.flowbox.core.model.AppSettings
import com.flowbox.feature.downloads.DownloadFormatBottomSheet
import java.io.File

/**
 * Translucent Share Sheet & Magnet/Torrent receiver that opens the iOS glass format drawer
 * directly over the calling app without interrupting the user's browsing flow.
 */
class ShareReceiverActivity : ComponentActivity() {
    private var incomingTarget by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        incomingTarget = resolveIncomingTarget(intent)
        if (incomingTarget.isNullOrBlank()) {
            finish()
            return
        }

        val container = (application as FlowBoxApplication).appContainer
        setContent {
            val target = incomingTarget
            if (target.isNullOrBlank()) {
                finish()
                return@setContent
            }

            val settings by container.repositories.settings
                .observeSettings()
                .collectAsStateWithLifecycle(initialValue = AppSettings())

            FlowBoxTheme(
                preset = settings.themePreset,
                glassBlurIntensity = settings.glassBlurIntensity,
            ) {
                BackHandler { finish() }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.25f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { finish() },
                        ),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    DownloadFormatBottomSheet(
                        initialUrl = target,
                        appContainer = container,
                        onDismiss = { finish() },
                        onStarted = { finish() },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val resolved = resolveIncomingTarget(intent)
        if (resolved.isNullOrBlank()) {
            finish()
        } else {
            incomingTarget = resolved
        }
    }

    private fun resolveIncomingTarget(intent: Intent?): String? {
        if (intent == null) return null
        return when (intent.action) {
            Intent.ACTION_SEND -> {
                val extraText = intent.getStringExtra(Intent.EXTRA_TEXT)
                ShareIntentParser.extractFromSharedText(extraText)
                    ?: IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                        ?.let { resolveUriOrCopyTorrent(it, intent.type) }
            }

            Intent.ACTION_VIEW -> {
                val uri = intent.data ?: return null
                val dataString = intent.dataString?.trim()
                if (ShareIntentParser.isMagnetUri(dataString)) {
                    dataString
                } else {
                    resolveUriOrCopyTorrent(uri, intent.type)
                }
            }

            else -> null
        }
    }

    private fun resolveUriOrCopyTorrent(uri: Uri, mimeType: String?): String? {
        val raw = uri.toString().trim()
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme == "http" || scheme == "https") {
            return raw
        }
        if (scheme == "magnet") {
            return raw
        }
        if (scheme == "file" && ShareIntentParser.isTorrentReference(raw, mimeType)) {
            return uri.path
        }
        if (scheme == "content" && ShareIntentParser.isTorrentReference(raw, mimeType)) {
            return copyContentTorrentToCache(uri)
        }
        return null
    }

    private fun copyContentTorrentToCache(uri: Uri): String? {
        return runCatching {
            val dir = File(cacheDir, "shared_torrents").apply { mkdirs() }
            val outFile = File(dir, "shared_${System.currentTimeMillis()}.torrent")
            val maxBytes = 16L * 1024L * 1024L // 16 MiB cap for untrusted .torrent metadata
            contentResolver.openInputStream(uri)?.use { input ->
                outFile.outputStream().use { output ->
                    val buf = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        total += read
                        if (total > maxBytes) {
                            outFile.delete()
                            return@runCatching null
                        }
                        output.write(buf, 0, read)
                    }
                }
            } ?: return null
            outFile.absolutePath
        }.getOrNull()
    }
}
