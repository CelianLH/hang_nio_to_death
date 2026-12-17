package com.shuto.happyvalley.niopowerswapassist

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.shuto.happyvalley.niopowerswapassist.core.notifications.LiveProgressNotifier
import com.shuto.happyvalley.niopowerswapassist.core.notifications.SwapReminderNotifier
import com.shuto.happyvalley.niopowerswapassist.core.widgets.WidgetRefreshWorker
import com.shuto.happyvalley.niopowerswapassist.di.AppContainer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

@OptIn(FlowPreview::class)
class NioAssistApplication : Application() {

    val container: AppContainer by lazy { AppContainer(this) }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val telemetryTick = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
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
        val swapReminder = SwapReminderNotifier(this)
        appScope.launch {
            telemetryTick
                .debounce(1_500)
                .collectLatest {
                    val repo = container.repository
                    notifier.update(
                        dashboard = repo.dashboard.value,
                        activeOrders = repo.activeOrders.value,
                        chargedEnergyKwh = repo.chargingCurrent.value?.energyKwh
                    )
                    val prefs = repo.configStore.currentPreferences()
                    swapReminder.update(
                        dashboard = repo.dashboard.value,
                        activeOrders = repo.activeOrders.value,
                        enabled = prefs.swapReminderEnabled
                    )
                    WidgetRefreshWorker.updateAllWidgetsNow(this@NioAssistApplication)
                }
        }
        container.repository.setLiveTelemetryObserver { _, _, _ ->
            telemetryTick.tryEmit(Unit)
        }
        container.repository.startRealtimeCoordinator(isForeground)
        WidgetRefreshWorker.schedulePeriodic(this)
    }
}
