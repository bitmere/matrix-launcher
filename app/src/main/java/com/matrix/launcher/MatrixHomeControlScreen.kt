package com.matrix.launcher

import android.Manifest
import android.app.role.RoleManager
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class HomeControlCopy(val title: String, val detail: String)

internal fun homeControlStatusCopy(status: HomeRecovery.Status): HomeControlCopy = when (status) {
    HomeRecovery.Status.ACTIVE -> HomeControlCopy(
        "Home control · Active",
        "Capture and redirect are running. Review in Android Accessibility"
    )
    HomeRecovery.Status.MASTER_DISABLED -> HomeControlCopy(
        "Home control · Paused by TV",
        "Selected in Accessibility, but system accessibility is off. Toggle off and on, or enable Startup recovery"
    )
    HomeRecovery.Status.SELECTED_UNBOUND -> HomeControlCopy(
        "Home control · Selected, not running",
        "Selected in Accessibility, but the TV blocked background binding. Toggle off and on, and allow Auto-start"
    )
    HomeRecovery.Status.OFF -> HomeControlCopy(
        "Home control · Off",
        "Enable Matrix Launcher · Home control in Accessibility"
    )
}

private data class HomeControlUiState(
    val config: RemoteConfig,
    val status: HomeRecovery.Status,
    val recoveryEnabled: Boolean,
    val canWriteSecureSettings: Boolean
)

