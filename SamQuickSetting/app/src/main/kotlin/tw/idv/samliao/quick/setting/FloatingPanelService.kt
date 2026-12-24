package tw.idv.samliao.quick.setting

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import kotlin.math.abs
import kotlin.math.max

class FloatingPanelService : Service() {
    companion object {
        fun open(context: Context) {
            if (!QuickActions.canDrawOverlays(context)) return
            runCatching { context.startService(Intent(context, FloatingPanelService::class.java)) }
                .onFailure { Toast.makeText(context, R.string.action_failed, Toast.LENGTH_SHORT).show() }
        }
    }

    private lateinit var windowManager: WindowManager
    private var panelView: View? = null
    private lateinit var panelLayout: PanelConfig.Layout
    private var actionLayerView: View? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WindowManager::class.java)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        showPanel()
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (panelView != null) showPanel(panelLayout)
    }

    override fun onDestroy() {
        removePanel()
        super.onDestroy()
    }

    private fun removePanel() {
        panelView?.let { runCatching { windowManager.removeView(it) } }
        panelView = null
    }

    private fun showPanel(current: PanelConfig.Layout? = null) {
        removePanel()
        if (!QuickActions.canDrawOverlays(this)) {
            stopSelf()
            return
        }

        val background = PanelConfig.background(this)
        val layout = current ?: PanelConfig.loadLayout(this)
        panelLayout = layout
        val grid = layout.grid
        val locked = PanelConfig.isLocked(this)
        DebugLog.write(this, "panel show items=${layout.items.size} grid=${grid.columns}x${grid.rows} locked=$locked")

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
            setBackground(if (isLandscape()) getDrawable(background.drawableRes) else null)
        }

        val workspace = FrameLayout(this).apply {
            this.background = getDrawable(background.drawableRes)
            minimumHeight = dp(8) * (grid.rows + 1) + dp(112) * grid.rows
        }
        val deleteTarget = deleteBall()
        val actionLayer = FrameLayout(this).apply {
            visibility = View.GONE
            addView(deleteTarget, FrameLayout.LayoutParams(dp(72), dp(72), Gravity.RIGHT or Gravity.BOTTOM).apply {
                rightMargin = dp(8)
                bottomMargin = dp(8)
            })
        }
        actionLayerView = actionLayer
        val container = FrameLayout(this).apply {
            addView(ScrollView(this@FloatingPanelService).apply {
                isFillViewport = true
                addView(workspace, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
            })
            addView(actionLayer)
        }
        if (isLandscape()) {
            root.orientation = LinearLayout.HORIZONTAL
            root.addView(container, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                rightMargin = dp(6)
            })
        } else {
            root.addView(container, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        }

        val buttons = layout.items.mapIndexedNotNull { index, item ->
            createPanelItem(item)?.let { index to it }
        }
        fun placeButtons() {
            val metrics = gridMetrics(grid, workspace)
            buttons.forEach { (index, button) ->
                val cell = panelLayout.cells[index]
                val span = PanelConfig.itemCellCount(layout.items[index], grid)
                button.layoutParams = FrameLayout.LayoutParams(metrics.stepX * span - metrics.gap, metrics.stepY - metrics.gap).apply {
                    leftMargin = metrics.gap + cell.column * metrics.stepX
                    topMargin = metrics.gap + cell.row * metrics.stepY
                }
            }
        }
        buttons.forEach { (index, button) ->
            workspace.addView(button, 1, 1)
            if (!locked) makeMovable(workspace, button, index, actionLayer, deleteTarget, ::placeButtons)
        }
        workspace.addOnLayoutChangeListener { _, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom ->
            if (right - left != oldRight - oldLeft || bottom - top != oldBottom - oldTop) placeButtons()
        }

        val tools = LinearLayout(this).apply {
            orientation = if (isLandscape()) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
            addView(toolButton(getString(R.string.settings_panel), "", action = ::openSettings), toolButtonParams(first = true))
            addView(toolButton(getString(R.string.close_panel), "", action = ::stopSelf), toolButtonParams(first = false))
        }
        root.addView(tools, toolPanelParams())

        val params = WindowManager.LayoutParams(
            panelWidth(),
            panelHeight(),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_DIM_BEHIND,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
            dimAmount = 0.35f
        }
        runCatching { windowManager.addView(root, params) }
            .onSuccess { panelView = root }
            .onFailure {
                DebugLog.write(this, "panel add failed: $it")
                stopSelf()
            }
    }

    private fun openSettings() {
        DebugLog.write(this, "panel open settings")
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        stopSelf()
    }

    private fun createPanelItem(item: String): View? =
        when {
            item.startsWith(PanelConfig.PREFIX_SETTING) -> {
                val id = item.removePrefix(PanelConfig.PREFIX_SETTING)
                if (id == "brightness" || id == "volume") {
                    val isVolume = id == "volume"
                    sliderToolButton(
                        PanelConfig.settingLabel(this, id),
                        QuickActions.panelStatus(this, id),
                        if (isVolume) R.drawable.ic_volume_control else QuickActions.panelIcon(this, id),
                        QuickActions.panelColor(this, id),
                        if (isVolume) QuickActions.volumeIndex(this) else QuickActions.brightnessPercent(this),
                        if (isVolume) QuickActions.volumeMax(this) else 100,
                        showAccentLine = id == "brightness",
                        progressText = { value ->
                            if (isVolume) "${QuickActions.volumePercent(this, value)}%" else "$value%"
                        },
                        currentProgress = {
                            if (isVolume) QuickActions.volumeIndex(this) else QuickActions.brightnessPercent(this)
                        },
                        onProgress = { value ->
                            if (isVolume) {
                                QuickActions.setVolumeIndex(this, value)
                            } else {
                                QuickActions.setBrightnessPercent(this, value)
                                value
                            }
                        }
                    )
                } else {
                    val lineOnly = isLineOnlySwitch(id)
                    val showLine = lineOnly || id == "wifi" || id == "battery"
                    toolButton(
                        PanelConfig.settingLabel(this, id),
                        if (lineOnly) "" else QuickActions.panelStatus(this, id),
                        QuickActions.panelIcon(this, id),
                        QuickActions.panelColor(this, id),
                        showAccentLine = showLine
                    ) {
                        if (!QuickActions.run(this, id)) {
                            Toast.makeText(this, R.string.action_failed, Toast.LENGTH_SHORT).show()
                            return@toolButton
                        }
                        showPanel()
                    }
                }
            }
            item.startsWith(PanelConfig.PREFIX_APP) -> {
                val packageName = item.removePrefix(PanelConfig.PREFIX_APP)
                toolButton("", PanelConfig.appLabel(this, packageName), R.drawable.ic_apps, iconDrawable = appIcon(packageName)) {
                    if (QuickActions.launchApp(this, packageName)) {
                        stopSelf()
                    } else {
                        Toast.makeText(this, R.string.action_failed, Toast.LENGTH_SHORT).show()
                    }
                }
            }
            else -> null
        }

    private fun toolButton(
        title: String,
        status: String,
        iconRes: Int = 0,
        accentColor: Int = 0xFF8EA2AD.toInt(),
        iconDrawable: Drawable? = null,
        showAccentLine: Boolean = false,
        action: () -> Unit
    ): LinearLayout =
        baseToolButton(title, status, iconRes, accentColor, iconDrawable, showAccentLine = showAccentLine, action = action)

    private fun sliderToolButton(
        title: String,
        status: String,
        iconRes: Int,
        accentColor: Int,
        progress: Int,
        maxProgress: Int,
        showAccentLine: Boolean,
        progressText: (Int) -> String,
        currentProgress: () -> Int,
        onProgress: (Int) -> Int
    ): LinearLayout =
        baseToolButton(title, status, iconRes, accentColor, null, textBesideIcon = true, showAccentLine = showAccentLine, clickable = false).apply {
            val statusText = firstTextView(this)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            addView(SeekBar(this@FloatingPanelService).apply {
                max = maxProgress
                minHeight = dp(48)
                setPadding(0, dp(4), 0, 0)
                this.progress = progress.coerceIn(0, maxProgress)
                progressTintList = ColorStateList.valueOf(0xFFD7F57A.toInt())
                progressBackgroundTintList = ColorStateList.valueOf(0x668EA2AD.toInt())
                thumbTintList = ColorStateList.valueOf(0xFFD7F57A.toInt())
                splitTrack = false
                var lastApplied = progress.coerceIn(0, maxProgress)
                setOnTouchListener { seek, event ->
                    seek.parent?.requestDisallowInterceptTouchEvent(true)
                    if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                        actionLayerView?.visibility = View.GONE
                        lastApplied = currentProgress().coerceIn(0, max)
                        this.progress = lastApplied
                        statusText?.text = progressText(lastApplied)
                        DebugLog.write(this@FloatingPanelService, "slider start title=$title progress=${this.progress}")
                    }
                    false
                }
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar?, value: Int, fromUser: Boolean) {
                        if (fromUser) {
                            onProgress(value)
                            lastApplied = value
                            statusText?.text = progressText(lastApplied)
                        }
                    }

                    override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit

                    override fun onStopTrackingTouch(seekBar: SeekBar?) {
                        val progressValue = seekBar?.progress ?: progress
                        lastApplied = progressValue
                        statusText?.text = progressText(lastApplied)
                        DebugLog.write(this@FloatingPanelService, "slider stop title=$title applied=$lastApplied progress=${seekBar?.progress}")
                    }
                })
            }, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ))
        }

    private fun firstTextView(view: View): TextView? {
        if (view is TextView) return view
        if (view !is ViewGroup) return null
        for (i in 0 until view.childCount) {
            firstTextView(view.getChildAt(i))?.let { return it }
        }
        return null
    }

    private fun baseToolButton(
        title: String,
        status: String,
        iconRes: Int,
        accentColor: Int,
        iconDrawable: Drawable?,
        textBesideIcon: Boolean = false,
        showAccentLine: Boolean = false,
        clickable: Boolean = true,
        action: () -> Unit = {}
    ): LinearLayout =
        LinearLayout(this).apply {
            val hasIcon = iconDrawable != null || iconRes != 0
            val displayText = if (status.isNotBlank() || hasIcon) status else title
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            clipChildren = false
            clipToPadding = false
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = toolBackground()
            contentDescription = listOf(title, status).filter { it.isNotBlank() }.joinToString(" ")
            isClickable = clickable
            if (hasIcon && textBesideIcon) {
                addView(LinearLayout(this@FloatingPanelService).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addIcon(iconRes, iconDrawable, dp(38), dp(38))
                    addStatusText(displayText, 20f, width = 0, weight = 1f)
                }, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ))
            } else if (hasIcon) {
                addView(LinearLayout(this@FloatingPanelService).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    addIcon(iconRes, iconDrawable, dp(36), dp(36), rightMargin = 0, bottomMargin = dp(5))
                    if (displayText.isNotBlank()) {
                        addStatusText(displayText, 16f)
                    }
                }, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    0,
                    1f
                ))
            } else {
                addStatusText(displayText, 18f, weight = 1f)
            }
            if (showAccentLine) {
                addView(View(this@FloatingPanelService).apply {
                    setBackgroundColor(accentColor)
                }, LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(5)
                ).apply {
                    topMargin = dp(5)
                })
            }
            if (clickable) {
                setOnClickListener {
                    DebugLog.write(this@FloatingPanelService, "button click title=$title status=$status")
                    action()
                }
            }
        }

    private fun LinearLayout.addIcon(
        iconRes: Int,
        iconDrawable: Drawable?,
        width: Int,
        height: Int,
        rightMargin: Int = dp(8),
        bottomMargin: Int = 0
    ) {
        addView(ImageView(this@FloatingPanelService).apply {
            if (iconDrawable != null) {
                setImageDrawable(iconDrawable)
            } else {
                setImageResource(iconRes)
            }
            alpha = 0.9f
        }, LinearLayout.LayoutParams(width, height).apply {
            this.rightMargin = rightMargin
            this.bottomMargin = bottomMargin
        })
    }

    private fun LinearLayout.addStatusText(
        textValue: String,
        size: Float,
        width: Int = LinearLayout.LayoutParams.MATCH_PARENT,
        weight: Float = 0f
    ) {
        addView(TextView(this@FloatingPanelService).apply {
            text = textValue
            textSize = size
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            maxLines = 2
        }, LinearLayout.LayoutParams(
            width,
            LinearLayout.LayoutParams.WRAP_CONTENT,
            weight
        ))
    }

    private fun isLineOnlySwitch(id: String): Boolean =
        id == "rotation" || id == "sync" || id == "torch" || id == "bluetooth" || id == "location" || id == "hotspot" || id == "nfc"

    private fun deleteBall(): ImageView =
        ImageView(this).apply {
            setImageResource(R.drawable.ic_trash)
            setPadding(dp(18), dp(18), dp(18), dp(18))
            background = deleteBallBackground()
            alpha = 0.92f
        }

    private fun appIcon(packageName: String): Drawable? =
        runCatching { packageManager.getApplicationIcon(packageName) }.getOrNull()

    private fun makeMovable(
        workspace: FrameLayout,
        view: View,
        index: Int,
        actionLayer: View,
        deleteTarget: View,
        placeButtons: () -> Unit
    ) {
        val key = "$index:${panelLayout.items[index]}"
        var downRawX = 0f
        var downRawY = 0f
        var startX = 0
        var startY = 0
        var moved = false
        var editMode = false
        var longPress = Runnable {}
        view.setOnTouchListener { target, event ->
            val params = target.layoutParams as FrameLayout.LayoutParams
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (isSliderControlTouch(target, event.x, event.y)) return@setOnTouchListener false
                    val scroll = workspace.parent as ScrollView
                    if (!scroll.canScrollVertically(-1) && !scroll.canScrollVertically(1)) {
                        scroll.requestDisallowInterceptTouchEvent(true)
                    }
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = params.leftMargin
                    startY = params.topMargin
                    moved = false
                    editMode = false
                    longPress = Runnable {
                        if (!target.isAttachedToWindow) return@Runnable
                        scroll.requestDisallowInterceptTouchEvent(true)
                        editMode = true
                        DebugLog.write(this, "drag edit key=$key")
                        actionLayer.visibility = View.VISIBLE
                        actionLayer.bringToFront()
                    }
                    target.postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                    target.bringToFront()
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - downRawX).toInt()
                    val dy = (event.rawY - downRawY).toInt()
                    if (abs(dx) > dp(4) || abs(dy) > dp(4)) {
                        moved = true
                        target.removeCallbacks(longPress)
                    }
                    params.leftMargin = (startX + dx).coerceIn(0, max(0, workspace.width - target.width))
                    params.topMargin = (startY + dy).coerceIn(0, max(0, workspace.height - target.height))
                    target.layoutParams = params
                    true
                }
                MotionEvent.ACTION_UP -> {
                    target.removeCallbacks(longPress)
                    actionLayer.visibility = View.GONE
                    if (editMode && isOver(deleteTarget, event.rawX, event.rawY)) {
                        DebugLog.write(this, "drag delete key=$key")
                        PanelConfig.removeAt(this, panelLayout, index)
                        showPanel()
                    } else if (moved) {
                        val grid = panelLayout.grid
                        val metrics = gridMetrics(grid, workspace)
                        val span = PanelConfig.itemCellCount(panelLayout.items[index], grid)
                        val cell = PanelConfig.Cell(
                            ((params.leftMargin - metrics.gap + metrics.stepX / 2) / metrics.stepX).coerceIn(0, grid.columns - span),
                            ((params.topMargin - metrics.gap + metrics.stepY / 2) / metrics.stepY).coerceIn(0, grid.rows - 1)
                        )
                        panelLayout = PanelConfig.move(this, panelLayout, index, cell)
                        placeButtons()
                        DebugLog.write(this, "drag move key=$key cell=$cell")
                    } else {
                        params.leftMargin = startX
                        params.topMargin = startY
                        target.layoutParams = params
                        if (!editMode) target.performClick()
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    target.removeCallbacks(longPress)
                    actionLayer.visibility = View.GONE
                    params.leftMargin = startX
                    params.topMargin = startY
                    target.layoutParams = params
                    true
                }
                else -> false
            }
        }
    }

    private fun isTouchInsideSeekBar(view: View, x: Float, y: Float): Boolean {
        if (view is SeekBar) return x >= -dp(12) && x <= view.width + dp(12) && y >= -dp(28) && y <= view.height + dp(28)
        if (view !is ViewGroup) return false
        for (i in 0 until view.childCount) {
            val child = view.getChildAt(i)
            if (child.visibility == View.VISIBLE && isTouchInsideSeekBar(child, x - child.left, y - child.top)) return true
        }
        return false
    }

    private fun isSliderControlTouch(view: View, x: Float, y: Float): Boolean {
        if (!hasSeekBar(view)) return false
        return isTouchInsideSeekBar(view, x, y) || y >= view.height * 0.45f
    }

    private fun hasSeekBar(view: View): Boolean {
        if (view is SeekBar) return true
        if (view !is ViewGroup) return false
        for (i in 0 until view.childCount) {
            if (hasSeekBar(view.getChildAt(i))) return true
        }
        return false
    }

    private fun isOver(view: View, rawX: Float, rawY: Float): Boolean {
        val location = IntArray(2)
        view.getLocationOnScreen(location)
        return rawX >= location[0] &&
            rawX <= location[0] + view.width &&
            rawY >= location[1] &&
            rawY <= location[1] + view.height
    }

    private fun gridMetrics(grid: PanelConfig.Grid, workspace: View): GridMetrics {
        val gap = dp(8)
        return GridMetrics(
            gap,
            max(gap + 1, (workspace.width - gap) / grid.columns),
            max(gap + 1, (workspace.height - gap) / grid.rows)
        )
    }

    private fun toolBackground() = GradientDrawable().apply {
        setColor(0xCC111820.toInt())
        setStroke(dp(1), 0x668EA2AD)
    }

    private fun deleteBallBackground() = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(0xFFFF8200.toInt())
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun toolButtonParams(first: Boolean): LinearLayout.LayoutParams =
        if (isLandscape()) {
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply {
                if (first) bottomMargin = dp(4) else topMargin = dp(4)
            }
        } else {
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply {
                if (first) rightMargin = dp(4) else leftMargin = dp(4)
            }
        }

    private fun toolPanelParams(): LinearLayout.LayoutParams =
        if (isLandscape()) {
            LinearLayout.LayoutParams(dp(96), LinearLayout.LayoutParams.MATCH_PARENT)
        } else {
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)).apply {
                topMargin = dp(8)
            }
        }

    private fun panelWidth(): Int =
        resources.displayMetrics.widthPixels - if (isLandscape()) dp(152) else dp(28)

    private fun panelHeight(): Int =
        resources.displayMetrics.heightPixels - if (isLandscape()) dp(88) else dp(104)

    private fun isLandscape(): Boolean =
        resources.displayMetrics.widthPixels > resources.displayMetrics.heightPixels

    private data class GridMetrics(val gap: Int, val stepX: Int, val stepY: Int)
}
