package me.kavishdevar.librepods

import android.app.Application
import androidx.health.connect.client.HealthConnectClient
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import me.kavishdevar.librepods.billing.BillingManager
import me.kavishdevar.librepods.billing.BillingProviderFactory
import me.kavishdevar.librepods.data.xposed.XposedRemotePrefProvider
import me.kavishdevar.librepods.database.LibrePodsDatabase
import me.kavishdevar.librepods.media.CurveStore
import me.kavishdevar.librepods.media.MediaControl
import me.kavishdevar.librepods.media.MediaProcessor
import me.kavishdevar.librepods.media.SavedMediaCurves
import me.kavishdevar.librepods.presentation.widgets.BatteryWidget
import me.kavishdevar.librepods.presentation.widgets.WidgetPublisher
import me.kavishdevar.librepods.repository.AppDataRepository
import me.kavishdevar.librepods.repository.AppleRepository
import me.kavishdevar.librepods.repository.HeartRateRepository
import me.kavishdevar.librepods.repository.LoadStatus
import me.kavishdevar.librepods.repository.RecordingRepository
import me.kavishdevar.librepods.repository.WidgetConfigRepository
import me.kavishdevar.librepods.services.LibrePodsService
import me.kavishdevar.librepods.timer.createSleepTimers
import me.kavishdevar.librepods.utils.AudioOwner
import me.kavishdevar.librepods.utils.XposedServiceHolder
import me.kavishdevar.librepods.utils.XposedState

class LibrePodsApplication: Application(), XposedServiceHelper.OnServiceListener, DefaultLifecycleObserver {
    lateinit var database: LibrePodsDatabase
        private set

    val appleRepository by lazy { AppleRepository(database.appleDao()) }
    val appDataRepository by lazy { AppDataRepository(database.appSettingsDao(), database.appStateDao()) }
    internal val sleepTimers by lazy { createSleepTimers() }
    internal val activeService = MutableStateFlow<LibrePodsService?>(null)
    internal val clockChanges = MutableStateFlow(0)
    val widgetConfigRepository by lazy { WidgetConfigRepository(database.widgetConfigDao()) }

    val recordingRepository by lazy { RecordingRepository(applicationContext) }
    val heartRateRepository by lazy { HeartRateRepository(database.heartRateDao()) }

    val healthConnectClient: HealthConnectClient? by lazy {
        val status = HealthConnectClient.getSdkStatus(this)
        if (status == HealthConnectClient.SDK_AVAILABLE) {
            HealthConnectClient.getOrCreate(this)
        } else {
            null
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    internal val savedMediaCurves by lazy {
        SavedMediaCurves(scope, CurveStore(this)) { activeService.value?.refreshMediaCopies() }
    }

    internal fun mediaControl(
        service: CoroutineScope,
        current: (AudioOwner) -> Boolean,
        processor: MediaProcessor
    ) = MediaControl(service, current, CurveStore(this), processor, committed = scope)

    internal val widgetPublisher = WidgetPublisher(activeService, scope + Dispatchers.IO) {
        BatteryWidget.showOffline(this)
    }

    override fun onCreate() {
        super<Application>.onCreate()
        System.loadLibrary("hiddenapi")

        database = LibrePodsDatabase.open(this)

        XposedServiceHelper.registerListener(this)

        BillingManager.provider = BillingProviderFactory.create(this)
        ProcessLifecycleOwner.get().lifecycle.addObserver(this)

        scope.launch {
            appDataRepository.status.first { it == LoadStatus.READY }
            BillingManager.provider.queryPurchases()
        }
        me.kavishdevar.librepods.shortcuts.StemShortcutDispatcher.initialize(this)

    }

    override fun onResume(owner: LifecycleOwner) {
        activeService.value?.observeCalls()
        if (appDataRepository.status.value == LoadStatus.READY) BillingManager.provider.queryPurchases()
        refreshServiceStatus()
    }

    private fun refreshServiceStatus() {
        val service = XposedServiceHolder.service
        val packages = runCatching { service?.scope }.getOrNull().orEmpty()
        XposedState.isAvailable = service != null
        XposedState.bluetoothScopeEnabled = "com.google.android.bluetooth" in packages || "com.android.bluetooth" in packages
        XposedRemotePrefProvider.vendorSetting.refresh()
    }

    override fun onServiceBind(service: XposedService) {
        XposedServiceHolder.service = service
        refreshServiceStatus()
    }

    override fun onServiceDied(service: XposedService) {
        if (XposedServiceHolder.service !== service) return
        XposedServiceHolder.service = null
        refreshServiceStatus()
    }
}
