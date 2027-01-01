package tw.idv.samliao.quick.setting

import android.Manifest
import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.nfc.NfcAdapter
import android.os.BatteryManager
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import java.util.Locale

object QuickActions {
    const val ACTION_SHOW_PANEL = "tw.idv.samliao.quick.setting.SHOW_PANEL"
    private const val ACTION_TETHER_SETTINGS = "android.settings.TETHER_SETTINGS"
    private const val PREFS = "quick_actions"
    private const val KEY_TORCH_MINUTES = "torch_minutes"
    private const val MINUTE = 60_000L
    private var torch: Torch? = null
    internal var hotspotEnabled: Boolean? = null

    fun run(context: Context, id: String): Boolean {
        DebugLog.write(context, "run action=$id")
        val result = runCatching {
            when (id) {
                "rotation" -> toggleAutoRotate(context)
                "sync" -> toggleAutoSync().let { true }
                "torch" -> toggleTorch(context)
                "storage" -> Toast.makeText(context, storageInfo(context), Toast.LENGTH_LONG).show().let { true }
                else -> false
            }
        }.getOrElse {
            DebugLog.write(context, "run action=$id error=${it.javaClass.simpleName}:${it.message}")
            false
        }
        DebugLog.write(context, "run action=$id result=$result")
        return result
    }

