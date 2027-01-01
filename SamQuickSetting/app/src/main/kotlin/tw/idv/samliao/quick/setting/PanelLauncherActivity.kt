package tw.idv.samliao.quick.setting

import android.app.Activity
import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle

class PanelLauncherActivity : Activity() {
    private val ssidPermissionCode = 2001
    private val prefsName = "panel_launcher"
    private val ssidPermissionAsked = "ssid_permission_asked"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences(prefsName, MODE_PRIVATE)
        val locationPermissions = arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
        if (!prefs.getBoolean(ssidPermissionAsked, false) &&
            locationPermissions.none { checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
        ) {
            prefs.edit().putBoolean(ssidPermissionAsked, true).apply()
            requestPermissions(locationPermissions, ssidPermissionCode)
            return
        }
        openPanel()
        finish()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        openPanel()
        finish()
    }

    private fun openPanel() {
        PanelHandleService.sync(this)
        if (!QuickActions.canDrawOverlays(this)) {
            QuickActions.requestOverlayPermission(this)
            return
        }
        FloatingPanelService.open(this)
    }
}
