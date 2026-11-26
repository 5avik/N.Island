package pro.tngl.nisland.events

import android.Manifest
import android.bluetooth.BluetoothA2dp
import android.bluetooth.BluetoothHeadset
import android.bluetooth.BluetoothProfile
import android.content.*
import android.content.pm.PackageManager
import android.net.*
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import pro.tngl.nisland.domain.EventKind

class BatteryEventProvider(private val context: Context) : BroadcastReceiver() {
    private var plugged = false
    private var low = false

    fun start() {
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED)
        ContextCompat.registerReceiver(context, this, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
    }
    fun stop() {
        context.unregisterReceiver(this)
        IslandEventManager.remove("battery")
    }
    override fun onReceive(context: Context, intent: Intent) {
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, 0)
        if (scale <= 0) return
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        if (level < 0) return
        val percentage = level * 100 / scale
        val connected = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
        val isLow = percentage <= 15 && !connected
        if (connected && !plugged || isLow && !low) {
            val status = when (intent.getIntExtra(BatteryManager.EXTRA_STATUS, 0)) {
                BatteryManager.BATTERY_STATUS_FULL -> "Fully charged"
                BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
                else -> if (connected) "Power connected" else "Low battery"
            }
            IslandEventManager.publish(IslandEvent("battery", EventKind.BATTERY, "$percentage%", status,
                alert = isLow, position = percentage.toLong(), duration = 100), 5000)
        } else if (!connected && plugged || low && !isLow) IslandEventManager.remove("battery")
        plugged = connected
        low = isLow
    }
}

class BluetoothEventProvider(private val context: Context) : BroadcastReceiver() {
    fun start() = ContextCompat.registerReceiver(context, this, IntentFilter().apply {
        addAction(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED)
        addAction(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED)
    }, ContextCompat.RECEIVER_EXPORTED)

    fun stop() {
        context.unregisterReceiver(this)
        IslandEventManager.remove("bluetooth")
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT)
            != PackageManager.PERMISSION_GRANTED) return
        if (intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1) == BluetoothProfile.STATE_CONNECTED)
            IslandEventManager.publish(IslandEvent("bluetooth", EventKind.BLUETOOTH, "Headphones connected"), 4000)
    }
}

class VpnEventProvider(context: Context) {
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    private val networks = mutableSetOf<Network>()
    private val callback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            networks.add(network)
            IslandEventManager.publish(IslandEvent("vpn", EventKind.VPN, "VPN connected"))
        }
        override fun onLost(network: Network) {
            networks.remove(network)
            if (networks.isEmpty()) IslandEventManager.remove("vpn")
        }
    }

    fun start() = manager.registerNetworkCallback(NetworkRequest.Builder()
        .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
        .addTransportType(NetworkCapabilities.TRANSPORT_VPN).build(), callback, Handler(Looper.getMainLooper()))

    fun stop() {
        manager.unregisterNetworkCallback(callback)
        networks.clear()
        IslandEventManager.remove("vpn")
    }
}
