package tw.idv.samliao.quick.setting

import android.app.AlertDialog
import android.content.Context
import android.content.DialogInterface
import android.content.Intent
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.TextView
import android.widget.Toast

class PanelEditDialogs(
    private val context: Context,
    private val draft: PanelConfig.Draft,
    private val changed: () -> Unit
) {
    private var dialog: AlertDialog? = null

    fun dismiss() {
        val current = dialog ?: return
        dialog = null
        runCatching { current.dismiss() }
            .onFailure { DebugLog.write(context, "edit dialog dismiss failed: $it") }
    }

    private fun notice(message: String) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()

    private fun builder(title: String) =
        AlertDialog.Builder(context, android.R.style.Theme_Material_Light_Dialog_Alert)
            .setTitle(title)
            .setNegativeButton(R.string.cancel, null)

    private fun show(builder: AlertDialog.Builder) {
        dismiss()
        if (!QuickActions.canDrawOverlays(context)) return notice("請先允許顯示在其他應用程式上層。")
        runCatching {
            val next = builder.create()
            checkNotNull(next.window).setType(WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY)
            next.setOnDismissListener { if (dialog === it) dialog = null }
            dialog = next
            next.show()
        }.onFailure {
            dismiss()
            notice(context.getString(R.string.action_failed))
        }
    }

    private fun pick(action: (Int) -> Unit): DialogInterface.OnClickListener {
        val number = draft.number
        val count = draft.count
        val entries = draft.entries.toList()
        return DialogInterface.OnClickListener { source, index ->
            if (source !== dialog) return@OnClickListener
            dismiss()
            if (number != draft.number || count != draft.count || entries != draft.entries) {
                notice(context.getString(R.string.panel_changed))
            } else action(index)
        }
    }

    private fun menu(title: String, labels: List<String>, select: (Int) -> Unit) {
        show(builder(title).setItems(labels.toTypedArray(), pick(select)))
    }

    fun add(cell: PanelConfig.Cell) {
        val labels = listOf(
            R.string.group_system_settings, R.string.group_indicators, R.string.action_app, R.string.group_tools
        ).map { context.getString(it) }
        menu("新增按鈕", labels) { index ->
            val settings = when (index) {
                0 -> PanelConfig.systemSettings
                1 -> PanelConfig.indicators
                2 -> return@menu applications(cell)
                else -> PanelConfig.tools
            }
            menu(labels[index], settings.map { context.getString(it.labelRes) }) { choice ->
                insert(PanelConfig.PREFIX_SETTING + settings[choice].id, cell)
            }
        }
    }

    private fun insert(item: String, cell: PanelConfig.Cell) {
        if (draft.add(item, cell)) changed() else notice(context.getString(R.string.panel_no_space))
    }

    private fun applications(cell: PanelConfig.Cell) {
        val pm = context.packageManager
        val apps = runCatching {
            pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
                .distinctBy { it.activityInfo.packageName }
                .map { it.loadLabel(pm).toString() to it.activityInfo.packageName }
                .sortedBy { it.first }
        }.getOrElse { return notice(context.getString(R.string.action_failed)) }
        if (apps.isEmpty()) return notice("找不到可加入的應用程式。")
        val builder = builder(context.getString(R.string.action_app))
        val density = context.resources.displayMetrics.density
        val size = (32 * density).toInt()
        val labels = apps.map { it.first }
        val adapter = object : ArrayAdapter<String>(builder.context, android.R.layout.simple_list_item_1, labels) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val row = super.getView(position, convertView, parent) as TextView
                val icon = runCatching { pm.getApplicationIcon(apps[position].second) }
                    .getOrElse { pm.defaultActivityIcon }
                icon.setBounds(0, 0, size, size)
                row.compoundDrawablePadding = (12 * density).toInt()
                row.setCompoundDrawablesRelative(icon, null, null, null)
                return row
            }
        }
        show(builder.setAdapter(adapter, pick { index ->
            val packageName = apps[index].second
            if (runCatching { pm.getLaunchIntentForPackage(packageName) }.getOrNull() == null) {
                notice("此應用程式已無法開啟。")
            } else insert(PanelConfig.PREFIX_APP + packageName, cell)
        }))
    }

    fun manage() {
        val options = listOf(
            "隱藏／還原項目",
            context.getString(R.string.clear_panel),
            context.getString(R.string.choose_background),
            "設定格數（所有面板共用）"
        )
        menu("管理面板 ${draft.number}", options) { index ->
            when (index) {
                0 -> visibility()
                1 -> confirmClear()
                2 -> background()
                3 -> grid()
            }
        }
    }

    private fun visibility() {
        val entries = draft.entries
        if (entries.isEmpty()) return notice(context.getString(R.string.panel_empty))
        val labels = entries.mapIndexed { index, (item, hiddenCell) ->
            val name = when {
                item.startsWith(PanelConfig.PREFIX_SETTING) ->
                    PanelConfig.settingLabel(context, item.removePrefix(PanelConfig.PREFIX_SETTING))
                item.startsWith(PanelConfig.PREFIX_APP) ->
                    PanelConfig.appLabel(context, item.removePrefix(PanelConfig.PREFIX_APP))
                else -> item
            }
            val action = if (hiddenCell == null) R.string.hide_item else R.string.restore_item
            context.getString(action, index + 1, name)
        }
        menu(context.getString(R.string.panel_items_title), labels) { index ->
            if (draft.toggleHidden(index)) changed() else notice(context.getString(R.string.restore_no_space))
        }
    }

    private fun confirmClear() {
        if (draft.entries.none { it.hiddenCell == null }) return notice("目前沒有顯示中的項目。")
        show(builder("清空面板 ${draft.number}？")
            .setMessage(R.string.clear_panel_message)
            .setPositiveButton("清空", pick {
                draft.clear()
                changed()
            }))
    }

    fun confirmDelete() {
        if (draft.count <= 1) return notice("至少要保留一個面板。")
        show(builder("刪除面板 ${draft.number}？")
            .setMessage("這個面板及其中所有項目都會移除，包含已隱藏的項目。")
            .setPositiveButton(R.string.delete_item, pick {
                draft.removePanel()
                changed()
            }))
    }

    private fun background() {
        val choices = PanelConfig.backgrounds
        val labels = choices.map {
            val name = context.getString(it.labelRes)
            if (it.id == draft.background.id) "✓ $name" else name
        }
        val builder = builder(context.getString(R.string.choose_background))
        val adapter = object : ArrayAdapter<String>(builder.context, android.R.layout.simple_list_item_1, labels) {
            override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
                val row = super.getView(position, convertView, parent) as TextView
                row.setBackgroundResource(choices[position].drawableRes)
                row.setTextColor(Color.WHITE)
                row.setShadowLayer(3f, 1f, 1f, Color.BLACK)
                return row
            }
        }
        show(builder.setAdapter(adapter, pick { index ->
            val id = choices[index].id
            if (id != draft.background.id) {
                draft.setBackground(id)
                changed()
            }
        }))
    }

    private fun grid() {
        val choices = PanelConfig.grids
        val labels = choices.map { context.getString(it.labelRes) }.toTypedArray()
        show(builder("所有面板共用格數").setSingleChoiceItems(labels, choices.indexOf(draft.grid), pick { index ->
            val grid = choices[index]
            if (grid != draft.grid) {
                if (draft.setGrid(grid)) changed() else notice("有面板的空格不足，已保留原本的格數。")
            }
        }))
    }
}
