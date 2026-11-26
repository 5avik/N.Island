package pro.tngl.nisland.events

import android.app.Notification
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.combine
import pro.tngl.nisland.domain.EventKind
import pro.tngl.nisland.settings.IslandSettings
import pro.tngl.nisland.settings.SettingsRepository

class NotificationEventProvider : NotificationListenerService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observing: Job? = null
    private var settings = IslandSettings()

    override fun onListenerConnected() {
        observing?.cancel()
        observing = scope.launch {
            combine(SettingsRepository(this@NotificationEventProvider).settings, IslandOverlayStatus.running) { value, running ->
                value to running
            }.collect { (value, running) ->
                val wasEnabled = settings.enabled
                settings = value.copy(enabled = value.enabled && running)
                if (!settings.enabled) IslandEventManager.clearPrefix("notification:")
                else if (!wasEnabled) activeNotifications.orEmpty().forEach { publish(it, persistentOnly = true) }
            }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = publish(sbn)

    private fun publish(sbn: StatusBarNotification, persistentOnly: Boolean = false) {
        if (!settings.enabled || !IslandOverlayStatus.running.value || sbn.packageName == packageName) return
        if (!settings.accepts(sbn.packageName)) {
            IslandEventManager.remove("notification:" + sbn.key)
            return
        }
        val n = sbn.notification
        val id = "notification:" + sbn.key
        if (n.visibility == Notification.VISIBILITY_SECRET ||
            n.flags and Notification.FLAG_GROUP_SUMMARY != 0) {
            IslandEventManager.remove(id)
            return
        }
        val extras = n.extras
        val countdown = extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER) &&
            extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN) && n.`when` > 0
        val kind = when (n.category) {
            Notification.CATEGORY_CALL -> EventKind.CALL
            Notification.CATEGORY_NAVIGATION -> EventKind.NAVIGATION
            Notification.CATEGORY_PROGRESS -> EventKind.DOWNLOAD
            Notification.CATEGORY_ERROR, Notification.CATEGORY_SYSTEM -> EventKind.SYSTEM
            Notification.CATEGORY_TRANSPORT -> return
            else -> if (countdown) EventKind.TIMER else EventKind.NOTIFICATION
        }
        val ongoing = n.flags and Notification.FLAG_ONGOING_EVENT != 0
        if (persistentOnly && !ongoing) return
        val actions = buildList {
            n.contentIntent?.let { pending -> add(IslandAction("Open") { runCatching { pending.send() } }) }
            n.actions.orEmpty().filter { it.remoteInputs.isNullOrEmpty() }.forEach { action ->
                action.actionIntent?.let { pending ->
                    add(IslandAction(action.title.toString()) { runCatching { pending.send() } })
                }
            }
        }
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.take(160)
            ?: sbn.packageName
        val body = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString().orEmpty().take(600)
        val progress = extras.getInt(Notification.EXTRA_PROGRESS)
        val maximum = extras.getInt(Notification.EXTRA_PROGRESS_MAX)
        val remaining = if (kind == EventKind.TIMER)
            (n.`when` - System.currentTimeMillis()).coerceAtLeast(0) else null
        val expiry = when {
            remaining != null -> (remaining + 1000).coerceAtMost(86_400_000)
            ongoing && kind != EventKind.NOTIFICATION -> null
            else -> settings.duration * 1000L
        }
        IslandEventManager.publish(IslandEvent(id, kind, title, body,
            alert = kind == EventKind.CALL || kind == EventKind.SYSTEM, packageName = sbn.packageName,
            icon = runCatching { n.smallIcon?.loadDrawable(this) }.getOrNull(),
            position = remaining ?: progress.toLong(), duration = maximum.toLong(),
            sampledAt = SystemClock.elapsedRealtime(), rate = if (remaining != null) -1f else 0f,
            actions = actions), expiry)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) = IslandEventManager.remove("notification:" + sbn.key)

    override fun onListenerDisconnected() {
        observing?.cancel()
        settings = IslandSettings()
        IslandEventManager.clearPrefix("notification:")
    }

    override fun onDestroy() {
        onListenerDisconnected()
        scope.cancel()
        super.onDestroy()
    }
}

object IslandOverlayStatus {
    val running = kotlinx.coroutines.flow.MutableStateFlow(false)
}
