package tw.idv.samliao.quick.setting

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.IBinder
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageButton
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
    private var panelWindow: FrameLayout? = null
    private var panelView: View? = null
    private var panelScroll: ScrollView? = null
    private var draft: PanelConfig.Draft? = null
    private var dialogs: PanelEditDialogs? = null
    private var monitor: PanelStateMonitor? = null
    private val refreshers = mutableMapOf<String, MutableList<() -> Unit>>()
    private var cancelDrag: (() -> Unit)? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WindowManager::class.java)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (draft == null || panelView == null || !QuickActions.canDrawOverlays(this)) showPanel()
        return START_NOT_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (panelView != null) showPanel()
    }

    override fun onDestroy() {
        removePanel()
        draft = null
        super.onDestroy()
    }

    private fun stopMonitor() {
        runCatching { monitor?.stop() }.onFailure { DebugLog.write(this, "monitor stop failed: $it") }
        monitor = null
    }

    private fun removePanel() {
        clearContent()
        panelWindow?.let { runCatching { windowManager.removeView(it) } }
        panelWindow = null
    }

    private fun clearContent() {
        panelView = null
        dialogs?.dismiss()
        dialogs = null
        stopMonitor()
        refreshers.clear()
        cancelDrag?.invoke()
        panelScroll = null
    }

    private fun isCurrent(view: View) = panelView != null && view.isAttachedToWindow && view.rootView === panelWindow

    private fun bind(id: String, preview: Boolean, update: () -> Unit) {
        if (!preview) refreshers.getOrPut(id) { mutableListOf() }.add(update)
        update()
    }

    private fun refresh(id: String) {
        refreshers[id]?.forEach { it() }
    }

    private fun showPanel(keepScroll: Boolean = true) {
        val previousScroll = if (keepScroll) panelScroll?.scrollY ?: 0 else 0
        if (!QuickActions.canDrawOverlays(this)) {
            removePanel()
            stopSelf()
            return
        }
        clearContent()

        val edit = draft
        val number = edit?.number ?: PanelConfig.activePanel(this)
        val count = edit?.count ?: PanelConfig.panelCount(this)
        val background = edit?.background ?: PanelConfig.background(this)
        val layout = edit?.layout ?: PanelConfig.loadLayout(this)
        val grid = layout.grid
        DebugLog.write(this, "panel show $number/$count items=${layout.items.size} grid=${grid.columns}x${grid.rows} editing=${edit != null}")

        val landscape = isLandscape()
        val root = LinearLayout(this).apply {
            orientation = if (landscape) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            isMotionEventSplittingEnabled = false
            setPadding(dp(8), dp(8), dp(8), dp(8))
            if (landscape) setBackgroundResource(background.drawableRes)
        }
        if (edit != null) {
            dialogs = PanelEditDialogs(this, edit) {
                if (panelView === root && draft === edit) {
                    showPanel(keepScroll = edit.number == number && edit.count == count)
                }
            }
        }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            if (edit != null) isMotionEventSplittingEnabled = false
        }
        root.addView(body, if (landscape) {
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f)
        } else {
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f)
        })

        fun select(next: Int) {
            if (panelView !== root || draft !== edit || next !in 1..count || next == number) return
            if (edit == null) PanelConfig.selectPanel(this, next) else edit.select(next)
            showPanel(keepScroll = false)
        }
        if (edit != null) {
            val header = LinearLayout(this)
            header.addView(control("◀", "上一個面板", number > 1) { select(number - 1) }, dp(48), dp(48))
            val title = "面板 $number / $count"
            val center = control("$title ▼", "$title，管理選單") { dialogs?.manage() }
            header.addView(center, LinearLayout.LayoutParams(0, dp(48), 1f).apply {
                leftMargin = dp(4)
                rightMargin = dp(4)
            })
            header.addView(control("▶", "下一個面板", number < count) { select(number + 1) }, dp(48), dp(48))
            body.addView(header, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)).apply {
                bottomMargin = dp(6)
            })
        }

        val swipeBlockers = mutableListOf<View>()
        val deleteTarget = if (edit != null) deleteBall() else null
        val scroll = createPage(layout, background, swipeBlockers, deleteTarget)
        val area = PanelPager(scroll, swipeBlockers, number, count, preview = { next ->
            val (page, style) = edit?.page(next) ?: PanelConfig.page(this, next)
            createPage(page, style)
        }, select = ::select).apply { setBackgroundColor(background.panelColor) }
        body.addView(area, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        val showDots = edit == null && count > 1
        if (showDots) {
            body.addView(pageDots(number, count, ::select), LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, dp(18)
            ).apply { gravity = Gravity.CENTER_HORIZONTAL })
        }

        val tools = LinearLayout(this).apply {
            orientation = if (landscape) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        }
        fun addTool(button: View) {
            val gap = if (tools.childCount == 0) 0 else dp(4)
            tools.addView(button, if (landscape) {
                LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f).apply { topMargin = gap }
            } else {
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { leftMargin = gap }
            })
        }
        if (edit == null) {
            addTool(control("編輯面板") {
                draft = PanelConfig.beginEdit(this)
                showPanel()
            })
            addTool(control(getString(R.string.settings_panel), action = ::openSettings))
            addTool(control(getString(R.string.close_panel), action = ::stopSelf))
        } else {
            addTool(control("＋", "新增面板") {
                edit.addPanel()
                showPanel(keepScroll = false)
            })
            addTool(control("－", "刪除目前面板", count > 1) { dialogs?.confirmDelete() })
            addTool(control("取消") {
                draft = null
                showPanel(keepScroll = false)
            })
            addTool(control("完成") {
                if (edit.save(this)) {
                    draft = null
                    showPanel()
                } else {
                    Toast.makeText(this, "儲存失敗，已保留編輯內容。", Toast.LENGTH_SHORT).show()
                }
            })
        }
        root.addView(tools, toolPanelParams(showDots))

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
        // 切頁時保留同一個懸浮視窗，避免舊視窗退場時露出底下的 App。
        runCatching {
            val window = panelWindow
            if (window == null) {
                val host = FrameLayout(this).apply { addView(root) }
                windowManager.addView(host, params)
                panelWindow = host
            } else {
                window.removeAllViews()
                window.addView(root)
                if (window.layoutParams.width != params.width || window.layoutParams.height != params.height) {
                    windowManager.updateViewLayout(window, params)
                }
            }
            if (deleteTarget != null) {
                val size = dp(48)
                panelWindow?.addView(deleteTarget, FrameLayout.LayoutParams(size, size).apply {
                    if (landscape) {
                        gravity = Gravity.RIGHT or Gravity.CENTER_VERTICAL
                        rightMargin = root.paddingRight + (tools.layoutParams.width - size) / 2
                    } else {
                        gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                        bottomMargin = root.paddingBottom
                    }
                })
            }
        }
            .onSuccess {
                panelView = root
                panelScroll = scroll
                if (previousScroll > 0) scroll.post { if (panelView === root) scroll.scrollTo(0, previousScroll) }
                if (edit != null) return@onSuccess
                monitor = PanelStateMonitor(this) { id ->
                    mainExecutor.execute { if (panelView === root) refresh(id) }
                }
                runCatching { monitor?.start() }.onFailure {
                    DebugLog.write(this, "monitor start failed: $it")
                    stopMonitor()
                }
            }
            .onFailure {
                DebugLog.write(this, "panel add failed: $it")
                removePanel()
                stopSelf()
            }
    }

    private fun pageDots(number: Int, count: Int, select: (Int) -> Unit): View {
        val dots = LinearLayout(this)
        val shown = minOf(count, 7)
        val first = (number - shown / 2).coerceIn(1, count - shown + 1)
        repeat(shown) { offset ->
            val page = first + offset
            val dot = ImageButton(this).apply {
                background = null
                setPadding(0, 0, 0, 0)
                scaleType = ImageView.ScaleType.CENTER
                setImageDrawable(GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setSize(dp(8), dp(8))
                    setStroke(dp(1).coerceAtLeast(1), Color.WHITE)
                    setColor(if (page == number) Color.WHITE else Color.TRANSPARENT)
                })
                contentDescription = "面板 $page，共 $count 個面板"
                isSelected = page == number
                setOnClickListener { select(page) }
            }
            dots.addView(dot, LinearLayout.LayoutParams(dp(24), LinearLayout.LayoutParams.MATCH_PARENT, 1f))
        }
        return dots
    }

    private fun createPage(
        layout: PanelConfig.Layout,
        style: PanelConfig.Background,
        swipeBlockers: MutableList<View>? = null,
        deleteTarget: View? = null
    ): ScrollView {
        val preview = swipeBlockers == null
        val edit = draft
        val grid = layout.grid
        val buttons = mutableListOf<Triple<View, PanelConfig.Cell, Int>>()
        val workspace = FrameLayout(this).apply {
            setBackgroundResource(style.drawableRes)
            minimumHeight = dp(8) * (grid.rows + 1) + dp(112) * grid.rows
            if (edit != null) {
                // 兩側都可起手捲動，第二指交給原按鈕取消拖曳。
                setPadding(dp(12), 0, dp(12), 0)
                isMotionEventSplittingEnabled = false
            }
        }
        val scroll = object : ScrollView(this@FloatingPanelService) {
            private var metrics: GridMetrics? = null

            // 在子項目第一次量測前就排好格位，預覽及切頁都不必等下一幀。
            override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
                val next = workspace.gridMetrics(grid, MeasureSpec.getSize(widthMeasureSpec),
                    max(workspace.minimumHeight, MeasureSpec.getSize(heightMeasureSpec)))
                if (metrics != next) {
                    metrics = next
                    buttons.forEach { (button, cell, span) ->
                        (button.layoutParams as FrameLayout.LayoutParams).apply {
                            width = next.stepX * span - next.gap
                            height = next.stepY - next.gap
                            leftMargin = next.left + cell.column * next.stepX
                            topMargin = next.gap + cell.row * next.stepY
                        }
                    }
                }
                super.onMeasure(widthMeasureSpec, heightMeasureSpec)
            }
        }.apply {
            isFillViewport = true
            if (preview) {
                isFocusable = false
                descendantFocusability = ViewGroup.FOCUS_BLOCK_DESCENDANTS
            }
            addView(workspace, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT))
        }
        val occupied = mutableSetOf<PanelConfig.Cell>()
        layout.items.forEachIndexed { index, item ->
            val button = createPanelItem(item, preview) ?: return@forEachIndexed
            val cell = layout.cells[index]
            val span = PanelConfig.itemCellCount(item, grid)
            buttons.add(Triple(button, cell, span))
            if (edit != null || span > 1) swipeBlockers?.add(button)
            if (edit != null) {
                repeat(span) { occupied.add(PanelConfig.Cell(cell.column + it, cell.row)) }
                if (deleteTarget != null) makeMovable(workspace, button, index, deleteTarget, edit, grid, span)
            }
        }
        if (edit != null) {
            for (row in 0 until grid.rows) {
                for (column in 0 until grid.columns) {
                    val cell = PanelConfig.Cell(column, row)
                    if (cell in occupied) continue
                    val add = if (preview) control("＋") else {
                        control("＋", "第 ${row + 1} 列第 ${column + 1} 欄新增按鈕") { dialogs?.add(cell) }
                    }
                    buttons.add(Triple(add, cell, 1))
                }
            }
        }
        buttons.forEach { (button) -> workspace.addView(button) }
        return scroll
    }

    private fun openSettings() {
        DebugLog.write(this, "panel open settings")
        startActivity(Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        stopSelf()
    }

    private fun createPanelItem(item: String, preview: Boolean): View? =
        when {
            item.startsWith(PanelConfig.PREFIX_SETTING) -> {
                val id = item.removePrefix(PanelConfig.PREFIX_SETTING)
                if (id == "brightness" || id == "volume") {
                    sliderToolButton(id, preview)
                } else {
                    toolButton(PanelConfig.settingLabel(this, id), preview, id) {
                        when (id) {
                            "mixer", "screen_light", "ringer", "timeout", "battery" -> {
                                PanelTools.open(this, id)
                                stopSelf()
                            }
                            "wifi", "bluetooth", "location", "hotspot", "nfc" ->
                                if (QuickActions.openSystemSetting(this, id)) stopSelf() else actionFailed()
                            else -> {
                                if (!QuickActions.run(this, id)) actionFailed()
                                refresh(id)
                            }
                        }
                    }
                }
            }
            item.startsWith(PanelConfig.PREFIX_APP) -> {
                val packageName = item.removePrefix(PanelConfig.PREFIX_APP)
                toolButton(PanelConfig.appLabel(this, packageName), preview, packageName = packageName) {
                    if (QuickActions.launchApp(this, packageName)) stopSelf() else actionFailed()
                }
            }
            else -> null
        }

    private fun actionFailed() {
        Toast.makeText(this, R.string.action_failed, Toast.LENGTH_SHORT).show()
    }

    private fun View.consumeLongPress() {
        isHapticFeedbackEnabled = false
        setOnLongClickListener { true }
    }

    private fun control(
        label: String,
        description: String = label,
        enabled: Boolean = true,
        action: (() -> Unit)? = null
    ) = Button(this).apply {
        // 讓拖曳中的項目能蓋過空格的新增按鈕。
        stateListAnimator = null
        elevation = 0f
        text = label
        textSize = if (label.length == 1) 22f else 16f
        contentDescription = description
        setTextColor(Color.WHITE)
        background = toolBackground()
        setPadding(dp(2), 0, dp(2), 0)
        isEnabled = enabled
        alpha = if (enabled) 1f else 0.4f
        isClickable = action != null
        isFocusable = action != null
        if (draft == null && action != null) consumeLongPress()
        if (action != null) setOnClickListener {
            if (enabled && isCurrent(it) && cancelDrag == null) action()
        }
    }

    private fun baseToolButton() = object : LinearLayout(this@FloatingPanelService) {
        override fun onInterceptTouchEvent(event: MotionEvent) = draft != null || super.onInterceptTouchEvent(event)
    }.apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        clipChildren = false
        clipToPadding = false
        setPadding(dp(8), dp(6), dp(8), dp(6))
        background = toolBackground()
    }

    private fun toolButton(
        title: String,
        preview: Boolean,
        id: String? = null,
        packageName: String? = null,
        action: () -> Unit
    ): LinearLayout {
        val button = baseToolButton()
        button.contentDescription = title
        if (!preview && draft == null) {
            button.consumeLongPress()
            button.setOnClickListener {
                if (!isCurrent(it)) return@setOnClickListener
                DebugLog.write(this, "button click title=$title")
                action()
            }
        }

        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        button.addView(content, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        val icon = content.addIcon(dp(36), bottomMargin = dp(5))
        val status = content.addStatusText(title, 16f)
        if (id != null) {
            val line = button.addAccentLine()
            bind(id, preview) {
                val value = QuickActions.panelStatus(this, id)
                val showLine = QuickActions.showPanelLine(this, id) || (id == "torch" && value.startsWith("剩 "))
                icon.setImageResource(QuickActions.panelIcon(this, id))
                status.text = when {
                    id == "mixer" && value == "分項音量" -> "分項\n音量"
                    id == "torch" && value == "無法使用" -> "無法\n使用"
                    else -> value
                }
                status.visibility = if (value.isBlank() || (showLine && isLineOnlySwitch(id, value))) View.GONE else View.VISIBLE
                line.visibility = if (showLine) View.VISIBLE else View.GONE
                if (showLine) line.setBackgroundColor(QuickActions.panelColor(this, id))
                button.contentDescription = "$title $value".trim()
            }
        } else if (packageName != null) {
            icon.setImageDrawable(appIcon(packageName) ?: getDrawable(R.drawable.ic_apps))
        }
        return button
    }

    private fun sliderToolButton(id: String, preview: Boolean): LinearLayout {
        val title = PanelConfig.settingLabel(this, id)
        val isVolume = id == "volume"
        val button = baseToolButton().apply { setPadding(dp(14), dp(3), dp(14), dp(3)) }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        button.addView(header, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)))
        val icon = header.addIcon(dp(48), rightMargin = dp(8)).apply { setPadding(dp(5), dp(5), dp(5), dp(5)) }
        val status = header.addStatusText("", 20f, width = 0, weight = 1f)
        val line = if (isVolume) null else button.addAccentLine()
        val slider = SeekBar(this).apply {
            setPadding(0, dp(4), 0, 0)
            progressTintList = ColorStateList.valueOf(0xFFD7F57A.toInt())
            progressBackgroundTintList = ColorStateList.valueOf(0x668EA2AD.toInt())
            thumbTintList = ColorStateList.valueOf(0xFFD7F57A.toInt())
            splitTrack = false
        }
        button.addView(slider, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)))

        var tracking = false
        var pendingBrightness: Int? = null
        fun display(value: Int) {
            slider.progress = value
            val percent = if (isVolume) QuickActions.volumePercent(this, value) else value
            val mode = if (isVolume) "" else if (slider.isEnabled) "手動 " else "自動 "
            status.text = "$mode$percent%"
            slider.contentDescription = "$title ${status.text}"
        }

        bind(id, preview) {
            if (tracking) return@bind
            if (isVolume) {
                icon.setImageResource(R.drawable.ic_volume_control)
                slider.max = QuickActions.volumeMax(this)
                display(QuickActions.volumeIndex(this))
            } else {
                val auto = QuickActions.isAutoBrightness(this)
                slider.isEnabled = !auto
                icon.contentDescription = if (auto) "切換為手動亮度" else "切換為自動亮度"
                icon.setImageResource(QuickActions.panelIcon(this, id))
                line?.setBackgroundColor(QuickActions.panelColor(this, id))
                display(QuickActions.brightnessPercent(this))
            }
        }
        if (draft != null) {
            button.contentDescription = title
            slider.isEnabled = false
            slider.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            icon.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
            return button
        }
        if (preview) return button
        if (!isVolume) {
            icon.setOnClickListener {
                if (tracking || !isCurrent(it)) return@setOnClickListener
                if (!runCatching { QuickActions.toggleAutoBrightness(this) }.getOrDefault(false)) actionFailed()
                refresh(id)
            }
        }

        fun commitBrightness(value: Int) {
            if (!QuickActions.isAutoBrightness(this) &&
                !runCatching { QuickActions.setBrightnessPercent(this, value) }.getOrDefault(false)
            ) actionFailed()
        }

        slider.setOnTouchListener { seek, event ->
            if (!isCurrent(seek)) return@setOnTouchListener true
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    refresh(id)
                    if (!seek.isEnabled) return@setOnTouchListener false
                    seek.parent?.requestDisallowInterceptTouchEvent(true)
                    tracking = true
                    DebugLog.write(this, "slider start title=$title progress=${slider.progress}")
                }
                MotionEvent.ACTION_CANCEL -> {
                    pendingBrightness = null
                    tracking = false
                    refresh(id)
                }
            }
            false
        }
        slider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, value: Int, fromUser: Boolean) {
                if (!fromUser || !isCurrent(seekBar)) return
                val service = this@FloatingPanelService
                if (isVolume) {
                    val actual = runCatching { QuickActions.setVolumeIndex(service, value) }.getOrElse {
                        actionFailed()
                        QuickActions.volumeIndex(service)
                    }
                    display(actual)
                    if (!tracking) refresh(id)
                } else if (tracking) {
                    pendingBrightness = value
                    display(value)
                } else {
                    // 無障礙操作與方向鍵沒有觸控放開事件。
                    commitBrightness(value)
                    refresh(id)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar) = Unit

            override fun onStopTrackingTouch(seekBar: SeekBar) {
                if (!tracking || !isCurrent(seekBar)) return
                pendingBrightness?.let { commitBrightness(it) }
                pendingBrightness = null
                tracking = false
                refresh(id)
                DebugLog.write(this@FloatingPanelService, "slider stop title=$title progress=${seekBar.progress}")
            }
        })
        return button
    }

    private fun LinearLayout.addAccentLine() = View(context).also {
        addView(it, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(5)).apply {
            topMargin = dp(5)
        })
    }

    private fun LinearLayout.addIcon(size: Int, rightMargin: Int = 0, bottomMargin: Int = 0) =
        ImageView(context).also {
            it.alpha = 0.9f
            addView(it, LinearLayout.LayoutParams(size, size).apply {
                this.rightMargin = rightMargin
                this.bottomMargin = bottomMargin
            })
        }

    private fun LinearLayout.addStatusText(
        textValue: String,
        size: Float,
        width: Int = LinearLayout.LayoutParams.MATCH_PARENT,
        weight: Float = 0f
    ) = TextView(context).apply {
        text = textValue
        textSize = size
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        maxLines = 2
    }.also {
        addView(it, LinearLayout.LayoutParams(width, LinearLayout.LayoutParams.WRAP_CONTENT, weight))
    }

    private fun isLineOnlySwitch(id: String, value: String): Boolean = when (id) {
        "torch" -> value == "開" || value == "關"
        "rotation", "sync", "bluetooth", "location", "hotspot", "nfc" -> true
        else -> false
    }

    private fun deleteBall(): ImageView =
        ImageView(this).apply {
            visibility = View.INVISIBLE
            contentDescription = "拖到這裡刪除按鈕"
            setImageResource(android.R.drawable.ic_menu_delete)
            imageTintList = ColorStateList.valueOf(Color.WHITE)
            setPadding(dp(8), dp(8), dp(8), dp(8))
            background = deleteBallBackground()
        }

    private fun appIcon(packageName: String): Drawable? =
        runCatching { packageManager.getApplicationIcon(packageName) }.getOrNull()

    private fun makeMovable(
        workspace: FrameLayout,
        view: View,
        index: Int,
        deleteTarget: View,
        edit: PanelConfig.Draft,
        grid: PanelConfig.Grid,
        span: Int
    ) {
        val slop = ViewConfiguration.get(this).scaledTouchSlop
        val scroll = workspace.parent as ScrollView
        val location = IntArray(2)
        var downRawX = 0f
        var downRawY = 0f
        var anchorX = 0f
        var anchorY = 0f
        var startScrollY = 0
        var rawY = 0f
        var preview: View? = null

        val autoScroll = object : Runnable {
            override fun run() {
                if (preview == null || deleteTarget.isActivated || !isCurrent(view)) return
                scroll.getLocationOnScreen(location)
                val y = rawY - location[1]
                val edge = minOf(dp(48), scroll.height / 3)
                val step = when {
                    y < edge -> -dp(6)
                    y > scroll.height - edge -> dp(6)
                    else -> return
                }
                val before = scroll.scrollY
                scroll.scrollBy(0, step)
                if (scroll.scrollY != before) view.postOnAnimation(this)
            }
        }

        val finishDrag = {
            view.removeCallbacks(autoScroll)
            preview?.let { panelWindow?.removeView(it) }
            preview = null
            view.alpha = 1f
            deleteTarget.visibility = View.INVISIBLE
            deleteTarget.isActivated = false
            scroll.requestDisallowInterceptTouchEvent(false)
            cancelDrag = null
        }

        view.setOnTouchListener { target, event ->
            if (!isCurrent(target) || draft !== edit) return@setOnTouchListener true
            if (event.actionMasked != MotionEvent.ACTION_DOWN && cancelDrag !== finishDrag) return@setOnTouchListener true
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    if (cancelDrag != null) return@setOnTouchListener true
                    scroll.requestDisallowInterceptTouchEvent(true)
                    downRawX = event.rawX
                    downRawY = event.rawY
                    panelWindow?.getLocationOnScreen(location)
                    anchorX = location[0] + event.x
                    anchorY = location[1] + event.y
                    startScrollY = scroll.scrollY
                    cancelDrag = finishDrag
                    true
                }
                MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                    val rawX = event.rawX
                    rawY = event.rawY
                    val dx = rawX - downRawX
                    val dy = rawY - downRawY
                    if (preview == null && event.actionMasked == MotionEvent.ACTION_MOVE &&
                        (abs(dx) > slop || abs(dy) > slop)
                    ) {
                        // 原按鈕留在格內接收觸控，預覽置於面板上方、垃圾桶下方。
                        val ghost = object : View(this@FloatingPanelService) {
                            override fun onDraw(canvas: Canvas) = target.draw(canvas)
                        }
                        ghost.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                        panelWindow?.addView(ghost, 1, FrameLayout.LayoutParams(target.width, target.height, Gravity.TOP or Gravity.LEFT))
                        preview = ghost
                        target.alpha = 0f
                        deleteTarget.visibility = View.VISIBLE
                        target.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                    }
                    preview?.let {
                        it.translationX = rawX - anchorX
                        it.translationY = rawY - anchorY
                        val inside = isOver(deleteTarget, rawX, rawY)
                        if (inside && !deleteTarget.isActivated) target.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                        deleteTarget.isActivated = inside
                        target.removeCallbacks(autoScroll)
                        if (event.actionMasked == MotionEvent.ACTION_MOVE && !inside) target.postOnAnimation(autoScroll)
                    }
                    if (event.actionMasked == MotionEvent.ACTION_MOVE) return@setOnTouchListener true
                    val dragged = preview != null
                    val remove = deleteTarget.isActivated
                    finishDrag()
                    if (!dragged) return@setOnTouchListener true
                    if (remove) {
                        edit.remove(index)
                    } else {
                        val metrics = workspace.gridMetrics(grid)
                        val params = target.layoutParams as FrameLayout.LayoutParams
                        val left = params.leftMargin + dx.toInt()
                        val top = params.topMargin + dy.toInt() + scroll.scrollY - startScrollY
                        val cell = PanelConfig.Cell(
                            ((left - metrics.left + metrics.stepX / 2) / metrics.stepX).coerceIn(0, grid.columns - span),
                            ((top - metrics.gap + metrics.stepY / 2) / metrics.stepY).coerceIn(0, grid.rows - 1)
                        )
                        edit.move(index, cell)
                    }
                    showPanel()
                    true
                }
                MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_POINTER_DOWN -> {
                    finishDrag()
                    true
                }
                else -> false
            }
        }
    }

    private fun isOver(view: View, rawX: Float, rawY: Float): Boolean {
        val location = IntArray(2)
        view.getLocationOnScreen(location)
        val radius = view.width / 2f
        val x = rawX - location[0] - radius
        val y = rawY - location[1] - radius
        return x * x + y * y <= radius * radius
    }

    private fun FrameLayout.gridMetrics(grid: PanelConfig.Grid, width: Int = this.width, height: Int = this.height): GridMetrics {
        val gap = dp(8)
        val available = width - paddingLeft - paddingRight - gap
        val stepX = max(gap + 1, available / grid.columns)
        // FrameLayout 會另加 padding，編輯時只需在格線左側補一半的取整餘數。
        val left = if (paddingLeft > 0) gap + (available - stepX * grid.columns).coerceAtLeast(0) / 2 else gap
        return GridMetrics(gap, left, stepX, max(gap + 1, (height - gap) / grid.rows))
    }

    private fun toolBackground() = GradientDrawable().apply {
        setColor(0xCC111820.toInt())
        setStroke(dp(1), 0x668EA2AD)
    }

    private fun deleteBallBackground() = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_activated), intArrayOf()),
            intArrayOf(0xFFC62828.toInt(), 0xFFFF8200.toInt())
        ))
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun toolPanelParams(showDots: Boolean): LinearLayout.LayoutParams =
        if (isLandscape()) {
            LinearLayout.LayoutParams(dp(96), LinearLayout.LayoutParams.MATCH_PARENT).apply {
                leftMargin = dp(6)
            }
        } else {
            LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(48)).apply {
                topMargin = if (showDots) 0 else dp(8)
            }
        }

    private fun panelWidth(): Int =
        resources.displayMetrics.widthPixels - if (isLandscape()) dp(152) else dp(28)

    private fun panelHeight(): Int =
        resources.displayMetrics.heightPixels - if (isLandscape()) dp(88) else dp(104)

    private fun isLandscape(): Boolean =
        resources.displayMetrics.widthPixels > resources.displayMetrics.heightPixels

    private data class GridMetrics(val gap: Int, val left: Int, val stepX: Int, val stepY: Int)
}
