package com.shuto.happyvalley.niopowerswapassist.di

import android.content.Context
import com.shuto.happyvalley.niopowerswapassist.core.database.AppDatabase
import com.shuto.happyvalley.niopowerswapassist.core.network.BackendApiClient
import com.shuto.happyvalley.niopowerswapassist.core.network.BackendEventStreamClient
import com.shuto.happyvalley.niopowerswapassist.core.security.BackendConfigStore
import com.shuto.happyvalley.niopowerswapassist.data.AppRepository

class AppContainer(context: Context) {
    private val appContext = context.applicationContext

    val configStore: BackendConfigStore by lazy { BackendConfigStore(appContext) }
    val database: AppDatabase by lazy { AppDatabase.build(appContext) }
    val apiClient: BackendApiClient by lazy {
        BackendApiClient(configProvider = { configStore.currentConfig() })
    }
    val streamClient: BackendEventStreamClient by lazy { BackendEventStreamClient() }

    val repository: AppRepository by lazy {
        AppRepository(
            context = appContext,
            configStore = configStore,
            apiClient = apiClient,
            streamClient = streamClient,
            cacheDao = database.cachedPayloadDao(),
            savedPoiDao = database.savedPoiDao(),
            manualStationDao = database.manualStationDao(),
            vehicleSnapshotDao = database.vehicleSnapshotDao()
        )
    }
}
