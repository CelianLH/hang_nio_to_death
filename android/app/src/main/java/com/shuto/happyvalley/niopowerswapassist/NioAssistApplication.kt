package com.shuto.happyvalley.niopowerswapassist

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.shuto.happyvalley.niopowerswapassist.core.notifications.LiveProgressNotifier
import com.shuto.happyvalley.niopowerswapassist.core.widgets.WidgetRefreshWorker
import com.shuto.happyvalley.niopowerswapassist.di.AppContainer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class NioAssistApplication : Application() {

    val container: AppContainer by lazy { AppContainer(this) }

    private val _isForeground = MutableStateFlow(false)
    val isForeground: StateFlow<Boolean> = _isForeground.asStateFlow()

    override fun onCreate() {
        super.onCreate()
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                _isForeground.value = true
            }

            override fun onStop(owner: LifecycleOwner) {
                _isForeground.value = false
            }
        })

        val notifier = LiveProgressNotifier(this)
        container.repository.setLiveTelemetryObserver { dashboard, activeOrders, _ ->
            notifier.update(
                dashboard = dashboard,
                activeOrders = activeOrders,
                chargedEnergyKwh = container.repository.chargingCurrent.value?.energyKwh
            )
            WidgetRefreshWorker.updateAllWidgetsNow(this@NioAssistApplication)
        }
        container.repository.startRealtimeCoordinator(isForeground)
        WidgetRefreshWorker.schedulePeriodic(this)
    }
}
