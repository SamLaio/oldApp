package tw.idv.samliao.quick.setting

import android.content.Context
import android.content.SharedPreferences

object PanelConfig {
    const val PREFIX_SETTING = "setting:"
    const val PREFIX_APP = "app:"
    private const val PREFIX_HIDDEN = "hidden:"
    private const val PREFS = "panel_config"
    private const val KEY_ACTIVE_PANEL = "active_panel"
    private const val KEY_PANEL_COUNT = "panel_count"
    private const val KEY_ITEMS = "items"
    private const val KEY_BACKGROUND = "background"
    private const val KEY_GRID = "grid"
    private const val KEY_X = "_x"
    private const val KEY_Y = "_y"
    private const val KEY_COLUMN = "_column"
    private const val KEY_ROW = "_row"

    val systemSettings = listOf(
        Setting("brightness", R.string.action_brightness),
        Setting("volume", R.string.action_volume),
        Setting("mixer", R.string.action_mixer),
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
        Setting("torch", R.string.action_torch),
        Setting("screen_light", R.string.action_screen_light)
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

    data class Entry(val item: String, val hiddenCell: Cell? = null)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun Map<String, *>.countPanels() = ((this[KEY_PANEL_COUNT] as? Int) ?: 1).coerceAtLeast(1)
    private fun Map<String, *>.active() = ((this[KEY_ACTIVE_PANEL] as? Int) ?: 1).coerceIn(1, countPanels())
    private fun Map<String, *>.grid() = grids.firstOrNull { it.id == this[KEY_GRID] } ?: grids.first()

    fun activePanel(context: Context): Int = prefs(context).all.active()
    fun panelCount(context: Context): Int = prefs(context).all.countPanels()

    fun selectPanel(context: Context, number: Int) {
        if (number in 1..panelCount(context)) prefs(context).edit().putInt(KEY_ACTIVE_PANEL, number).apply()
    }

    // 讀取舊版單面板時只轉換記憶體中的資料，完成編輯才寫回。
    private fun Map<String, *>.prefix(number: Int) =
        if (number == 1 && KEY_PANEL_COUNT !in this && (KEY_ITEMS in this || KEY_BACKGROUND in this)) ""
        else "panel_${number}_"

    private fun Map<String, *>.entriesFor(number: Int): List<Entry> =
        (this[prefix(number) + KEY_ITEMS] as? String).orEmpty().lineSequence().mapNotNull { line ->
            if (!line.startsWith(PREFIX_HIDDEN)) return@mapNotNull Entry(line)
            val parts = line.split(':', limit = 4)
            if (parts.size != 4) return@mapNotNull null
            val column = parts[1].toIntOrNull() ?: return@mapNotNull null
            val row = parts[2].toIntOrNull() ?: return@mapNotNull null
            Entry(parts[3], Cell(column, row))
        }.filter { it.item.startsWith(PREFIX_SETTING) || it.item.startsWith(PREFIX_APP) }.toList()

    private fun List<Entry>.visibleItems() = mapNotNull { if (it.hiddenCell == null) it.item else null }

    private fun Map<String, *>.backgroundFor(number: Int): Background {
        val id = this[prefix(number) + KEY_BACKGROUND]
        return backgrounds.firstOrNull { it.id == id } ?: backgrounds.first()
    }

    fun items(context: Context): List<String> = prefs(context).all.run { entriesFor(active()).visibleItems() }
    fun background(context: Context): Background = prefs(context).all.run { backgroundFor(active()) }
    fun loadLayout(context: Context): Layout = prefs(context).all.run { readPanel(context, active()).layout }

    fun page(context: Context, number: Int): Pair<Layout, Background> = prefs(context).all.run {
        require(number in 1..countPanels())
        readPanel(context, number).let { it.layout to it.background }
    }

    private class Panel(var entries: List<Entry>, var background: Background, var layout: Layout)

    private fun Map<String, *>.readPanel(context: Context, number: Int): Panel {
        val prefix = prefix(number)
        val grid = grid()
        val entries = entriesFor(number)
        val items = entries.visibleItems()
        val saved = items.mapIndexed { index, item ->
            val key = "$prefix$index:$item"
            val column = this[key + KEY_COLUMN] as? Int
            val row = this[key + KEY_ROW] as? Int
            val x = this[key + KEY_X] as? Int
            val y = this[key + KEY_Y] as? Int
            when {
                column != null && row != null -> Cell(column, row)
                x != null && y != null -> legacyCell(context, grid, x, y)
                else -> null
            }
        }
        return Panel(entries, backgroundFor(number), arrange(items, grid, saved))
    }

    fun beginEdit(context: Context): Draft = Draft(context)

    class Draft internal constructor(context: Context) {
        private var original = prefs(context).snapshot()
        private val panels = MutableList(original.countPanels()) { original.readPanel(context, it + 1) }
        private var selected = original.active() - 1
        private var selectedGrid = original.grid()
        private val current get() = panels[selected]

        val number: Int get() = selected + 1
        val count: Int get() = panels.size
        val grid: Grid get() = selectedGrid
        val layout: Layout get() = current.layout
        val background: Background get() = current.background
        val entries: List<Entry> get() = current.entries

        fun page(number: Int): Pair<Layout, Background> {
            require(number in 1..count)
            return panels[number - 1].let { it.layout to it.background }
        }

        fun select(number: Int) {
            if (number in 1..count) selected = number - 1
        }

        fun addPanel() {
            panels.add(Panel(emptyList(), backgrounds.first(), Layout(grid, emptyList(), emptyList())))
            selected = panels.lastIndex
        }

        fun removePanel() {
            if (count == 1) return
            panels.removeAt(selected)
            selected = minOf(selected, panels.lastIndex)
        }

        fun setBackground(id: String) {
            current.background = backgrounds.firstOrNull { it.id == id } ?: return
        }

        fun setGrid(grid: Grid): Boolean {
            if (grid !in grids || panels.any { !it.layout.items.fit(grid) }) return false
            for (panel in panels) {
                panel.layout = arrange(panel.layout.items, grid, panel.layout.cells)
            }
            selectedGrid = grid
            return true
        }

        fun move(index: Int, target: Cell) {
            if (index !in layout.items.indices || layout.cells[index] == target) return
            val cells = layout.cells.toMutableList().apply { this[index] = target }
            current.layout = arrange(layout.items, grid, cells, index)
        }

        fun remove(index: Int) {
            if (index !in layout.items.indices) return
            val entryIndex = entries.indices.filter { entries[it].hiddenCell == null }[index]
            val updated = entries.toMutableList().apply { removeAt(entryIndex) }
            replace(updated, layout.cells.toMutableList().apply { removeAt(index) })
        }

        fun clear() {
            replace(entries.filter { it.hiddenCell != null }, emptyList())
        }

        fun add(item: String, cell: Cell): Boolean {
            if (cell.column !in 0 until grid.columns || cell.row !in 0 until grid.rows) return false
            if ('\n' in item || '\r' in item || item.substringAfter(':').isBlank()) return false
            if (!item.startsWith(PREFIX_SETTING) && !item.startsWith(PREFIX_APP)) return false
            return replace(entries + Entry(item), layout.cells + cell, layout.items.size)
        }

        fun toggleHidden(entryIndex: Int): Boolean {
            val entry = entries.getOrNull(entryIndex) ?: return false
            val index = entries.take(entryIndex).count { it.hiddenCell == null }
            val updated = entries.toMutableList()
            val cells = layout.cells.toMutableList()
            val cell = entry.hiddenCell
            return if (cell == null) {
                updated[entryIndex] = Entry(entry.item, cells.removeAt(index))
                replace(updated, cells)
            } else {
                updated[entryIndex] = Entry(entry.item)
                cells.add(index, cell)
                replace(updated, cells, index)
            }
        }

        // 新增或還原要先確認容量。舊版已超量的面板仍可隱藏、移除或移動項目。
        private fun replace(updated: List<Entry>, cells: List<Cell>, inserting: Int? = null): Boolean {
            val items = updated.visibleItems()
            if (inserting != null && !items.fit(grid)) return false
            current.layout = arrange(items, grid, cells, inserting)
            current.entries = updated
            return true
        }

        fun save(context: Context): Boolean {
            val prefs = prefs(context)
            if (prefs.snapshot() != original) return false
            val next = mutableMapOf<String, Any>(
                KEY_PANEL_COUNT to count, KEY_ACTIVE_PANEL to number, KEY_GRID to grid.id
            )
            panels.forEachIndexed { index, panel ->
                val prefix = "panel_${index + 1}_"
                next[prefix + KEY_BACKGROUND] = panel.background.id
                next[prefix + KEY_ITEMS] = panel.entries.joinToString("\n") { (item, cell) ->
                    if (cell == null) item else "$PREFIX_HIDDEN${cell.column}:${cell.row}:$item"
                }
                panel.layout.items.forEachIndexed { i, item ->
                    val key = "$prefix$i:$item"
                    val cell = panel.layout.cells[i]
                    next[key + KEY_COLUMN] = cell.column
                    next[key + KEY_ROW] = cell.row
                }
            }
            if (!prefs.write(original, next)) {
                // commit 失敗時 Android 仍可能已更換記憶體中的值。
                if (prefs.snapshot() == next) prefs.write(next, original)
                return false
            }
            original = next
            return true
        }
    }

    // 僅重排面板所屬的鍵，保留同檔其他設定。
    private val panelData = Regex("""(?:panel_[0-9]+_)?(?:items|background|[0-9]+:(?:setting|app):.+_(?:column|row|x|y))""")

    private fun SharedPreferences.snapshot() = all.filterKeys {
        it == KEY_PANEL_COUNT || it == KEY_ACTIVE_PANEL || it == KEY_GRID || it == "locked" || panelData.matches(it)
    }

    private fun SharedPreferences.write(old: Map<String, *>, values: Map<String, *>): Boolean {
        val editor = edit()
        for (key in old.keys - values.keys) editor.remove(key)
        for ((key, value) in values) {
            when (value) {
                is String -> editor.putString(key, value)
                is Int -> editor.putInt(key, value)
                is Boolean -> editor.putBoolean(key, value)
                else -> return false
            }
        }
        return editor.commit()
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

    private fun List<String>.fit(grid: Grid) =
        sumOf { itemCellCount(it, grid) } <= grid.columns * grid.rows

    private fun arrange(items: List<String>, base: Grid, saved: List<Cell?>, moving: Int? = null): Layout {
        // 舊版超量清單以額外的可捲動列顯示，避免截斷。
        val used = items.sumOf { itemCellCount(it, base) }
        val rows = maxOf(base.rows, (used + base.columns - 1) / base.columns)
        val grid = base.copy(rows = rows)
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

    fun settingLabel(context: Context, id: String): String =
        settings.firstOrNull { it.id == id }?.let { context.getString(it.labelRes) } ?: id

    fun appLabel(context: Context, packageName: String): String =
        runCatching {
            val info = context.packageManager.getApplicationInfo(packageName, 0)
            info.loadLabel(context.packageManager).toString()
        }.getOrElse { packageName }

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

    fun itemCellCount(item: String, grid: Grid): Int {
        val id = item.removePrefix(PREFIX_SETTING)
        return if (item.startsWith(PREFIX_SETTING) && (id == "brightness" || id == "volume")) {
            grid.columns
        } else {
            1
        }
    }
}
