package pro.tngl.nisland.overlay

import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import pro.tngl.nisland.MainActivity
import pro.tngl.nisland.R
import pro.tngl.nisland.events.*
import pro.tngl.nisland.settings.PermissionManager
import pro.tngl.nisland.settings.SettingsRepository

class IslandOverlayService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val interactive = MutableStateFlow(false)
    private val unlocked = MutableStateFlow(false)
    private val configuration = MutableStateFlow(0)
    private lateinit var window: IslandWindowManager
    private lateinit var media: MediaEventProvider
    private lateinit var battery: BatteryEventProvider
    private lateinit var bluetooth: BluetoothEventProvider
    private lateinit var vpn: VpnEventProvider
    private var started = false

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = updateScreen()
    }

    private fun updateScreen() {
        interactive.value = getSystemService(PowerManager::class.java).isInteractive
        unlocked.value = !getSystemService(KeyguardManager::class.java).isKeyguardLocked
        if (!interactive.value || !unlocked.value) IslandEventManager.expand(null)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == STOP) {
            scope.launch {
                SettingsRepository(this@IslandOverlayService).flag("enabled", false)
                stopSelf()
            }
            return START_NOT_STICKY
        }
        if (!PermissionManager.overlay(this)) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (started) {
            refreshAccess()
            return START_NOT_STICKY
        }
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(NotificationChannel(CHANNEL, "Island service", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, javaClass).setAction(STOP), PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.glyph_icon).setContentTitle("${getString(R.string.app_name)} is active")
            .setContentText("Tap to manage the island").setContentIntent(open).setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Turn off", stop).build()).build()
        ServiceCompat.startForeground(this, 1, notification,
            if (android.os.Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0)
        window = IslandWindowManager(this)
        media = MediaEventProvider(this)
        battery = BatteryEventProvider(this)
        bluetooth = BluetoothEventProvider(this)
        vpn = VpnEventProvider(this)
        started = true
        IslandOverlayStatus.running.value = true
        ContextCompat.registerReceiver(this, screen, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
        updateScreen()
        battery.start()
        bluetooth.start()
        vpn.start()
        scope.launch {
            combine(SettingsRepository(this@IslandOverlayService).settings, interactive, unlocked, configuration) { settings, screenOn, unlocked, _ ->
                settings to (screenOn && unlocked)
            }.flatMapLatest { (settings, visible) ->
                if (!settings.enabled || !PermissionManager.overlay(this@IslandOverlayService)) {
                    stopSelf()
                    emptyFlow()
                } else IslandEventManager.frames(settings, visible).map { Triple(it, settings, visible) }
            }.collect { (frame, settings, _) ->
                if (!window.render(frame, settings)) stopSelf()
            }
        }
        refreshAccess()
        return START_NOT_STICKY
    }

    fun refreshAccess() {
        if (!started) return
        media.stop()
        if (PermissionManager.listener(this)) media.start()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        configuration.value++
    }

    override fun onDestroy() {
        scope.cancel()
        if (started) {
            IslandOverlayStatus.running.value = false
            unregisterReceiver(screen)
            media.stop()
            battery.stop()
            bluetooth.stop()
            vpn.stop()
            IslandEventManager.clearPrefix("notification:")
            IslandEventManager.expand(null)
            window.close()
        }
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "glyph_overlay"
        private const val STOP = "pro.tngl.nisland.STOP"
    }
}
