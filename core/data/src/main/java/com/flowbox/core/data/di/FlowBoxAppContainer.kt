package com.flowbox.core.data.di

import android.content.Context
import com.flowbox.core.data.AutoArchiveRepository
import com.flowbox.core.data.BookmarkRepository
import com.flowbox.core.data.CloudSyncBridge
import com.flowbox.core.data.CloudTransferRepository
import com.flowbox.core.data.CookieRepository
import com.flowbox.core.data.DownloadEngineBridge
import com.flowbox.core.data.DownloadRepository
import com.flowbox.core.data.NoOpCloudSyncBridge
import com.flowbox.core.data.NoOpDownloadEngineBridge
import com.flowbox.core.data.NoOpRemoteStreamBridge
import com.flowbox.core.data.PlaybackHistoryRepository
import com.flowbox.core.data.RemoteAccountRepository
import com.flowbox.core.data.RemoteStreamBridge
import com.flowbox.core.data.SettingsRepository
import com.flowbox.core.data.db.FlowBoxDatabase
import com.flowbox.core.data.repository.InMemoryAutoArchiveRepository
import com.flowbox.core.data.repository.InMemoryBookmarkRepository
import com.flowbox.core.data.repository.InMemoryCloudTransferRepository
import com.flowbox.core.data.repository.InMemoryCookieRepository
import com.flowbox.core.data.repository.InMemoryDownloadRepository
import com.flowbox.core.data.repository.InMemoryPlaybackHistoryRepository
import com.flowbox.core.data.repository.InMemoryRemoteAccountRepository
import com.flowbox.core.data.repository.InMemorySettingsRepository
import com.flowbox.core.data.repository.RoomAutoArchiveRepository
import com.flowbox.core.data.repository.RoomBookmarkRepository
import com.flowbox.core.data.repository.RoomCloudTransferRepository
import com.flowbox.core.data.repository.RoomCookieRepository
import com.flowbox.core.data.repository.RoomDownloadRepository
import com.flowbox.core.data.repository.RoomPlaybackHistoryRepository
import com.flowbox.core.data.repository.RoomRemoteAccountRepository
import com.flowbox.core.data.repository.RoomSettingsRepository
import com.flowbox.core.data.security.EncryptedPrefsCredentialStore
import com.flowbox.core.data.security.InMemoryCredentialStore
import com.flowbox.core.data.security.SecureCredentialStore

interface FlowBoxRepositories {
    val downloads: DownloadRepository
    val settings: SettingsRepository
    val remoteAccounts: RemoteAccountRepository
    val autoArchive: AutoArchiveRepository
    val cookies: CookieRepository
    val bookmarks: BookmarkRepository
    val playbackHistory: PlaybackHistoryRepository
    val cloudTransfers: CloudTransferRepository
}

class DefaultFlowBoxRepositories(
    database: FlowBoxDatabase,
    credentialStore: SecureCredentialStore,
) : FlowBoxRepositories {
    override val downloads: DownloadRepository = RoomDownloadRepository(database.downloadTaskDao())
    override val settings: SettingsRepository = RoomSettingsRepository(database.appSettingsDao())
    override val remoteAccounts: RemoteAccountRepository =
        RoomRemoteAccountRepository(database.remoteAccountDao(), credentialStore)
    override val autoArchive: AutoArchiveRepository = RoomAutoArchiveRepository(database.autoArchiveRuleDao())
    override val cookies: CookieRepository = RoomCookieRepository(database.siteCookieDao(), credentialStore)
    override val bookmarks: BookmarkRepository = RoomBookmarkRepository(database.browserBookmarkDao())
    override val playbackHistory: PlaybackHistoryRepository =
        RoomPlaybackHistoryRepository(database.playbackHistoryDao())
    override val cloudTransfers: CloudTransferRepository =
        RoomCloudTransferRepository(database.cloudTransferDao())
}

class InMemoryFlowBoxRepositories(
    credentialStore: SecureCredentialStore = InMemoryCredentialStore(),
) : FlowBoxRepositories {
    override val downloads: DownloadRepository = InMemoryDownloadRepository()
    override val settings: SettingsRepository = InMemorySettingsRepository()
    override val remoteAccounts: RemoteAccountRepository =
        InMemoryRemoteAccountRepository(credentialStore = credentialStore)
    override val autoArchive: AutoArchiveRepository = InMemoryAutoArchiveRepository()
    override val cookies: CookieRepository = InMemoryCookieRepository()
    override val bookmarks: BookmarkRepository = InMemoryBookmarkRepository()
    override val playbackHistory: PlaybackHistoryRepository = InMemoryPlaybackHistoryRepository()
    override val cloudTransfers: CloudTransferRepository = InMemoryCloudTransferRepository()
}

/**
 * Manual constructor DI container shared across `:app` and all feature modules.
 * Avoids Dagger/Hilt kapt friction while keeping feature modules cleanly decoupled.
 */
interface FlowBoxAppContainer {
    val repositories: FlowBoxRepositories
    val credentialStore: SecureCredentialStore
    var downloadEngineBridge: DownloadEngineBridge
    var remoteStreamBridge: RemoteStreamBridge
    var cloudSyncBridge: CloudSyncBridge
}

class DefaultFlowBoxAppContainer(
    context: Context,
) : FlowBoxAppContainer {
    private val database: FlowBoxDatabase = FlowBoxDatabase.create(context)
    override val credentialStore: SecureCredentialStore = EncryptedPrefsCredentialStore(context)
    override val repositories: FlowBoxRepositories = DefaultFlowBoxRepositories(database, credentialStore)

    @Volatile
    override var downloadEngineBridge: DownloadEngineBridge = NoOpDownloadEngineBridge

    @Volatile
    override var remoteStreamBridge: RemoteStreamBridge = NoOpRemoteStreamBridge

    @Volatile
    override var cloudSyncBridge: CloudSyncBridge = NoOpCloudSyncBridge
}
