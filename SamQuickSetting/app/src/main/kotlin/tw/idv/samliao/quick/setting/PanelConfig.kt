package tw.idv.samliao.quick.setting

import android.content.Context
import android.content.SharedPreferences

object PanelConfig {
    const val PREFIX_SETTING = "setting:"
    const val PREFIX_APP = "app:"
    private const val PREFS = "panel_config"
    private const val KEY_ACTIVE_PANEL = "active_panel"
    private const val KEY_PANEL_COUNT = "panel_count"
    private const val KEY_ITEMS = "items"
    private const val KEY_BACKGROUND = "background"
    private const val KEY_GRID = "grid"
    private const val KEY_LOCKED = "locked"
    private const val KEY_X = "_x"
    private const val KEY_Y = "_y"
    private const val KEY_COLUMN = "_column"
    private const val KEY_ROW = "_row"

    val systemSettings = listOf(
        Setting("brightness", R.string.action_brightness),
        Setting("volume", R.string.action_volume),
        Setting("ringer", R.string.action_ringer),
        Setting("timeout", R.string.action_timeout),
        Setting("rotation", R.string.action_rotation),
        Setting("sync", R.string.action_sync),
        Setting("wifi", R.string.open_wifi_settings),
        Setting("bluetooth", R.string.open_bluetooth_settings),
        Setting("location", R.string.open_location_settings),
        Setting("hotspot", R.string.open_hotspot_settings),
        Setting("nfc", R.string.open_nfc_settings)
    )

    val indicators = listOf(
        Setting("storage", R.string.action_storage),
        Setting("battery", R.string.action_battery)
    )

    val tools = listOf(
        Setting("torch", R.string.action_torch)
    )

    val settings = systemSettings + indicators + tools

    val backgrounds = listOf(
        Background("carbon_black", R.string.background_carbon_black, 0xFF263238.toInt(), R.drawable.bg_quick_carbon_black),
        Background("carbon_gray", R.string.background_carbon_gray, 0xFF37474F.toInt(), R.drawable.bg_quick_carbon_gray),
        Background("carbon_blue", R.string.background_carbon_blue, 0xFF006064.toInt(), R.drawable.bg_quick_carbon_blue),
        Background("carbon_violet", R.string.background_carbon_violet, 0xFF4527A0.toInt(), R.drawable.bg_quick_carbon_violet),
        Background("circles_blue", R.string.background_circles_blue, 0xFF006064.toInt(), R.drawable.bg_quick_circles_blue),
        Background("circles_green", R.string.background_circles_green, 0xFF1B5E20.toInt(), R.drawable.bg_quick_circles_green)
    )

    val grids = listOf(
        Grid("3x4", R.string.grid_3x4, 3, 4),
        Grid("4x5", R.string.grid_4x5, 4, 5),
        Grid("5x6", R.string.grid_5x6, 5, 6)
    )

    fun activePanel(context: Context): Int {
        val prefs = prefs(context)
        return prefs.getInt(KEY_ACTIVE_PANEL, 1).coerceIn(1, panelCount(context))
    }

    fun panelCount(context: Context): Int {
        val prefs = prefs(context)
        return prefs.getInt(KEY_PANEL_COUNT, 1).coerceAtLeast(1)
    }

    fun items(context: Context): List<String> {
        val prefs = prefs(context)
        return prefs.getString(panelKey(activePanel(context), KEY_ITEMS), "")
            .orEmpty()
            .split("\n")
            .filter { it.startsWith(PREFIX_SETTING) || it.startsWith(PREFIX_APP) }
    }

    fun addSetting(context: Context, id: String) = append(context, "$PREFIX_SETTING$id")

    fun addApp(context: Context, packageName: String) = append(context, "$PREFIX_APP$packageName")

    fun canAddSetting(context: Context, id: String): Boolean {
        val grid = grid(context)
        return usedCellCount(context, grid) + itemCellCount("$PREFIX_SETTING$id", grid) <= capacity(grid)
    }

    fun canAddApp(context: Context): Boolean {
        val grid = grid(context)
        return usedCellCount(context, grid) + 1 <= capacity(grid)
    }

    fun canUseGrid(context: Context, grid: Grid): Boolean = usedCellCount(context, grid) <= capacity(grid)

    fun clear(context: Context) {
        val panel = activePanel(context)
        val editor = prefs(context).edit()
        items(context).forEachIndexed { index, item -> editor.removePosition(panel, index, item) }
        editor.remove(panelKey(panel, KEY_ITEMS)).apply()
    }

