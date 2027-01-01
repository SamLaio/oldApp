package tw.idv.samliao.quick.setting

import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.location.LocationManager
import android.media.AudioManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.nfc.NfcAdapter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings

private const val HOTSPOT_CHANGED = "android.net.wifi.WIFI_AP_STATE_CHANGED"
private const val VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION"

class PanelStateMonitor(context: Context, private val refresh: (String) -> Unit) {
    private val app = context.applicationContext
    private val handler = Handler(Looper.getMainLooper())
    private var running = false
    private var syncListener: Any? = null

    private val settings = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean, uri: Uri?) {
            if (!running) return
            when (val name = uri?.lastPathSegment ?: return) {
                Settings.System.SCREEN_BRIGHTNESS, Settings.System.SCREEN_BRIGHTNESS_MODE -> refresh("brightness")
                Settings.System.SCREEN_OFF_TIMEOUT -> refresh("timeout")
                Settings.System.ACCELEROMETER_ROTATION -> refresh("rotation")
                "bluetooth_on" -> refresh("bluetooth")
                else -> if (name.startsWith("volume_")) volumeChanged()
            }
        }
    }

    private fun volumeChanged() {
        refresh("volume")
        refresh("mixer")
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!running) return
            when (intent.action) {
                Intent.ACTION_BATTERY_CHANGED -> refresh("battery")
                Intent.ACTION_DEVICE_STORAGE_LOW, Intent.ACTION_DEVICE_STORAGE_OK -> refresh("storage")
                AudioManager.RINGER_MODE_CHANGED_ACTION -> {
                    refresh("ringer")
                    refresh("mixer")
                }
                VOLUME_CHANGED, AudioManager.ACTION_HEADSET_PLUG, AudioManager.ACTION_AUDIO_BECOMING_NOISY -> volumeChanged()
                WifiManager.WIFI_STATE_CHANGED_ACTION, WifiManager.NETWORK_STATE_CHANGED_ACTION -> refresh("wifi")
                BluetoothAdapter.ACTION_STATE_CHANGED -> refresh("bluetooth")
                NfcAdapter.ACTION_ADAPTER_STATE_CHANGED -> refresh("nfc")
                LocationManager.MODE_CHANGED_ACTION -> {
                    refresh("location")
                    refresh("wifi")
                }
                HOTSPOT_CHANGED -> {
                    // Android 10 與新版的鍵名不同，所有已提供的模式都須明示為網路分享。
                    val modes = listOf("wifi_ap_mode", "android.net.wifi.extra.WIFI_AP_MODE").filter(intent::hasExtra)
                    val tethered = modes.isNotEmpty() && modes.all { intent.getIntExtra(it, -1) == 1 }
                    QuickActions.hotspotEnabled = if (!tethered) null else when (intent.getIntExtra("wifi_state", -1)) {
                        11 -> false
                        13 -> true
                        else -> null
                    }
                    refresh("hotspot")
                }
            }
        }
    }

    fun start() {
        if (running) return
        running = true
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_BATTERY_CHANGED)
            addAction(Intent.ACTION_DEVICE_STORAGE_LOW)
            addAction(Intent.ACTION_DEVICE_STORAGE_OK)
            addAction(AudioManager.RINGER_MODE_CHANGED_ACTION)
            addAction(AudioManager.ACTION_HEADSET_PLUG)
            addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            addAction(VOLUME_CHANGED)
            addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
            addAction(WifiManager.NETWORK_STATE_CHANGED_ACTION)
            addAction(LocationManager.MODE_CHANGED_ACTION)
            addAction(HOTSPOT_CHANGED)
        }
        register(filter, exported = false)
        // 藍牙與 NFC 由獨立的系統應用程式發送，收到後只重新讀取實際狀態。
        register(IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED).apply {
            addAction(NfcAdapter.ACTION_ADAPTER_STATE_CHANGED)
        }, exported = true)
        safely { app.contentResolver.registerContentObserver(Settings.System.CONTENT_URI, true, settings) }
        safely { app.contentResolver.registerContentObserver(Settings.Global.getUriFor("bluetooth_on"), false, settings) }
        safely {
            syncListener = ContentResolver.addStatusChangeListener(ContentResolver.SYNC_OBSERVER_TYPE_SETTINGS) {
                handler.post { if (running) refresh("sync") }
            }
        }
        safely { QuickActions.watchTorch(app) { refresh("torch") } }
    }

    private fun register(filter: IntentFilter, exported: Boolean) = safely {
        if (Build.VERSION.SDK_INT >= 33) {
            val flags = if (exported) Context.RECEIVER_EXPORTED else Context.RECEIVER_NOT_EXPORTED
            app.registerReceiver(receiver, filter, flags)
        } else {
            app.registerReceiver(receiver, filter)
        }
    }

    private fun safely(action: () -> Unit) {
        try {
            action()
        } catch (error: RuntimeException) {
            DebugLog.write(app, "panel monitor error=${error.javaClass.simpleName}")
        }
    }

    fun stop() {
        if (!running) return
        running = false
        safely { app.unregisterReceiver(receiver) }
        safely { app.contentResolver.unregisterContentObserver(settings) }
        syncListener?.let { safely { ContentResolver.removeStatusChangeListener(it) } }
        syncListener = null
        handler.removeCallbacksAndMessages(null)
        safely { QuickActions.watchTorch(app, null) }
        QuickActions.hotspotEnabled = null
    }
}
