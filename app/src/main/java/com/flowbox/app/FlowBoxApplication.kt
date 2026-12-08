package com.flowbox.app

import android.app.Application
import com.flowbox.core.data.di.DefaultFlowBoxAppContainer
import com.flowbox.core.data.di.FlowBoxAppContainer
import com.flowbox.feature.cloud.FlowBoxCloudSyncBridge
import com.flowbox.feature.cloud.FlowBoxRemoteStreamBridge
import com.flowbox.feature.downloads.FlowBoxDownloadEngineBridge
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class FlowBoxApplication : Application() {
    lateinit var appContainer: FlowBoxAppContainer
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        val container = DefaultFlowBoxAppContainer(this)
        container.downloadEngineBridge = FlowBoxDownloadEngineBridge(this, container)
        container.remoteStreamBridge = FlowBoxRemoteStreamBridge(this, container)
        container.cloudSyncBridge = FlowBoxCloudSyncBridge(this, container)
        appContainer = container

        // 背景檢查 yt-dlp 新版（若設定已關閉或無網路會立即略過，不阻塞開啟）
        appScope.launch {
            runCatching { container.downloadEngineBridge.autoUpdateYtDlpIfEnabled() }
        }
    }
}
