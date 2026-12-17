package com.shuto.happyvalley.niopowerswapassist.core.widgets

import android.content.Context
import androidx.glance.appwidget.updateAll
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.shuto.happyvalley.niopowerswapassist.NioAssistApplication
import com.shuto.happyvalley.niopowerswapassist.core.notifications.LiveProgressNotifier
import java.util.concurrent.TimeUnit

class WidgetRefreshWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as NioAssistApplication
        val repo = app.container.repository
        val config = repo.configStore.currentConfig()
        val mode = repo.configStore.currentBackendMode()
        val direct = repo.configStore.currentDirectConfig()
        val configured = if (mode == com.shuto.happyvalley.niopowerswapassist.core.security.BackendMode.REMOTE) {
            config.isConfigured
        } else {
            direct.isConfigured
        }
        if (configured) {
            runCatching { repo.refreshVehicleAndOrders() }
            runCatching { repo.refreshCurrentStation() }
            LiveProgressNotifier(applicationContext).update(
                dashboard = repo.dashboard.value,
                activeOrders = repo.activeOrders.value,
                chargedEnergyKwh = repo.chargingCurrent.value?.energyKwh
            )
        }
        runCatching { VehicleStatusWidget().updateAll(applicationContext) }
        runCatching { StationStatusWidget().updateAll(applicationContext) }
        return Result.success()
    }

    companion object {
        private const val PERIODIC_WORK_NAME = "nio_widget_periodic_refresh"
        private const val IMMEDIATE_WORK_NAME = "nio_widget_immediate_refresh"

        fun schedulePeriodic(context: Context) {
            val request = PeriodicWorkRequestBuilder<WidgetRefreshWorker>(15, TimeUnit.MINUTES)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }

        fun enqueueImmediate(context: Context) {
            val request = OneTimeWorkRequestBuilder<WidgetRefreshWorker>().build()
            WorkManager.getInstance(context).enqueueUniqueWork(
                IMMEDIATE_WORK_NAME,
                ExistingWorkPolicy.REPLACE,
                request
            )
        }

        suspend fun updateAllWidgetsNow(context: Context) {
            runCatching { VehicleStatusWidget().updateAll(context) }
            runCatching { StationStatusWidget().updateAll(context) }
        }
    }
}
