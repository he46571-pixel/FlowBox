package com.flowbox.app

import android.app.Application
import com.flowbox.core.data.di.DefaultFlowBoxAppContainer
import com.flowbox.core.data.di.FlowBoxAppContainer
import com.flowbox.feature.cloud.FlowBoxCloudSyncBridge
import com.flowbox.feature.cloud.FlowBoxRemoteStreamBridge
import com.flowbox.feature.downloads.FlowBoxDownloadEngineBridge

class FlowBoxApplication : Application() {
    lateinit var appContainer: FlowBoxAppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        val container = DefaultFlowBoxAppContainer(this)
        container.downloadEngineBridge = FlowBoxDownloadEngineBridge(this, container)
        container.remoteStreamBridge = FlowBoxRemoteStreamBridge(this, container)
        container.cloudSyncBridge = FlowBoxCloudSyncBridge(this, container)
        appContainer = container
    }
}