    fun removeAt(context: Context, layout: Layout, index: Int) {
        if (items(context) != layout.items) return
        val panel = activePanel(context)
        val editor = prefs(context).edit()
        val remaining = layout.items.toMutableList().apply { removeAt(index) }
        for (i in index..layout.items.lastIndex) editor.removePosition(panel, i, layout.items[i])
        for (i in index..remaining.lastIndex) editor.putCell(panel, i, remaining[i], layout.cells[i + 1])
        editor.putString(panelKey(panel, KEY_ITEMS), remaining.joinToString("\n")).apply()
    }

    fun background(context: Context): Background {
        val prefs = prefs(context)
        val id = prefs.getString(panelKey(activePanel(context), KEY_BACKGROUND), backgrounds.first().id)
        return backgrounds.firstOrNull { it.id == id } ?: backgrounds.first()
    }

    fun setBackground(context: Context, id: String) {
        prefs(context)
            .edit()
            .putString(panelKey(activePanel(context), KEY_BACKGROUND), id)
            .apply()
    }

    fun grid(context: Context): Grid {
        val id = prefs(context)
            .getString(KEY_GRID, grids.first().id)
        return grids.firstOrNull { it.id == id } ?: grids.first()
    }

    fun setGrid(context: Context, id: String) {
        if (id == grid(context).id) return
        // 舊像素座標必須先用原格數解讀。
        loadLayout(context)
        prefs(context).edit().putString(KEY_GRID, id).apply()
    }

    fun isLocked(context: Context): Boolean =
        prefs(context)
            .getBoolean(KEY_LOCKED, false)

    fun setLocked(context: Context, locked: Boolean) {
        prefs(context)
            .edit()
            .putBoolean(KEY_LOCKED, locked)
            .apply()
    }

    fun loadLayout(context: Context): Layout {
        val items = items(context)
        val grid = grid(context)
        val panel = activePanel(context)
        val prefs = prefs(context)
        var migrated = false
        val saved = items.mapIndexed { index, item ->
            val key = panelKey(panel, "$index:$item")
            when {
                prefs.contains(key + KEY_COLUMN) && prefs.contains(key + KEY_ROW) ->
                    Cell(prefs.getInt(key + KEY_COLUMN, 0), prefs.getInt(key + KEY_ROW, 0))
                prefs.contains(key + KEY_X) && prefs.contains(key + KEY_Y) -> {
                    migrated = true
                    legacyCell(context, grid, prefs.getInt(key + KEY_X, 0), prefs.getInt(key + KEY_Y, 0))
                }
                else -> null
            }
        }
        // 若舊清單超過容量，保留所有項目並讓多出的列可捲動。
        val used = items.sumOf { itemCellCount(it, grid) }
        val rows = maxOf(grid.rows, (used + grid.columns - 1) / grid.columns)
        val layout = arrange(items, grid.copy(rows = rows), saved)
        if (migrated || layout.cells != saved) saveCells(context, layout)
        return layout
    }

    private fun legacyCell(context: Context, grid: Grid, x: Int, y: Int): Cell {
        val display = context.resources.displayMetrics
        fun dp(value: Int) = (value * display.density).toInt()
        // 保留舊版直向的逐次取整與列高上限，即使第一次開啟是在橫向。
        val width = minOf(display.widthPixels, display.heightPixels) - dp(28) - dp(16)
        val height = maxOf(display.widthPixels, display.heightPixels) - dp(104) - dp(72)
        val gap = dp(8)
        val stepX = ((width - gap * (grid.columns + 1)) / grid.columns).coerceAtLeast(1) + gap
        val stepY = ((height - gap * (grid.rows + 1)) / grid.rows).coerceIn(dp(96), dp(132)) + gap
        return Cell((x - gap + stepX / 2) / stepX, (y - gap + stepY / 2) / stepY)
    }

    fun move(context: Context, layout: Layout, index: Int, target: Cell): Layout {
        if (layout.cells[index] == target || items(context) != layout.items) return layout
        val requested = layout.cells.toMutableList().apply { this[index] = target }
        return arrange(layout.items, layout.grid, requested, index).also { saveCells(context, it) }
    }

