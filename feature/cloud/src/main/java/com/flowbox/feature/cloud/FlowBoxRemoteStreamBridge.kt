package com.flowbox.feature.cloud

import android.content.Context
import com.flowbox.core.data.RemoteStreamBridge
import com.flowbox.core.data.di.FlowBoxAppContainer
import com.flowbox.core.model.PlaybackItem
import com.flowbox.core.model.PlaybackSourceType
import com.flowbox.core.model.RemoteFileItem
import com.flowbox.core.model.SubtitleTrack
import com.flowbox.feature.cloud.provider.CloudPathUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class FlowBoxRemoteStreamBridge(
    private val context: Context,
    private val appContainer: FlowBoxAppContainer,
) : RemoteStreamBridge {

    init {
        CloudServiceLocator.registerAppContainer(appContainer)
    }

    override suspend fun resolveStreamUrl(accountId: String, remotePath: String): Result<String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val account = appContainer.repositories.remoteAccounts.getAccountById(accountId)
                    ?: throw IllegalArgumentException("Remote account not found: $accountId")
                val normalizedPath = CloudPathUtils.normalizeRemotePath(remotePath)
                val proxy = CloudServiceLocator.getOrStartStreamProxy(appContainer)
                proxy.buildStreamUrl(account.id, normalizedPath)
            }
        }

    override suspend fun listSiblingVideos(accountId: String, remotePath: String): Result<List<PlaybackItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val account = appContainer.repositories.remoteAccounts.getAccountById(accountId)
                    ?: throw IllegalArgumentException("Remote account not found: $accountId")
                val credentials = appContainer.repositories.remoteAccounts.getCredentials(accountId)
                val provider = CloudServiceLocator.getOrCreateProviderRegistry(appContainer)
                    .providerFor(account.protocol)
                val normalizedTarget = CloudPathUtils.normalizeRemotePath(remotePath)
                val parentDir = CloudPathUtils.parentRemotePath(normalizedTarget)
                val entries = provider.listFiles(account, credentials, parentDir).getOrThrow()
                val proxy = CloudServiceLocator.getOrStartStreamProxy(appContainer)
                val positionLookup: suspend (String) -> Long = { itemId ->
                    appContainer.repositories.playbackHistory.getLastPosition(itemId)
                }
                RemoteEpisodeHelper.buildSiblingPlaybackItems(
                    accountId = account.id,
                    targetRemotePath = normalizedTarget,
                    entries = entries,
                    urlBuilder = { path -> proxy.buildStreamUrl(account.id, path) },
                    lastPositionLookup = positionLookup,
                )
            }
        }
}

internal object RemoteEpisodeHelper {

    suspend fun buildSiblingPlaybackItems(
        accountId: String,
        targetRemotePath: String,
        entries: List<RemoteFileItem>,
        urlBuilder: (remotePath: String) -> String,
        lastPositionLookup: suspend (itemId: String) -> Long = { 0L },
    ): List<PlaybackItem> {
        val normalizedTarget = CloudPathUtils.normalizeRemotePath(targetRemotePath)
        val videos = entries
            .filter { entry ->
                !entry.isDirectory && (
                    CloudPathUtils.isVideoFile(entry.name, entry.mimeType) ||
                        (entry.remotePath == normalizedTarget && !CloudPathUtils.isAudioFile(entry.name, entry.mimeType))
                    )
            }
            .sortedWith { a, b -> naturalCompare(a.name, b.name) }

        val subtitles = entries.filter { !it.isDirectory && CloudPathUtils.isSubtitleFile(it.name) }

        return videos.map { video ->
            val videoStem = video.name.substringBeforeLast('.')
            val sidecarSubs = subtitles
                .filter { sub -> isSubtitleStemMatch(videoStem, sub.name.substringBeforeLast('.')) }
                .sortedWith { s1, s2 ->
                    val lenCmp = s1.name.length.compareTo(s2.name.length)
                    if (lenCmp != 0) lenCmp else naturalCompare(s1.name, s2.name)
                }
                .map { sub ->
                    SubtitleTrack(
                        id = "remote_sub_${sub.id}",
                        label = sub.name,
                        language = CloudPathUtils.inferSubtitleLanguage(sub.name),
                        uri = urlBuilder(sub.remotePath),
                        isEmbedded = false,
                    )
                }

            PlaybackItem(
                id = video.id,
                title = video.name,
                uri = urlBuilder(video.remotePath),
                sourceType = PlaybackSourceType.REMOTE_STREAM,
                mimeType = video.mimeType ?: CloudPathUtils.inferMimeType(video.name),
                lastPositionMillis = lastPositionLookup(video.id),
                subtitleTracks = sidecarSubs,
                remoteAccountId = accountId,
                remotePath = video.remotePath,
                thumbnailUrl = video.thumbnailUrl,
            )
        }
    }

    fun isSubtitleStemMatch(videoStem: String, subtitleStem: String): Boolean {
        if (videoStem.isEmpty() || subtitleStem.isEmpty()) return false
        if (subtitleStem.equals(videoStem, ignoreCase = true)) return true
        if (!subtitleStem.startsWith(videoStem, ignoreCase = true)) return false
        val boundary = subtitleStem[videoStem.length]
        return boundary == '.' || boundary == '_' || boundary == '-' ||
            boundary == ' ' || boundary == '[' || boundary == '('
    }

    fun naturalCompare(a: String, b: String): Int {
        var ia = 0
        var ib = 0
        val lenA = a.length
        val lenB = b.length

        while (ia < lenA && ib < lenB) {
            val ca = a[ia]
            val cb = b[ib]
            val isDigitA = ca in '0'..'9'
            val isDigitB = cb in '0'..'9'

            if (isDigitA && isDigitB) {
                val startA = ia
                val startB = ib
                while (ia < lenA && a[ia] in '0'..'9') ia++
                while (ib < lenB && b[ib] in '0'..'9') ib++

                val numA = a.substring(startA, ia)
                val numB = b.substring(startB, ib)
                val trimmedA = numA.trimStart('0')
                val trimmedB = numB.trimStart('0')

                if (trimmedA.length != trimmedB.length) {
                    return trimmedA.length.compareTo(trimmedB.length)
                }
                val valCmp = trimmedA.compareTo(trimmedB)
                if (valCmp != 0) return valCmp
                if (numA.length != numB.length) {
                    return numA.length.compareTo(numB.length)
                }
            } else if (isDigitA != isDigitB) {
                return if (isDigitA) -1 else 1
            } else {
                val lowerCmp = ca.lowercaseChar().compareTo(cb.lowercaseChar())
                if (lowerCmp != 0) return lowerCmp
                ia++
                ib++
            }
        }
        return (lenA - ia).compareTo(lenB - ib)
    }
}
