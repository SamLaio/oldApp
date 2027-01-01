package tw.idv.samliao.quick.setting

import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioManager
import android.net.Uri
import android.os.BatteryManager
import android.os.Bundle
import android.os.Vibrator
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs

class PanelTools : Activity(), SensorEventListener {
    companion object {
        fun open(context: Context, id: String) {
            val intent = Intent(context, PanelTools::class.java)
                .putExtra("tool", id)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            runCatching { context.startActivity(intent) }
                .onFailure { Toast.makeText(context, R.string.action_failed, Toast.LENGTH_SHORT).show() }
        }
    }

    private var dialog: AlertDialog? = null
    private var active = false
    private val changes = Bundle()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        when (intent.getStringExtra("tool")) {
            "mixer" -> {
                savedInstanceState?.getBundle("changes")?.let { changes.putAll(it) }
                mixer()
            }
            "ringer" -> ringer()
            "timeout" -> timeout()
            "battery" -> battery()
            "screen_light" -> screenLight(savedInstanceState)
            else -> finish()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBundle("changes", changes)
        outState.putInt("mode", mode.ordinal)
        outState.putBoolean("lit", lit)
    }

    private fun panel() {
        if (active && !isFinishing) FloatingPanelService.open(this)
        finish()
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onBackPressed() = panel()

    override fun onDestroy() {
        dialog?.dismiss()
        super.onDestroy()
    }

    private fun tool(title: String) =
        AlertDialog.Builder(this, android.R.style.Theme_Material_Light_Dialog_Alert)
            .setTitle(title)
            .setNegativeButton(R.string.cancel) { _, _ -> panel() }
            .setOnCancelListener { panel() }

    private fun settings(intent: Intent) {
        runCatching { startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onSuccess { finish() }
            .onFailure {
                Toast.makeText(this, R.string.action_failed, Toast.LENGTH_SHORT).show()
                panel()
            }
    }

    private fun soundSettings() = settings(Intent(Settings.ACTION_SOUND_SETTINGS))

    private fun soundRestricted() {
        val builder = tool("聲音設定受限")
            .setMessage("部分變更未生效。請檢查固定音量、鈴聲與通知連動、裝置限制或勿擾模式。")
            .setPositiveButton("聲音設定") { _, _ -> soundSettings() }
        if (!getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted) {
            builder.setNeutralButton("勿擾存取權") { _, _ ->
                settings(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            }
        }
        dialog = builder.show()
    }

    private fun mixer() {
        val audio = getSystemService(AudioManager::class.java)
        val streams = listOf(
            AudioManager.STREAM_MUSIC to "媒體",
            AudioManager.STREAM_RING to "鈴聲",
            AudioManager.STREAM_NOTIFICATION to "通知",
            AudioManager.STREAM_ALARM to "鬧鐘",
            AudioManager.STREAM_VOICE_CALL to "通話",
            AudioManager.STREAM_SYSTEM to "系統"
        )
        val builder = tool("分項音量")
        val content = LinearLayout(builder.context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(12), dp(24), dp(8))
        }
        val fixed = audio.isVolumeFixed
        content.addView(TextView(builder.context).apply {
            text = if (fixed) "此裝置使用固定音量。" else "部分裝置的鈴聲與通知音量會連動。"
        })
        for ((stream, name) in streams) {
            val key = stream.toString()
            val label = TextView(builder.context).apply { textSize = 16f }
            content.addView(label)
            val bar = SeekBar(builder.context)
            runCatching {
                val low = audio.getStreamMinVolume(stream)
                val high = audio.getStreamMaxVolume(stream)
                val current = audio.getStreamVolume(stream)
                bar.max = high
                bar.min = low
                bar.contentDescription = name
                bar.isEnabled = !fixed && high > low
                bar.minimumHeight = dp(48)
                fun update(value: Int) {
                    label.text = "$name　$value / $high"
                    if (value == current || !bar.isEnabled) changes.remove(key)
                    else changes.putInt(key, value)
                }
                bar.progress = changes.getInt(key, current)
                update(if (changes.containsKey(key)) bar.progress else current)
                bar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(view: SeekBar, value: Int, fromUser: Boolean) {
                        if (fromUser) update(value)
                    }
                    override fun onStartTrackingTouch(view: SeekBar) = Unit
                    override fun onStopTrackingTouch(view: SeekBar) = Unit
                })
                content.addView(bar)
            }.onFailure {
                changes.remove(key)
                label.text = "$name　無法取得音量"
            }
        }
        dialog = builder.setView(ScrollView(builder.context).apply { addView(content) })
            .setPositiveButton(R.string.settings_done) { _, _ ->
                var failed = false
                for (key in changes.keySet()) {
                    val stream = key.toInt()
                    val target = changes.getInt(key)
                    runCatching {
                        if (!audio.isVolumeFixed && audio.getStreamVolume(stream) != target) {
                            audio.setStreamVolume(stream, target, 0)
                        }
                    }.onFailure { failed = true }
                }
                // 部分裝置會連動鈴聲和通知，全部寫完再檢查。
                val mismatch = changes.keySet().any { key ->
                    runCatching { audio.getStreamVolume(key.toInt()) }.getOrNull() != changes.getInt(key)
                }
                if (failed || mismatch) soundRestricted() else panel()
            }.show()
    }