    private fun arrange(items: List<String>, grid: Grid, saved: List<Cell?>, moving: Int? = null): Layout {
        val spans = items.map { itemCellCount(it, grid) }
        val order = items.indices.sortedByDescending { spans[it] }
        val placed = mutableMapOf<Int, Cell>()
        fun fits(index: Int, cell: Cell) = placed.none { (other, origin) ->
            origin.row == cell.row && (spans[index] > 1 || spans[other] > 1 || origin.column == cell.column)
        }
        fun preferred(index: Int): Cell {
            val column = saved[index]?.column ?: (index % grid.columns)
            val row = saved[index]?.row ?: (index / grid.columns)
            return Cell(column.coerceIn(0, grid.columns - spans[index]), row.coerceIn(0, grid.rows - 1))
        }

        // 先保留拖曳目標與其餘未衝突的原位，再由原格向右、向下循環找空位。
        if (moving != null) placed[moving] = preferred(moving)
        for (index in order) {
            if (index == moving || saved[index] == null) continue
            val cell = preferred(index)
            if (cell == saved[index] && fits(index, cell)) placed[index] = cell
        }
        for (index in order) {
            if (index in placed) continue
            val start = preferred(index)
            val columns = grid.columns - spans[index] + 1
            val count = columns * grid.rows
            val candidates = (0 until count).map { offset ->
                val slot = (start.row * columns + start.column + offset) % count
                Cell(slot % columns, slot / columns)
            }
            val free = candidates.firstOrNull { fits(index, it) }
            if (free != null) {
                placed[index] = free
            } else {
                // 空格分散在不同列時，讓出一整列給滑桿，稍後再放回該列的小按鈕。
                val origin = candidates.first { cell ->
                    placed.none { (other, origin) -> origin.row == cell.row && (other == moving || spans[other] > 1) }
                }
                placed.entries.removeAll { it.value.row == origin.row }
                placed[index] = origin
            }
        }
        return Layout(grid, items, items.indices.map { placed.getValue(it) })
    }

    private fun saveCells(context: Context, layout: Layout) {
        val panel = activePanel(context)
        val editor = prefs(context).edit()
        layout.items.forEachIndexed { index, item -> editor.putCell(panel, index, item, layout.cells[index]) }
        editor.apply()
    }

    private fun SharedPreferences.Editor.putCell(panel: Int, index: Int, item: String, cell: Cell) {
        val key = panelKey(panel, "$index:$item")
        putInt(key + KEY_COLUMN, cell.column)
        putInt(key + KEY_ROW, cell.row)
    }

    private fun SharedPreferences.Editor.removePosition(panel: Int, index: Int, item: String) {
        val key = panelKey(panel, "$index:$item")
        remove(key + KEY_COLUMN).remove(key + KEY_ROW).remove(key + KEY_X).remove(key + KEY_Y)
    }

    fun settingLabel(context: Context, id: String): String =
        settings.firstOrNull { it.id == id }?.let { context.getString(it.labelRes) } ?: id

    fun appLabel(context: Context, packageName: String): String =
        runCatching {
            val info = context.packageManager.getApplicationInfo(packageName, 0)
            info.loadLabel(context.packageManager).toString()
        }.getOrElse { packageName }

    private fun append(context: Context, item: String) {
        val panel = activePanel(context)
        val items = items(context)
        val editor = prefs(context).edit()
        editor.removePosition(panel, items.size, item)
        editor.putString(panelKey(panel, KEY_ITEMS), (items + item).joinToString("\n")).apply()
    }

    data class Setting(val id: String, val labelRes: Int)

    data class Background(
        val id: String,
        val labelRes: Int,
        val panelColor: Int,
        val drawableRes: Int
    )

    data class Grid(val id: String, val labelRes: Int, val columns: Int, val rows: Int)

    data class Cell(val column: Int, val row: Int)

    data class Layout(val grid: Grid, val items: List<String>, val cells: List<Cell>)

    private fun prefs(context: Context): SharedPreferences {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        migrateToPanels(prefs)
        return prefs
    }

    private fun migrateToPanels(prefs: SharedPreferences) {
        if (prefs.contains(KEY_PANEL_COUNT)) return

        val editor = prefs.edit()
            .putInt(KEY_PANEL_COUNT, 1)
            .putInt(KEY_ACTIVE_PANEL, 1)

        prefs.getString(KEY_ITEMS, null)?.let {
            editor.putString(panelKey(1, KEY_ITEMS), it)
            editor.remove(KEY_ITEMS)
        }
        prefs.getString(KEY_BACKGROUND, null)?.let {
            editor.putString(panelKey(1, KEY_BACKGROUND), it)
            editor.remove(KEY_BACKGROUND)
        }

        prefs.all.forEach { (key, value) ->
            if ((key.endsWith(KEY_X) || key.endsWith(KEY_Y)) && value is Int) {
                editor.putInt(panelKey(1, key), value)
                editor.remove(key)
            }
        }
        editor.apply()
    }

    private fun panelKey(panel: Int, key: String): String = "panel_${panel}_$key"

    private fun capacity(grid: Grid): Int = grid.columns * grid.rows

    private fun usedCellCount(context: Context, grid: Grid): Int =
        items(context).sumOf { itemCellCount(it, grid) }

    fun itemCellCount(item: String, grid: Grid): Int {
        val id = item.removePrefix(PREFIX_SETTING)
        return if (item.startsWith(PREFIX_SETTING) && (id == "brightness" || id == "volume")) {
            grid.columns
        } else {
            1
        }
    }
}
