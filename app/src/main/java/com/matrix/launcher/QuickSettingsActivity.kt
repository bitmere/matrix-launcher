package com.matrix.launcher

import android.app.ActivityManager
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.isCrossWindowBlurEnabled

/** Same shared settings rows as Home, over the current app in a separate translucent task. */
class QuickSettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val safeMode = MatrixSafeMode.isOn(getSharedPreferences(MatrixPrefs.FILE, MODE_PRIVATE))
        setContent { MatrixTvTheme {
            BackHandler { finish() }
            val lowRam = remember { getSystemService(ActivityManager::class.java)?.isLowRamDevice == true }
            val crossWindowSupported = LocalWindowInfo.current.isCrossWindowBlurEnabled
            val capabilities = remember(lowRam, crossWindowSupported) {
                MatrixCapabilities.decide(
                    safeMode = safeMode,
                    lowRam = lowRam,
                    sdkInt = Build.VERSION.SDK_INT,
                    measuredGpu = crossWindowSupported,
                )
            }
            val blurActive = dialogBlurEnabled(capabilities.material, crossWindowSupported)
            SideEffect {
                if (Build.VERSION.SDK_INT >= 31) {
                    val radiusPx = if (blurActive) (18f * resources.displayMetrics.density).toInt().coerceAtLeast(1) else 0
                    window.setBackgroundBlurRadius(radiusPx)
                }
            }
            CompositionLocalProvider(LocalMatrixCapabilities provides capabilities) {
                Box(Modifier.fillMaxSize().background(matrixDialogScrimColor()), contentAlignment = Alignment.CenterEnd) {
                    MatrixPanel {
                        SettingsPage("Quick settings", "Back returns to the current app.", listOf(
                            SettingAction("TV settings") { open(SystemSettings.intent(this@QuickSettingsActivity, Settings.ACTION_SETTINGS)) },
                            SettingAction("Picture") { open(SystemSettings.intent(this@QuickSettingsActivity, Settings.ACTION_DISPLAY_SETTINGS)) },
                            SettingAction("Network") { open(SystemSettings.intent(this@QuickSettingsActivity, Settings.ACTION_WIFI_SETTINGS)) },
                            SettingAction("Apps") { open(SystemSettings.intent(this@QuickSettingsActivity, Settings.ACTION_MANAGE_APPLICATIONS_SETTINGS)) },
                            SettingAction("Matrix settings") { open(HomeRequest.intent(this@QuickSettingsActivity, HomeRequest.ACTION_LAUNCHER_SETTINGS)) }
                        ), ::finish)
                    }
                }
            }
        } }
    }
    private fun open(intent: Intent) {
        try { startActivity(intent) }
        catch (failure: android.content.ActivityNotFoundException) { Toast.makeText(this, "Unavailable on this TV", Toast.LENGTH_SHORT).show() }
        catch (failure: SecurityException) { Toast.makeText(this, "Not permitted by this TV", Toast.LENGTH_SHORT).show() }
        finish()
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); finish() }
    override fun onPause() { super.onPause(); finish() }
}
