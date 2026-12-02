package com.piciado.incus_admin.core

import android.content.Context
import com.piciado.incus_admin.core.data.ServerRepository
import com.piciado.incus_admin.core.network.IncusApiClient
import com.piciado.incus_admin.core.network.IncusEventsManager
import com.piciado.incus_admin.core.network.IncusHttpClientFactory
import com.piciado.incus_admin.core.security.CertificateManager

class AppContainer private constructor(context: Context) {
    val certificateManager = CertificateManager(context)
    val httpClientFactory = IncusHttpClientFactory(certificateManager)
    val apiClient = IncusApiClient(httpClientFactory)
    val serverRepository = ServerRepository(context)
    val eventsManager = IncusEventsManager(apiClient)

    companion object {
        @Volatile
        private var instance: AppContainer? = null

        fun get(context: Context): AppContainer {
            return instance ?: synchronized(this) {
                instance ?: AppContainer(context.applicationContext).also { instance = it }
            }
        }
    }
}