    fun openSystemSetting(context: Context, id: String): Boolean {
        fun open(action: String): Boolean = try {
            context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (error: RuntimeException) {
            DebugLog.write(context, "open settings action=$action error=${error.javaClass.simpleName}")
            false
        }

        return when (id) {
            "wifi" -> open(Settings.ACTION_WIFI_SETTINGS)
            "bluetooth" -> open(Settings.ACTION_BLUETOOTH_SETTINGS)
            "location" -> open(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            "hotspot" -> open(ACTION_TETHER_SETTINGS) || open(Settings.ACTION_WIRELESS_SETTINGS)
            "nfc" -> open(Settings.ACTION_NFC_SETTINGS) || open(Settings.ACTION_WIRELESS_SETTINGS)
            else -> false
        }
    }

    fun status(context: Context, id: String): String =
        runCatching {
            when (id) {
                "brightness" -> brightnessStatus(context)
                "volume" -> volumeStatus(context)
                "ringer" -> ringerStatus(context)
                "timeout" -> timeoutStatus(context)
                "rotation" -> onOff(Settings.System.getInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1)
                "sync" -> onOff(ContentResolver.getMasterSyncAutomatically())
                "torch" -> torch?.enabled?.let(::onOff) ?: "無法使用"
                "wifi" -> "${onOff(isWifiEnabled(context))}，點選開 Wi-Fi 設定"
                "mixer", "screen_light" -> panelStatus(context, id)
                "bluetooth" -> "點選開 Bluetooth 設定"
                "location" -> locationStatus(context)
                "hotspot" -> hotspotEnabled?.let(::onOff) ?: "設定"
                "nfc" -> nfcStatus(context)
                "storage" -> storageInfo(context).replace("\n", " / ")
                "battery" -> batteryStatus(context)
                else -> ""
            }
        }.getOrDefault("點選開啟")

    fun panelStatus(context: Context, id: String): String =
        runCatching {
            when (id) {
                "brightness" -> brightnessStatus(context).replace("，約 ", " ")
                "volume" -> "${volumePercent(context)}%"
                "ringer" -> ringerStatus(context)
                "timeout" -> timeoutStatus(context)
                "rotation" -> onOffShort(Settings.System.getInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1)
                "sync" -> onOffShort(ContentResolver.getMasterSyncAutomatically())
                "torch" -> torch?.status() ?: "無法使用"
                "wifi" -> wifiSsid(context)
                "mixer" -> "分項音量"
                "screen_light" -> "螢幕燈"
                "bluetooth" -> onOffShort(isBluetoothOn(context))
                "location" -> locationStatusShort(context)
                "hotspot" -> hotspotEnabled?.let(::onOffShort) ?: "設定"
                "nfc" -> nfcStatusShort(context)
                "storage" -> storageFreePercent(context)
                "battery" -> "${batteryPercent(context)}%"
                else -> ""
            }
        }.getOrDefault("")

    fun showPanelLine(context: Context, id: String): Boolean = when (id) {
        "brightness", "rotation", "sync", "location", "battery" -> true
        "wifi" -> context.applicationContext.getSystemService(WifiManager::class.java) != null
        "bluetooth" -> context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH)
        "nfc" -> context.packageManager.hasSystemFeature(PackageManager.FEATURE_NFC)
        "torch" -> torch?.enabled != null
        "hotspot" -> hotspotEnabled != null
        else -> false
    }

    fun panelColor(context: Context, id: String): Int =
        runCatching {
            if (id == "battery") return@runCatching batteryLineColor(context)
            val enabled = when (id) {
                "rotation" -> Settings.System.getInt(context.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1
                "sync" -> ContentResolver.getMasterSyncAutomatically()
                "torch" -> torch?.enabled
                "hotspot" -> hotspotEnabled
                "brightness" -> isAutoBrightness(context)
                "wifi" -> isWifiEnabled(context)
                "bluetooth" -> isBluetoothOn(context)
                "location" -> Settings.Secure.getInt(context.contentResolver, Settings.Secure.LOCATION_MODE, Settings.Secure.LOCATION_MODE_OFF) != Settings.Secure.LOCATION_MODE_OFF
                "nfc" -> isNfcOn(context)
                else -> null
            }
            when (enabled) {
                true -> 0xFF7CB342.toInt()
                false -> 0xFF78909C.toInt()
                null -> 0xFF8EA2AD.toInt()
            }
        }.getOrDefault(0xFF8EA2AD.toInt())

    fun panelIcon(context: Context, id: String): Int =
        runCatching {
            when (id) {
                "brightness" -> brightnessIcon(context)
                "volume" -> volumeIcon(context)
                "mixer" -> R.drawable.ic_volume_control
                "screen_light" -> R.drawable.ic_brightness_high
                "ringer" -> when (context.getSystemService(AudioManager::class.java).ringerMode) {
                    AudioManager.RINGER_MODE_NORMAL -> R.drawable.ic_sound
                    AudioManager.RINGER_MODE_VIBRATE -> R.drawable.ic_vibro
                    else -> R.drawable.ic_silent
                }
                "timeout" -> R.drawable.ic_screen_timeout
                "rotation" -> R.drawable.ic_auto_rotation
                "sync" -> R.drawable.ic_autosync
                "torch" -> R.drawable.ic_flashlight
                "wifi" -> R.drawable.ic_wifi
                "bluetooth" -> R.drawable.ic_bluetooth
                "location" -> R.drawable.ic_gps
                "hotspot" -> R.drawable.ic_hotspot
                "nfc" -> R.drawable.ic_nfc
                "storage" -> R.drawable.ic_memory
                "battery" -> R.drawable.ic_battery
                else -> 0
            }
        }.getOrDefault(0)

    fun volumeMax(context: Context): Int =
        context.getSystemService(AudioManager::class.java).getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)

    fun volumeIndex(context: Context): Int =
        context.getSystemService(AudioManager::class.java).getStreamVolume(AudioManager.STREAM_MUSIC)

    fun volumePercent(context: Context): Int =
        volumePercent(context, volumeIndex(context))

    fun volumePercent(context: Context, index: Int): Int =
        (index.coerceIn(0, volumeMax(context)) * 100 / volumeMax(context)).coerceIn(0, 100)

    fun setVolumeIndex(context: Context, index: Int): Int {
        val audio = context.getSystemService(AudioManager::class.java)
        val max = volumeMax(context)
        val target = index.coerceIn(0, max)
        if (audio.isVolumeFixed) {
            DebugLog.write(context, "volume fixed target=$target max=$max")
            return volumeIndex(context)
        }
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
        val actual = volumeIndex(context)
        DebugLog.write(context, "volume set target=$target max=$max actual=$actual percent=${volumePercent(context, actual)}")
        return actual
    }

    fun toggleAutoSync() {
        ContentResolver.setMasterSyncAutomatically(!ContentResolver.getMasterSyncAutomatically())
    }

    fun toggleAutoBrightness(context: Context): Boolean {
        if (!canWriteSettings(context)) return false
        val mode = if (isAutoBrightness(context)) {
            Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
        } else {
            Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC
        }
        return Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, mode)
    }

