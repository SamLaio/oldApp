package tw.idv.samliao.quick.setting

import android.app.AppOpsManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Point
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs
import kotlin.math.max

class PanelHandleService : Service() {
    private lateinit var windowManager: WindowManager
    private var handleView: View? = null
    private val handler = Handler(Looper.getMainLooper())
    private var active = false
    private var lastRecoveryAt: Long? = null
    private val overlayListener = AppOpsManager.OnOpChangedListener { _, _ ->
        handler.post { if (active && !canRun(this)) stopHandle() }
    }
    private val attachListener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(view: View) = Unit

        override fun onViewDetachedFromWindow(view: View) {
            if (view !== handleView) return
            handleView = null
            if (!active) return
            val previous = lastRecoveryAt
            if (!canRun(this@PanelHandleService) ||
                (previous != null && SystemClock.uptimeMillis() - previous < RECOVERY_COOLDOWN_MS)
            ) {
                stopHandle()
                return
            }
            handler.postDelayed({
                if (active && handleView == null) {
                    lastRecoveryAt = SystemClock.uptimeMillis()
                    refreshHandle()
                }
            }, 350L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WindowManager::class.java)
        runCatching {
            getSystemService(AppOpsManager::class.java).startWatchingMode(
                AppOpsManager.OPSTR_SYSTEM_ALERT_WINDOW, packageName, overlayListener
            )
        }.onFailure { DebugLog.write(this, "edge handle permission watch failed: $it") }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!canRun(this)) {
            stopHandle()
            return START_NOT_STICKY
        }
        // 使用者可能剛允許通知，服務執行中也要更新同一則通知。
        try {
            startHandleForeground()
        } catch (e: RuntimeException) {
            DebugLog.write(this, "edge handle foreground failed: $e")
            stopHandle()
            return START_NOT_STICKY
        }
        // 視窗剛脫離時，由排定的恢復工作套用最新設定。
        if (active && handleView == null) return START_STICKY
        active = true
        refreshHandle()
        return if (active) START_STICKY else START_NOT_STICKY
    }

    private fun startHandleForeground() {
        val channel = NotificationChannel(CHANNEL_ID, getString(R.string.edge_handle_channel), NotificationManager.IMPORTANCE_LOW)
        channel.setShowBadge(false)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        val settings = Intent(this, EdgeHandleSettingsActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val openPanel = Intent(this, PanelLauncherActivity::class.java).setAction(QuickActions.ACTION_SHOW_PANEL)
        val notification = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_preferences)
            .setContentTitle(getString(R.string.edge_handle_active))
            .setContentText(getString(R.string.edge_handle_notification))
            .setContentIntent(PendingIntent.getActivity(this, 0, settings, PendingIntent.FLAG_IMMUTABLE))
            .addAction(Notification.Action.Builder(
                null, getString(R.string.open_panel),
                PendingIntent.getActivity(this, 1, openPanel, PendingIntent.FLAG_IMMUTABLE)
            ).build())
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun stopHandle() {
        active = false
        stopSelf()
    }

    override fun onDestroy() {
        active = false
        handler.removeCallbacksAndMessages(null)
        runCatching { getSystemService(AppOpsManager::class.java).stopWatchingMode(overlayListener) }
        handleView?.let {
            it.removeOnAttachStateChangeListener(attachListener)
            runCatching { windowManager.removeView(it) }
        }
        handleView = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (active && handleView != null) refreshHandle()
    }

    private fun refreshHandle() {
        if (!canRun(this)) return stopHandle()
        try {
            showHandle()
        } catch (e: RuntimeException) {
            DebugLog.write(this, "edge handle layout failed: $e")
            stopHandle()
        }
    }

    private fun showHandle() {
        val screen = screenSize()
        val touchWidth = dp(touchWidthDp(this)).coerceAtMost(screen.first)
        val height = dp(lengthDp(this)).coerceAtMost(screen.second)
        val visibleWidth = dp(widthDp(this)).coerceAtMost(touchWidth)
        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val onRight = prefs.getBoolean(orientationKey(KEY_RIGHT), prefs.getBoolean(KEY_RIGHT, true))
        val yKey = orientationKey(KEY_Y_FRACTION)
        val savedY = when {
            prefs.contains(yKey) -> prefs.getFloat(yKey, 0.5f)
            isLandscape() -> 0.28f
            else -> prefs.getFloat(KEY_Y_FRACTION, 0.5f)
        }
        val params = WindowManager.LayoutParams(
            touchWidth,
            height,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            applyFullScreenLayoutFlags()
            x = if (onRight) screen.first - touchWidth else 0
            y = clampY((savedY * screen.second).toInt(), screen.second, height)
        }

        handleView?.let {
            updateVisibleHandle(it, onRight, visibleWidth)
            it.setOnTouchListener(handleTouchListener(params))
            windowManager.updateViewLayout(it, params)
            DebugLog.write(this, "edge handle reposition landscape=${isLandscape()} right=$onRight x=${params.x} y=${params.y} screen=${screen.first}x${screen.second}")
            return
        }
        val handle = FrameLayout(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            addView(TextView(this@PanelHandleService).apply {
                text = "≡"
                textSize = 22f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                alpha = 0.86f
                background = handleBackground(onRight)
            }, visibleHandleParams(onRight, visibleWidth))
            setOnTouchListener(handleTouchListener(params))
            addOnAttachStateChangeListener(attachListener)
        }

        windowManager.addView(handle, params)
        handleView = handle
    }

    private fun handleTouchListener(params: WindowManager.LayoutParams): View.OnTouchListener {
        val tapSlop = ViewConfiguration.get(this).scaledTouchSlop * 4
        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var tracking = false
        var moved = false
        return View.OnTouchListener { view, event ->
            if (!active || view !== handleView) return@OnTouchListener false
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                downRawX = event.rawX
                downRawY = event.rawY
                startX = params.x
                startY = params.y
                moved = false
                tracking = true
                return@OnTouchListener true
            }
            if (!tracking) return@OnTouchListener false
            when (event.actionMasked) {
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).toInt()
                    val dy = (event.rawY - downRawY).toInt()
                    if (!moved && abs(dx) <= tapSlop && abs(dy) <= tapSlop) return@OnTouchListener true
                    moved = true
                    val (width, height) = screenSize()
                    params.x = (startX + dx).coerceIn(0, (width - params.width).coerceAtLeast(0))
                    params.y = clampY(startY + dy, height, params.height)
                    updatePosition(view, params)
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    tracking = false
                    if (event.actionMasked == MotionEvent.ACTION_UP) {
                        DebugLog.write(this, "edge handle up moved=$moved tap=${!moved} dx=${event.rawX - downRawX} dy=${event.rawY - downRawY}")
                    }
                    if (moved) {
                        snapToEdge(view, params)
                    } else if (event.actionMasked == MotionEvent.ACTION_UP) {
                        DebugLog.write(this, "edge handle open panel")
                        FloatingPanelService.open(this)
                    }
                }
            }
            true
        }
    }

    private fun updatePosition(view: View, params: WindowManager.LayoutParams): Boolean =
        try {
            windowManager.updateViewLayout(view, params)
            true
        } catch (e: RuntimeException) {
            DebugLog.write(this, "edge handle move failed: $e")
            stopHandle()
            false
        }

    private fun snapToEdge(view: View, params: WindowManager.LayoutParams) {
        val (screenWidth, screenHeight) = screenSize()
        val onRight = params.x + params.width / 2 >= screenWidth / 2
        params.x = if (onRight) (screenWidth - params.width).coerceAtLeast(0) else 0
        params.y = clampY(params.y, screenHeight, params.height)
        updateVisibleHandle(view, onRight, dp(widthDp(this)))
        if (!updatePosition(view, params)) return
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putBoolean(orientationKey(KEY_RIGHT), onRight)
            .putFloat(orientationKey(KEY_Y_FRACTION), params.y.toFloat() / screenHeight.coerceAtLeast(1))
            .apply()
        DebugLog.write(this, "edge handle move right=$onRight y=${params.y}")
    }

    private fun visibleHandleParams(onRight: Boolean, width: Int) =
        FrameLayout.LayoutParams(width, FrameLayout.LayoutParams.MATCH_PARENT).apply {
            gravity = if (onRight) Gravity.RIGHT else Gravity.LEFT
        }

    private fun updateVisibleHandle(view: View, onRight: Boolean, width: Int) {
        val frame = view as? FrameLayout ?: return
        frame.setBackgroundColor(Color.TRANSPARENT)
        val child = frame.getChildAt(0) ?: return
        child.background = handleBackground(onRight)
        child.layoutParams = visibleHandleParams(onRight, width)
    }

    private fun handleBackground(onRight: Boolean) = GradientDrawable().apply {
        setColor(0xCC102027.toInt())
        setStroke(dp(1), 0xAA4DD0E1.toInt())
        val r = dp(14).toFloat()
        cornerRadii = if (onRight) {
            floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r)
        } else {
            floatArrayOf(0f, 0f, r, r, r, r, 0f, 0f)
        }
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun WindowManager.LayoutParams.applyFullScreenLayoutFlags() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            fitInsetsTypes = 0
        } else {
            @Suppress("DEPRECATION")
            systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        }
    }

    private fun clampY(y: Int, screenHeight: Int, handleHeight: Int): Int {
        val bottom = (screenHeight - handleHeight).coerceAtLeast(0)
        val top = dp(72).coerceAtMost(bottom)
        return y.coerceIn(top, max(top, bottom - dp(96)))
    }

    private fun orientationKey(key: String): String =
        if (isLandscape()) {
            "landscape_$key"
        } else {
            "portrait_$key"
        }

    private fun isLandscape(): Boolean =
        resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    private fun screenSize(): Pair<Int, Int> =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            windowManager.maximumWindowMetrics.bounds.let { it.width() to it.height() }
        } else {
            @Suppress("DEPRECATION")
            Point().also { windowManager.defaultDisplay.getRealSize(it) }.let { it.x to it.y }
        }

    companion object {
        const val PREFS = "panel_handle"
        private const val CHANNEL_ID = "edge_handle"
        private const val NOTIFICATION_ID = 1
        private const val RECOVERY_COOLDOWN_MS = 5_000L
        private const val DEFAULT_WIDTH_DP = 10
        private const val MIN_TOUCH_WIDTH_DP = 48
        private const val DEFAULT_LENGTH_DP = 96
        private const val KEY_RIGHT = "right"
        private const val KEY_ENABLED = "enabled"
        private const val KEY_WIDTH_DP = "width_dp"
        private const val KEY_LENGTH_DP = "length_dp"
        private const val KEY_Y_FRACTION = "y_fraction"

        fun isEnabled(context: android.content.Context): Boolean =
            context.getSharedPreferences(PREFS, MODE_PRIVATE)
                .getBoolean(KEY_ENABLED, false)

        private fun canRun(context: Context) = isEnabled(context) && QuickActions.canDrawOverlays(context)

        fun sync(context: Context) {
            val intent = Intent(context, PanelHandleService::class.java)
            try {
                if (canRun(context)) context.startForegroundService(intent) else context.stopService(intent)
            } catch (e: RuntimeException) {
                DebugLog.write(context, "edge handle service failed: $e")
                Toast.makeText(context, R.string.action_failed, Toast.LENGTH_SHORT).show()
            }
        }

        fun setEnabled(context: Context, enabled: Boolean) {
            context.getSharedPreferences(PREFS, MODE_PRIVATE)
                .edit()
                .putBoolean(KEY_ENABLED, enabled)
                .apply()
            sync(context)
        }

        fun widthDp(context: android.content.Context): Int =
            context.getSharedPreferences(PREFS, MODE_PRIVATE)
                .getInt(KEY_WIDTH_DP, DEFAULT_WIDTH_DP)
                .coerceIn(6, 40)

        fun setWidthDp(context: android.content.Context, widthDp: Int) {
            context.getSharedPreferences(PREFS, MODE_PRIVATE)
                .edit()
                .putInt(KEY_WIDTH_DP, widthDp.coerceIn(6, 40))
                .apply()
        }

        fun touchWidthDp(context: android.content.Context): Int =
            max(widthDp(context), if (context.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) 96 else MIN_TOUCH_WIDTH_DP)

        fun lengthDp(context: android.content.Context): Int =
            context.getSharedPreferences(PREFS, MODE_PRIVATE)
                .getInt(KEY_LENGTH_DP, DEFAULT_LENGTH_DP)
                .coerceIn(48, 240)

        fun setLengthDp(context: android.content.Context, lengthDp: Int) {
            context.getSharedPreferences(PREFS, MODE_PRIVATE)
                .edit()
                .putInt(KEY_LENGTH_DP, lengthDp.coerceIn(48, 240))
                .apply()
        }
    }
}