/** Changes are opt-in. Preview launch never binds services, grants permissions or replaces Home. */
@Composable
internal fun MatrixHomeControlScreen(page: String, repository: ComposeHomeRepository, push: (String) -> Unit,
    back: () -> Unit, open: (Intent) -> Unit, notice: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val prefs = repository.prefs
    var revision by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) revision++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    fun mode(capture: Boolean) {
        prefs.edit { putBoolean("matrix_home_redirect", true); putBoolean("matrix_home_key_filter", capture) }
        HomeKeyService.updateHomeRedirect(); revision++
        notice("Enable this app's Home control in Accessibility and turn off other launcher overrides first.")
        open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }
    val uiState by produceState<HomeControlUiState?>(null, revision) {
        value = withContext(Dispatchers.IO) {
            val app = context.applicationContext
            HomeControlUiState(
                config = RemoteConfig.load(app),
                status = HomeRecovery.status(app),
                recoveryEnabled = HomeRecovery.enabled(app),
                canWriteSecureSettings = app.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) ==
                    PackageManager.PERMISSION_GRANTED
            )
        }
    }
    val state = uiState
    if (state == null) { MatrixStatusPage("Home controls", "Reading remote configuration...", true, back); return }
    val config = state.config
    val status = state.status
    val statusCopy = homeControlStatusCopy(status)
    when (page) {
        "home-control" -> {
            val options = buildList {
                add(SettingAction(statusCopy.title, statusCopy.detail, id = "home-status") {
                    open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                })
                if ((status == HomeRecovery.Status.MASTER_DISABLED || status == HomeRecovery.Status.SELECTED_UNBOUND) &&
                    state.canWriteSecureSettings) {
                    add(SettingAction("Repair Home control", "Rebind the selected Accessibility service now",
                        MatrixControlRole.Action, id = "home-repair") {
                        scope.launch {
                            val connected = withContext(Dispatchers.IO) { HomeRecovery.repairNow(context) }
                            revision++
                            notice(if (connected) "Home control is active."
                                else "Selected in Accessibility, but still blocked. Check Auto-start permissions in TV settings.")
                        }
                    })
                }
                add(SettingAction("Choose default Home", "Some Google TV firmware keeps its own launcher; Home capture is the fallback") {
                    val roles = if (Build.VERSION.SDK_INT >= 29) context.getSystemService(RoleManager::class.java) else null
                    open(if (Build.VERSION.SDK_INT >= 29 && roles != null && roles.isRoleAvailable(RoleManager.ROLE_HOME)) roles.createRequestRoleIntent(RoleManager.ROLE_HOME) else Intent(Settings.ACTION_HOME_SETTINGS))
                })
                add(SettingAction("Home redirect options", "Capture, window redirect and controller passthrough") { push("home-redirect") })
                add(SettingAction("Startup recovery", "Repairs the master switch and rebound state while selected; manufacturer auto-start access may also be required", checked = state.recoveryEnabled) {
                    if (!state.recoveryEnabled && !state.canWriteSecureSettings) push("home-recovery-permission")
                    else HomeRecovery.setEnabled(context, !state.recoveryEnabled) { revision++ }
                })
                add(SettingAction("Remote mappings", "Configured app/Input/Settings buttons are honored by Home capture") { push("home-remote") })
                add(SettingAction("Search in header", "Display the search icon in the top header toolbar", checked = prefs.getBoolean("home_search_enabled", true)) {
                    prefs.edit { putBoolean("home_search_enabled", !prefs.getBoolean("home_search_enabled", true)) }
                    revision++
                })
            }
            SettingsPage("Matrix Home setup", "Only enable one launcher's override. The accessibility shortcut toggle alone does not bind Home control.", options, back)
        }
        "home-redirect" -> SettingsPage("Home redirect", "Home key filtering may make held-volume buttons move one step per press on some TCL firmware.", listOf(
            SettingAction("Window-only redirect", "Normal key handling; rapid Home presses may escape to Google TV", MatrixControlRole.Action) { mode(false) },
            SettingAction("Capture Home key", "Consumes Home and supports configured remote mappings") { push("home-capture-confirm") },
            SettingAction("Stop Matrix redirect", "Does not alter other launchers' services", MatrixControlRole.Secondary) {
                prefs.edit { putBoolean("matrix_home_redirect", false) }
                HomeRecovery.setEnabled(context, false) { revision++ }
                HomeKeyService.updateHomeRedirect(); revision++; notice("Matrix redirect stopped.")
            },
            SettingAction("Controller passthrough", "Pause filtering while a controller is connected", checked = prefs.getBoolean("matrix_gamepad_passthrough", config.gamepadPassthrough)) {
                prefs.edit { putBoolean("matrix_gamepad_passthrough", !prefs.getBoolean("matrix_gamepad_passthrough", config.gamepadPassthrough)) }; HomeKeyService.updateHomeRedirect(); revision++
            }
        ), back)
        "home-capture-confirm" -> SettingsPage("Capture Home?", "Test the real Home key repeatedly, D-pad navigation and holding Volume Up after enabling. Use window-only mode if key repeats are more important on your firmware.",
            listOf(SettingAction("Set up Home capture", role = MatrixControlRole.Action) { mode(true) }), back)
        "home-recovery-permission" -> SettingsPage("Recovery permission",
            "Run once from a trusted computer:\n\nadb shell pm grant ${context.packageName} android.permission.WRITE_SECURE_SETTINGS\n\nOn TVs that block background Accessibility binding after standby (such as TCL), also allow Auto-start in TV Guard / App permissions or run:\n\nadb shell cmd appops set ${context.packageName} AUTO_START allow\nadb shell cmd appops write-settings\n\nThen return to Home setup and enable Startup recovery.",
            emptyList(), back)
        "home-remote" -> {
            SettingsPage("Remote & buttons", "Input and Settings requests use this Compose Home. Mappings use config.xml or the existing config.json theme overlay; unknown keys are ignored.", listOf(
                SettingAction("Input button", "${config.inputKeycodes.size} configured keycodes · opens the same Inputs page as the toolbar") { open(HomeRequest.intent(context, HomeRequest.ACTION_VIEW_INPUTS)) },
                SettingAction("Settings button", "Open the shared quick-settings panel") { open(Intent(context, QuickSettingsActivity::class.java)) }
            ), back)
        }
    }
}