    private fun ringer() {
        val audio = getSystemService(AudioManager::class.java)
        val modes = intArrayOf(AudioManager.RINGER_MODE_VIBRATE, AudioManager.RINGER_MODE_NORMAL, AudioManager.RINGER_MODE_SILENT)
        val names = arrayOf("震動", "鈴聲", "靜音", "鈴聲加震動（系統設定）")
        dialog = tool(getString(R.string.action_ringer))
            .setSingleChoiceItems(names, modes.indexOf(audio.ringerMode)) { list, index ->
                list.dismiss()
                val target = modes.getOrNull(index)
                val needsVibrator = target == AudioManager.RINGER_MODE_VIBRATE || target == null
                if (needsVibrator && getSystemService(Vibrator::class.java)?.hasVibrator() != true) {
                    Toast.makeText(this, "此裝置不支援震動。", Toast.LENGTH_SHORT).show()
                    panel()
                } else if (target == null) {
                    soundSettings()
                } else {
                    val applied = runCatching {
                        if (!audio.isVolumeFixed && audio.ringerMode != target) audio.ringerMode = target
                        audio.ringerMode == target
                    }.getOrDefault(false)
                    if (applied) panel() else soundRestricted()
                }
            }.show()
    }

    private fun timeout() {
        val key = Settings.System.SCREEN_OFF_TIMEOUT
        val values = intArrayOf(15_000, 30_000, 60_000, 120_000, 300_000, 600_000)
        val names = values.map { if (it < 60_000) "${it / 1000} 秒" else "${it / 60_000} 分鐘" }
        val current = Settings.System.getInt(contentResolver, key, -1)
        dialog = tool(getString(R.string.action_timeout))
            .setSingleChoiceItems(names.toTypedArray(), values.indexOf(current)) { list, index ->
                list.dismiss()
                val target = values[index]
                if (target == current) {
                    panel()
                } else if (!Settings.System.canWrite(this)) {
                    settings(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
                } else {
                    val applied = runCatching {
                        Settings.System.putInt(contentResolver, key, target) &&
                            Settings.System.getInt(contentResolver, key, -1) == target
                    }.getOrDefault(false)
                    if (!applied) Toast.makeText(this, R.string.action_failed, Toast.LENGTH_SHORT).show()
                    panel()
                }
            }.show()
    }

    private fun battery() {
        val info = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        fun extra(key: String) = info?.getIntExtra(key, -1) ?: -1
        val level = extra(BatteryManager.EXTRA_LEVEL)
        val scale = extra(BatteryManager.EXTRA_SCALE)
        val percent = if (scale > 0 && level in 0..scale) "${level * 100 / scale}%" else "未知"
        val status = when (extra(BatteryManager.EXTRA_STATUS)) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "充電中"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "放電中"
            BatteryManager.BATTERY_STATUS_FULL -> "已充飽"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "未充電"
            else -> "未知"
        }
        val source = when (extra(BatteryManager.EXTRA_PLUGGED)) {
            0 -> "電池"
            BatteryManager.BATTERY_PLUGGED_AC -> "充電器"
            BatteryManager.BATTERY_PLUGGED_USB -> "USB"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "無線充電"
            BatteryManager.BATTERY_PLUGGED_DOCK -> "底座"
            else -> "未知"
        }
        val health = when (extra(BatteryManager.EXTRA_HEALTH)) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "良好"
            BatteryManager.BATTERY_HEALTH_COLD -> "過冷"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "過熱"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "電壓過高"
            BatteryManager.BATTERY_HEALTH_DEAD -> "失效"
            BatteryManager.BATTERY_HEALTH_UNSPECIFIED_FAILURE -> "異常"
            else -> "未知"
        }
        val details = buildString {
            append("電量　$percent（$status）\n電源　$source\n健康狀態　$health")
            if (info?.hasExtra(BatteryManager.EXTRA_TEMPERATURE) == true) {
                append("\n溫度　${extra(BatteryManager.EXTRA_TEMPERATURE) / 10.0} °C")
            }
            val voltage = extra(BatteryManager.EXTRA_VOLTAGE)
            if (voltage > 0) append("\n電壓　$voltage mV")
        }
        dialog = tool("電池狀態").setMessage(details)
            .setNegativeButton("關閉") { _, _ -> panel() }
            .setPositiveButton("系統耗電資訊") { _, _ -> settings(Intent(Intent.ACTION_POWER_USAGE_SUMMARY)) }
            .show()
    }

    private enum class Mode(val label: String) {
        TAP("點一下切換亮暗"),
        DELAY("點一下，延遲 3 秒切換"),
        ANGLE("直立亮、平放暗"),
        SHAKE("搖動切換亮暗")
    }

    private var mode = Mode.TAP
    private var lit = true
    private lateinit var light: FrameLayout
    private lateinit var selector: Button
    private val sensors by lazy { getSystemService(SensorManager::class.java) }
    private var upright: Boolean? = null
    private var lastShake = 0L
    private var pending = false
    private val delayed = Runnable {
        pending = false
        if (active) illuminate(!lit)
    }

    @Suppress("DEPRECATION")
    private fun screenLight(state: Bundle?) {
        mode = Mode.entries[state?.getInt("mode") ?: 0]
        lit = state?.getBoolean("lit") ?: true
        val theme = ContextThemeWrapper(this, android.R.style.Theme_Material_Light_NoActionBar)
        light = FrameLayout(theme).apply {
            systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
            isFocusable = true
            setOnClickListener {
                if (mode == Mode.DELAY) {
                    pending = !pending
                    if (pending) postDelayed(delayed, 3000L) else removeCallbacks(delayed)
                    selector.text = if (pending) "再點螢幕取消延遲" else "方式：${mode.label}"
                } else {
                    illuminate(!lit)
                }
            }
        }
        selector = Button(theme).apply {
            setOnClickListener {
                dialog = AlertDialog.Builder(this@PanelTools, android.R.style.Theme_Material_Light_Dialog_Alert)
                    .setTitle("螢幕燈切換方式")
                    .setSingleChoiceItems(Mode.entries.map { it.label }.toTypedArray(), mode.ordinal) { list, index ->
                        list.dismiss()
                        stopLightControls()
                        mode = Mode.entries[index]
                        startLightControls()
                    }.show()
            }
        }
        val controls = LinearLayout(theme).apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), 0, dp(12), dp(28))
            addView(selector, LinearLayout.LayoutParams(0, -2, 1f))
            addView(Button(theme).apply {
                text = "結束"
                setOnClickListener { panel() }
            })
        }
        light.addView(controls, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        setContentView(light)
    }

    private fun illuminate(on: Boolean) {
        lit = on
        light.setBackgroundColor(if (on) Color.WHITE else Color.BLACK)
        light.contentDescription = if (on) "螢幕燈已亮，點一下調暗" else "螢幕燈已暗，點一下調亮"
        selector.text = "方式：${mode.label}"
        window.attributes = window.attributes.apply { screenBrightness = if (on) 1f else 0.03f }
    }

    override fun onResume() {
        super.onResume()
        active = true
        if (::light.isInitialized) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            startLightControls()
        }
    }

    override fun onPause() {
        active = false
        if (::light.isInitialized) {
            stopLightControls()
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            window.attributes = window.attributes.apply { screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE }
        }
        super.onPause()
    }

    private fun startLightControls() {
        if (!active) return
        if (mode == Mode.ANGLE || mode == Mode.SHAKE) {
            val sensor = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            if (sensor == null || !sensors.registerListener(this, sensor, SensorManager.SENSOR_DELAY_UI)) {
                mode = Mode.TAP
                Toast.makeText(this, "無法使用加速度感測器，已改用點擊切換。", Toast.LENGTH_SHORT).show()
            }
        }
        illuminate(lit)
    }

    private fun stopLightControls() {
        light.removeCallbacks(delayed)
        pending = false
        upright = null
        if (mode == Mode.ANGLE || mode == Mode.SHAKE) sensors.unregisterListener(this)
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!active) return
        val (x, y, z) = event.values
        val g = SensorManager.GRAVITY_EARTH
        when (mode) {
            Mode.ANGLE -> {
                // 只在姿態切換時控制亮暗，保留手動點擊的結果。
                val next = when {
                    abs(z) > 0.85f * g -> false
                    abs(z) < 0.5f * g -> true
                    else -> return
                }
                if (next != upright) illuminate(next)
                upright = next
            }
            Mode.SHAKE -> {
                if (x * x + y * y + z * z > 4 * g * g && event.timestamp - lastShake > 800_000_000L) {
                    lastShake = event.timestamp
                    illuminate(!lit)
                }
            }
            else -> Unit
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
}
