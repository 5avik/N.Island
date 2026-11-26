package pro.tngl.nisland.settings

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import pro.tngl.nisland.events.NotificationEventProvider

object PermissionManager {
    fun overlay(context: Context) = Settings.canDrawOverlays(context)
    fun listener(context: Context) = context.getSystemService(NotificationManager::class.java)
        .isNotificationListenerAccessGranted(ComponentName(context, NotificationEventProvider::class.java))

    fun openOverlay(context: Context) = open(context, Settings.ACTION_MANAGE_OVERLAY_PERMISSION, true)
    fun openListener(context: Context) = open(context, Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
    fun openBattery(context: Context) = open(context, Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
    fun openApp(context: Context) = open(context, Settings.ACTION_APPLICATION_DETAILS_SETTINGS, true)

    private fun open(context: Context, action: String, packageUri: Boolean = false) {
        runCatching { context.startActivity(Intent(action).apply {
            if (packageUri) data = Uri.fromParts("package", context.packageName, null)
        }) }.recoverCatching { context.startActivity(Intent(Settings.ACTION_SETTINGS)) }
    }
}
