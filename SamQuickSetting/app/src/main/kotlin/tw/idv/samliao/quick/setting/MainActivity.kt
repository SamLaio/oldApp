package tw.idv.samliao.quick.setting

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var storageView: TextView
    private lateinit var debugLogButton: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (handlePanelIntent(intent)) return
        setContentView(createContentView())
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handlePanelIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        if (::storageView.isInitialized) storageView.text = QuickActions.storageInfo(this)
        if (::debugLogButton.isInitialized) updateDebugLogButton()
        PanelHandleService.sync(this)
    }

    private fun createContentView(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(20), dp(40), dp(20), dp(28))
            setBackgroundColor(0xFFF8F8F5.toInt())
        }

        root.addView(label(getString(R.string.app_name), 32f, 0xFF202124.toInt(), Gravity.CENTER))
        root.addView(label(getString(R.string.app_summary), 16f, 0xFF5F6368.toInt(), Gravity.CENTER).apply {
            setPadding(0, dp(10), 0, dp(18))
        })

        root.addView(actionButton(R.string.open_floating_panel) { openFloatingPanel() })
        root.addView(actionButton(R.string.edge_handle_settings) {
            startActivity(Intent(this, EdgeHandleSettingsActivity::class.java))
        })
        root.addView(actionButton(R.string.torch_timer) { chooseTorchMinutes() })
        root.addView(actionButton(R.string.torch_camera_permission) {
            runCatching {
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            }.onFailure { Toast.makeText(this, R.string.action_failed, Toast.LENGTH_SHORT).show() }
        })
        debugLogButton = actionButton(R.string.enable_debug_log) { toggleDebugLog() }
        root.addView(debugLogButton)
        root.addView(actionButton(R.string.settings_done) { finish() })

        storageView = label("", 16f, 0xFF202124.toInt(), Gravity.START).apply {
            setPadding(0, dp(18), 0, dp(8))
        }
        root.addView(storageView)

        return ScrollView(this).apply { addView(root) }
    }

    private fun handlePanelIntent(intent: Intent?): Boolean {
        if (intent?.action != QuickActions.ACTION_SHOW_PANEL) return false
        startActivity(Intent(this, PanelLauncherActivity::class.java).setAction(QuickActions.ACTION_SHOW_PANEL))
        finish()
        return true
    }

    private fun chooseTorchMinutes() {
        val minutes = intArrayOf(0, 5, 10, 15, 30)
        val labels = minutes.map {
            if (it == 0) getString(R.string.torch_timer_off) else getString(R.string.torch_minutes, it)
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(R.string.torch_timer)
            .setSingleChoiceItems(labels, minutes.indexOf(QuickActions.torchMinutes(this))) { dialog, index ->
                QuickActions.setTorchMinutes(this, minutes[index])
                dialog.dismiss()
            }
            .show()
    }

    private fun toggleDebugLog() {
        DebugLog.setEnabled(this, !DebugLog.isEnabled(this))
        updateDebugLogButton()
    }

    private fun updateDebugLogButton() {
        debugLogButton.text = getString(if (DebugLog.isEnabled(this)) R.string.disable_debug_log else R.string.enable_debug_log)
    }

    private fun openFloatingPanel() {
        if (!QuickActions.canDrawOverlays(this)) {
            QuickActions.requestOverlayPermission(this)
            return
        }
        if ("${PanelConfig.PREFIX_SETTING}torch" in PanelConfig.items(this) &&
            checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), REQUEST_CAMERA)
            return
        }
        FloatingPanelService.open(this)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_CAMERA) FloatingPanelService.open(this)
    }

    private fun actionButton(labelRes: Int, action: () -> Unit): Button =
        Button(this).apply {
            setText(labelRes)
            textSize = 18f
            setAllCaps(false)
            setOnClickListener { action() }
            layoutParams = matchWrap().apply { topMargin = dp(10) }
        }

    private fun label(textValue: String, size: Float, color: Int, gravityValue: Int): TextView =
        TextView(this).apply {
            text = textValue
            textSize = size
            gravity = gravityValue
            setTextColor(color)
            layoutParams = matchWrap()
        }

    private fun matchWrap() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    )

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private companion object {
        const val REQUEST_CAMERA = 2003
    }
}