    fun brightnessPercent(context: Context): Int =
        Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) * 100 / 255

    fun setBrightnessPercent(context: Context, percent: Int): Boolean {
        if (!canWriteSettings(context)) return false
        val value = (percent.coerceIn(1, 100) * 255 / 100).coerceIn(1, 255)
        Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
        Settings.System.putInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS, value)
        DebugLog.write(context, "brightness slider request=$percent value=$value actual=${brightnessPercent(context)}")
        return true
    }

    fun toggleAutoRotate(context: Context): Boolean {
        if (!canWriteSettings(context)) return false
        val resolver = context.contentResolver
        val current = Settings.System.getInt(resolver, Settings.System.ACCELEROMETER_ROTATION, 0)
        Settings.System.putInt(resolver, Settings.System.ACCELEROMETER_ROTATION, if (current == 0) 1 else 0)
        return true
    }

    fun torchMinutes(context: Context): Int =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(KEY_TORCH_MINUTES, 15).coerceAtLeast(0)

    fun setTorchMinutes(context: Context, minutes: Int) {
        val value = minutes.coerceAtLeast(0)
        if (value == torchMinutes(context)) return
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(KEY_TORCH_MINUTES, value).apply()
        torch?.apply {
            schedule()
            refresh?.invoke()
        }
    }

    internal fun watchTorch(context: Context, refresh: (() -> Unit)?) {
        if (refresh != null && torch == null) {
            val app = context.applicationContext
            torch = runCatching {
                val camera = app.getSystemService(CameraManager::class.java)
                val id = camera.cameraIdList.firstOrNull {
                    camera.getCameraCharacteristics(it)[CameraCharacteristics.FLASH_INFO_AVAILABLE] == true
                } ?: return
                Torch(app, camera, id)
            }.getOrNull()
        }
        torch?.refresh = refresh
        torch?.releaseIfIdle()
    }

    fun toggleTorch(context: Context): Boolean {
        if (context.checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) return false
        return torch?.toggle() ?: false
    }

    private class Torch(val app: Context, val camera: CameraManager, val id: String) : CameraManager.TorchCallback() {
        private val handler = Handler(Looper.getMainLooper())
        var refresh: (() -> Unit)? = null
        var enabled: Boolean? = null
            private set
        private var owned = false
        private var deadline = 0L
        private val tick = Runnable { countdown() }

        init {
            camera.registerTorchCallback(this, handler)
        }

        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) = update(cameraId, enabled)
        override fun onTorchModeUnavailable(cameraId: String) = update(cameraId, null)

        private fun update(cameraId: String, state: Boolean?) {
            if (cameraId != id || torch !== this) return
            if (enabled == state) return
            enabled = state
            if (state != true) owned = false
            schedule()
            refresh?.invoke()
            releaseIfIdle()
        }

        fun toggle(): Boolean {
            val current = enabled ?: return false
            camera.setTorchMode(id, !current)
            owned = !current
            if (current) schedule()
            return true
        }

        fun schedule() {
            handler.removeCallbacks(tick)
            deadline = 0L
            if (!owned || enabled != true) return
            val minutes = torchMinutes(app)
            if (minutes == 0) return
            deadline = SystemClock.elapsedRealtime() + minutes * MINUTE
            remind("手電筒將在 $minutes 分鐘後自動關閉")
            handler.postDelayed(tick, MINUTE)
        }

        fun status(): String {
            if (deadline == 0L) return enabled?.let(::onOffShort) ?: "無法使用"
            val remaining = (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0)
            return "剩 ${(remaining + MINUTE - 1) / MINUTE} 分"
        }

        private fun countdown() {
            if (!owned || enabled != true || deadline == 0L) return
            val remaining = deadline - SystemClock.elapsedRealtime()
            if (remaining > 0) {
                if (remaining <= MINUTE) remind("手電筒將在 1 分鐘內自動關閉")
                handler.postDelayed(tick, minOf(remaining, MINUTE))
            } else {
                deadline = 0L
                runCatching { camera.setTorchMode(id, false) }
                    .onSuccess {
                        owned = false
                        remind("手電筒已自動關閉")
                        releaseIfIdle()
                    }
                    .onFailure { remind("手電筒無法自動關閉，請手動確認") }
            }
            refresh?.invoke()
        }

        private fun remind(message: String) = Toast.makeText(app, message, Toast.LENGTH_SHORT).show()

        fun releaseIfIdle() {
            if (refresh == null && !owned) {
                torch = null
                runCatching { camera.unregisterTorchCallback(this) }
            }
        }
    }

    fun launchApp(context: Context, packageName: String): Boolean {
        val intent = context.packageManager.getLaunchIntentForPackage(packageName) ?: return false
        DebugLog.write(context, "launch app package=$packageName")
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }

    fun storageInfo(context: Context): String {
        val stats = StatFs(Environment.getDataDirectory().path)
        val total = stats.blockCountLong * stats.blockSizeLong
        val free = stats.availableBlocksLong * stats.blockSizeLong
        val usedPercent = if (total == 0L) 0 else ((total - free) * 100 / total).toInt()
        return context.getString(R.string.storage_info, formatBytes(free), formatBytes(total), usedPercent)
    }

    private fun storageFreePercent(context: Context): String {
        val stats = StatFs(Environment.getDataDirectory().path)
        val total = stats.blockCountLong * stats.blockSizeLong
        val free = stats.availableBlocksLong * stats.blockSizeLong
        val freePercent = if (total == 0L) 0 else (free * 100 / total).toInt()
        return "可用 $freePercent%"
    }

    private fun batteryIntent(context: Context): Intent? =
        context.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))

    private fun batteryPercent(context: Context): Int {
        val intent = batteryIntent(context) ?: return 0
        val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
        return if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 100) else 0
    }

    private fun batteryPlugged(context: Context): Int =
        batteryIntent(context)?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0

    private fun batteryStatus(context: Context): String {
        val plugged = batteryPlugged(context)
        val charging = when {
            plugged and BatteryManager.BATTERY_PLUGGED_WIRELESS != 0 -> "無線充電中"
            plugged != 0 -> "有線充電中"
            else -> "未充電"
        }
        return "電量 ${batteryPercent(context)}% / $charging"
    }

    private fun batteryLineColor(context: Context): Int {
        val plugged = batteryPlugged(context)
        return when {
            plugged and BatteryManager.BATTERY_PLUGGED_WIRELESS != 0 -> 0xFFFBC02D.toInt()
            plugged != 0 -> 0xFF7CB342.toInt()
            else -> 0xFF78909C.toInt()
        }
    }

    private fun brightnessStatus(context: Context): String {
        val resolver = context.contentResolver
        val value = Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS, 0) * 100 / 255
        return "${if (isAutoBrightness(context)) "自動" else "手動"}，約 $value%"
    }

    private fun brightnessIcon(context: Context): Int {
        val resolver = context.contentResolver
        val mode = Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, 0)
        if (mode == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC) return R.drawable.ic_brightness_auto
        val value = Settings.System.getInt(resolver, Settings.System.SCREEN_BRIGHTNESS, 128)
        return when {
            value < 64 -> R.drawable.ic_brightness_dim
            value < 160 -> R.drawable.ic_brightness_low
            else -> R.drawable.ic_brightness_high
        }
    }

    private fun volumeStatus(context: Context): String {
        val audio = context.getSystemService(AudioManager::class.java)
        val current = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return "媒體音量 ${current * 100 / max}%"
    }

    private fun volumeIcon(context: Context): Int {
        val percent = volumePercent(context)
        return when {
            percent == 0 -> R.drawable.ic_volume_min
            percent >= 70 -> R.drawable.ic_volume_max
            else -> R.drawable.ic_volume_control
        }
    }

    private fun ringerStatus(context: Context): String =
        when (context.getSystemService(AudioManager::class.java).ringerMode) {
            AudioManager.RINGER_MODE_NORMAL -> "鈴聲"
            AudioManager.RINGER_MODE_VIBRATE -> "震動"
            else -> "靜音"
        }

    private fun timeoutStatus(context: Context): String {
        val millis = Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_OFF_TIMEOUT, 0)
        if (millis == Int.MAX_VALUE) return "無限制"
        val seconds = millis / 1000
        return if (seconds >= 60) "${seconds / 60} 分鐘" else "$seconds 秒"
    }

    private fun locationStatus(context: Context): String {
        val mode = Settings.Secure.getInt(context.contentResolver, Settings.Secure.LOCATION_MODE, Settings.Secure.LOCATION_MODE_OFF)
        return if (mode == Settings.Secure.LOCATION_MODE_OFF) "關閉，點選開設定頁" else "開啟，點選開設定頁"
    }

    private fun locationStatusShort(context: Context): String {
        val mode = Settings.Secure.getInt(context.contentResolver, Settings.Secure.LOCATION_MODE, Settings.Secure.LOCATION_MODE_OFF)
        return onOffShort(mode != Settings.Secure.LOCATION_MODE_OFF)
    }

    private fun isWifiEnabled(context: Context): Boolean =
        context.applicationContext.getSystemService(WifiManager::class.java)?.isWifiEnabled == true

    private fun wifiSsid(context: Context): String {
        if (!isWifiEnabled(context)) return "Wi-Fi"
        val ssid = runCatching {
            context.applicationContext.getSystemService(WifiManager::class.java)?.connectionInfo?.ssid
        }.getOrNull()?.trim('"')
        return ssid?.takeUnless { it.isBlank() || it == "<unknown ssid>" || it == "0x" } ?: "Wi-Fi"
    }

    fun isAutoBrightness(context: Context): Boolean =
        Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, 0) == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC

    private fun isBluetoothOn(context: Context): Boolean =
        Settings.Global.getInt(context.contentResolver, "bluetooth_on", 0) != 0

    private fun isNfcOn(context: Context): Boolean =
        NfcAdapter.getDefaultAdapter(context)?.isEnabled == true

    private fun nfcStatus(context: Context): String =
        if (NfcAdapter.getDefaultAdapter(context) == null) "此裝置不支援 NFC" else "NFC ${onOff(isNfcOn(context))}"

    private fun nfcStatusShort(context: Context): String =
        if (NfcAdapter.getDefaultAdapter(context) == null) "未支援" else onOffShort(isNfcOn(context))

    private fun onOff(enabled: Boolean): String = if (enabled) "開啟" else "關閉"

    private fun onOffShort(enabled: Boolean): String = if (enabled) "開" else "關"

    fun requestOverlayPermission(activity: android.app.Activity) {
        runCatching {
            activity.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${activity.packageName}")))
        }.onFailure { Toast.makeText(activity, R.string.action_failed, Toast.LENGTH_SHORT).show() }
    }

    fun canDrawOverlays(context: Context): Boolean =
        runCatching { Settings.canDrawOverlays(context) }.getOrDefault(false)

    private fun canWriteSettings(context: Context): Boolean {
        if (Settings.System.canWrite(context)) return true
        context.startActivity(
            Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:${context.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        return false
    }

    private fun formatBytes(bytes: Long): String {
        var value = bytes.toDouble()
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        var unit = 0
        while (value >= 1024 && unit < units.lastIndex) {
            value /= 1024
            unit++
        }
        return String.format(Locale.US, "%.1f %s", value, units[unit])
    }
}
