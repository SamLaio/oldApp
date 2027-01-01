"""執行 python tests/panel_config_test.py，使用本機 JDK、Kotlin 編譯器，無需 Android 或 Gradle。"""

import os
from pathlib import Path
import re
import shutil
import subprocess


root = Path(__file__).resolve().parents[1]
source = (root / "app/src/main/kotlin/tw/idv/samliao/quick/setting/PanelConfig.kt").read_text(encoding="utf-8")
# 只替換 Android 資源及環境，直接執行專案的 PanelConfig。
source = re.sub(r"R\.(string|drawable)\.\w+", "1", source[source.index("object PanelConfig"):])
stubs = r"""
class SharedPreferences {
    val data = mutableMapOf<String, Any>()
    val all: Map<String, *> get() = data.toMap()
    var writes = 0
    var fail = false
    fun edit() = Editor(this)
    class Editor(val prefs: SharedPreferences) {
        private val changes = mutableMapOf<String, Any?>()
        fun putInt(k:String, v:Int) = apply { changes[k] = v }
        fun putString(k:String, v:String) = apply { changes[k] = v }
        fun putBoolean(k:String, v:Boolean) = apply { changes[k] = v }
        fun remove(k:String) = apply { changes[k] = null }
        fun apply() {
            prefs.writes++
            for ((k,v) in changes) if (v == null) prefs.data.remove(k) else prefs.data[k] = v
        }
        fun commit(): Boolean {
            apply()
            if (!prefs.fail) return true
            prefs.fail = false
            return false
        }
    }
}
class Context {
    companion object { const val MODE_PRIVATE = 0 }
    val prefs = SharedPreferences()
    fun getSharedPreferences(name:String, mode:Int) = prefs
    val resources get() = this
    val displayMetrics get() = this
    val density = 1f
    val widthPixels = 1080
    val heightPixels = 1920
    val packageManager get() = this
    fun getApplicationInfo(name:String, flags:Int) = this
    fun loadLabel(manager:Context) = ""
    fun getString(id:Int) = ""
}
"""
checks = r"""
val c = Context()
val prefs = c.prefs
val p = PanelConfig
val first = PanelConfig.Cell(0, 0)
val last = PanelConfig.Cell(2, 3)
fun validate(d: PanelConfig.Draft) {
    val l = d.layout
    val used = mutableSetOf<PanelConfig.Cell>()
    check(l.items == d.entries.filter { it.hiddenCell == null }.map { it.item })
    check(l.items.size == l.cells.size)
    l.cells.forEachIndexed { i, cell ->
        check(cell.row in 0 until l.grid.rows)
        repeat(p.itemCellCount(l.items[i], l.grid)) { x ->
            check(cell.column + x in 0 until l.grid.columns)
            check(used.add(PanelConfig.Cell(cell.column + x, cell.row)))
        }
    }
}

// 舊版像素、重複項目、既有隱藏項、取消零寫入。
prefs.data.putAll(mapOf("items" to "setting:torch\nhidden:2:3:app:demo\nsetting:torch",
    "0:setting:torch_x" to 340, "0:setting:torch_y" to 145, "locked" to true,
    "background" to "carbon_blue", "unrelated" to "keep"))
val before = prefs.all
val original = p.loadLayout(c)
check(original.cells[0] == PanelConfig.Cell(1,1))
check(p.background(c).id == "carbon_blue")
check(p.page(c, 1) == (original to p.background(c)))
val cancel = p.beginEdit(c)
check(cancel.toggleHidden(2) && cancel.toggleHidden(0) && cancel.toggleHidden(2) && cancel.toggleHidden(0))
check(cancel.layout == original)
cancel.move(1, last)
cancel.addPanel()
cancel.setBackground("carbon_violet")
check(cancel.setGrid(p.grids.last()))
cancel.select(1)
cancel.clear()
check(cancel.entries.single().hiddenCell == last)
check(prefs.writes == 0 && prefs.all == before && p.loadLayout(c) == original)

val d = p.beginEdit(c)
d.removePanel()
check(d.count == 1 && d.number == 1)
check(!d.add("app:bad\nsetting:torch", first) && !d.add("app:", first))
check(!d.toggleHidden(-1) && !d.toggleHidden(3))
d.remove(1)
check(d.entries.size == 2 && d.entries[1].hiddenCell == last)
check(d.toggleHidden(1) && d.layout.cells[1] == last)
check(d.toggleHidden(1))
d.addPanel()
check(d.number == 2 && d.count == 2 && d.layout.items.isEmpty())
d.setBackground("carbon_gray")
check(d.add("setting:volume", last))
check(d.toggleHidden(0))
repeat(12) { check(d.add("app:demo", PanelConfig.Cell(it%3, it/3))) }
val full = d.layout
val hidden = d.entries
check(!d.add("setting:mixer", first) && !d.toggleHidden(0))
check(full == d.layout && hidden == d.entries)
repeat(2) { d.remove(0) }
check(!d.toggleHidden(0))
d.remove(0)
check(d.toggleHidden(0) && d.layout.cells.first() == PanelConfig.Cell(0,3))
d.move(1, last)
validate(d)

// 全域格數需先檢查每一面，失敗時連前一面的格位也不變。
check(d.setGrid(p.grids.last()))
check(d.add("setting:brightness", PanelConfig.Cell(1,5)))
val second = d.layout
d.select(1)
d.move(0, PanelConfig.Cell(4,5))
val firstLayout = d.layout
check(!d.setGrid(p.grids.first()) && d.layout == firstLayout && d.grid == p.grids.last())
d.select(2)
check(d.layout == second)
d.remove(d.layout.items.lastIndex)
check(d.setGrid(p.grids.first()))
validate(d)
d.select(1)
check(d.layout.cells.single() == last)
check(d.toggleHidden(1) && d.layout.cells[1] == last)
validate(d)
d.addPanel()
d.setBackground("circles_green")
check(d.add("setting:mixer", last) && d.add("app:demo", first) && d.toggleHidden(1))
val thirdLayout = d.layout
val thirdEntries = d.entries
check(prefs.writes == 0 && d.save(c) && prefs.writes == 1)
check(p.activePanel(c) == 3 && p.panelCount(c) == 3 && p.loadLayout(c) == thirdLayout)
check("items" !in prefs.data && "locked" !in prefs.data && prefs.data["unrelated"] == "keep")

// 預覽相鄰頁不切換面板，未儲存的背景與格位只出現在草稿。
val stale = p.beginEdit(c)
val persisted = prefs.all
stale.setBackground("carbon_violet")
stale.move(0, first)
stale.select(2)
val current = stale.layout to stale.background
check(p.page(c, 2) == current && stale.page(2) == current)
val (preview, background) = stale.page(3)
check(preview.cells.single() == first && background.id == "carbon_violet")
check(stale.number == 2 && (stale.layout to stale.background) == current)
check(p.page(c, 3) == (thirdLayout to p.background(c)) && p.background(c).id == "circles_green")
check(p.activePanel(c) == 3 && prefs.writes == 1 && prefs.all == persisted)

// 一般切換、過期草稿、刪除中間面重編號、寫入失敗復原。
p.selectPanel(c, 2)
check(p.activePanel(c) == 2 && !stale.save(c))
val edit = p.beginEdit(c)
edit.removePanel()
check(edit.count == 2 && edit.number == 2 && edit.entries == thirdEntries)
val saved = prefs.all
prefs.fail = true
check(!edit.save(c) && prefs.all == saved && edit.layout == thirdLayout)
check(edit.save(c))
check(prefs.data.keys.none { it.startsWith("panel_3_") || it.startsWith("panel_2_1:") })
val restored = p.beginEdit(c)
check(restored.number == 2 && restored.count == 2 && restored.background.id == "circles_green")
check(restored.layout == thirdLayout && restored.entries == thirdEntries)
restored.removePanel()
check(restored.number == 1 && restored.background.id == "carbon_blue")

// 兩個同名按鈕之間有隱藏項，依可見索引移除時只影響指定面板與格位。
val buttons = Context()
val seed = p.beginEdit(buttons)
val middle = PanelConfig.Cell(1, 1)
check(seed.add("setting:torch", first))
check(seed.add("app:demo", middle) && seed.toggleHidden(1))
check(seed.add("setting:torch", last))
seed.addPanel()
check(seed.add("setting:torch", last) && seed.save(buttons))
val otherPage = seed.page(2)
val unchanged = buttons.prefs.all
val discard = p.beginEdit(buttons)
discard.select(1)
discard.remove(0)
check(discard.layout.cells == listOf(last) && discard.page(2) == otherPage)
check(buttons.prefs.writes == 1 && buttons.prefs.all == unchanged)

val removal = p.beginEdit(buttons)
check(removal.number == 2 && removal.page(1) == seed.page(1))
removal.select(1)
removal.remove(1)
check(removal.save(buttons) && buttons.prefs.writes == 2)
val reopened = p.beginEdit(buttons)
check(reopened.number == 1 && reopened.count == 2 && reopened.page(2) == otherPage)
check(reopened.layout.items == listOf("setting:torch") && reopened.layout.cells == listOf(first))
check(reopened.entries == listOf(PanelConfig.Entry("setting:torch"), PanelConfig.Entry("app:demo", middle)))
check(reopened.toggleHidden(1) && reopened.layout.cells == listOf(first, middle))

// 超量舊資料可讀、可減量，不可再加入。
val legacy = Context()
legacy.prefs.data["panel_count"] = 1
legacy.prefs.data["panel_1_items"] = List(13) { "setting:torch" }.joinToString("\n")
val overflow = p.beginEdit(legacy)
check(overflow.layout.grid.rows == 5 && !overflow.add("app:demo", first))
overflow.remove(0)
check(overflow.layout.grid.rows == 4)
validate(overflow)
println("PanelConfig OK")
"""

kotlin = Path(shutil.which("kotlinc")).resolve().parents[1]
java = str(Path(os.environ["JAVA_HOME"]) / "bin/java") if "JAVA_HOME" in os.environ else "java"
subprocess.run([java, "-Dfile.encoding=UTF-8", "-cp", str(kotlin / "lib/*"),
                "org.jetbrains.kotlin.cli.jvm.K2JVMCompiler", "-kotlin-home", str(kotlin),
                "-expression", stubs + source + "\n" + checks], check=True)
