package com.fan.edgex.ui.compose

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.annotation.StringRes
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.fan.edgex.R
import com.fan.edgex.license.PremiumActivator
import com.fan.edgex.config.AppConfig
import com.fan.edgex.config.ConfigBackupCodec
import com.fan.edgex.config.ConfigBackupData
import com.fan.edgex.config.ConfigBackupError
import com.fan.edgex.config.ConfigBackupException
import com.fan.edgex.config.ConfigBackupManager
import com.fan.edgex.config.HookConfigSnapshot
import com.fan.edgex.config.ModuleActivationState
import com.fan.edgex.config.configPrefs
import com.fan.edgex.config.getConfigBool
import com.fan.edgex.config.getConfigString
import com.fan.edgex.config.putConfig
import com.fan.edgex.service.UpdateCheckJobService
import com.fan.edgex.ui.compose.components.EdgeXToast
import com.fan.edgex.ui.compose.components.UpdateDialog
import com.fan.edgex.ui.compose.screens.AboutScreen
import com.fan.edgex.ui.compose.screens.EdgeLightingScreen
import com.fan.edgex.ui.compose.screens.FluidEffectScreen
import com.fan.edgex.ui.compose.screens.FreezerScreen
import com.fan.edgex.ui.compose.screens.GesturesScreen
import com.fan.edgex.ui.compose.screens.HomeCallbacks
import com.fan.edgex.ui.compose.screens.HomeScreen
import com.fan.edgex.ui.compose.screens.HomeStats
import com.fan.edgex.ui.compose.screens.KeysScreen
import com.fan.edgex.ui.compose.screens.MultiScreen
import com.fan.edgex.ui.compose.screens.PieScreen
import com.fan.edgex.ui.compose.screens.CustomPanelScreen
import com.fan.edgex.ui.compose.screens.PremiumScreen
import com.fan.edgex.ui.compose.screens.SideBarScreen
import com.fan.edgex.ui.compose.screens.ThemeScreen
import com.fan.edgex.ui.compose.theme.EdgeXAccent
import com.fan.edgex.ui.compose.theme.EdgeXTheme
import com.fan.edgex.ui.compose.theme.LocalEdgeXColors
import com.fan.edgex.utils.LauncherIconController
import com.fan.edgex.utils.UpdateChecker
import com.fan.edgex.utils.UpdateNotificationManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class EdgeXRoute(@StringRes val labelRes: Int) {
    Home(R.string.compose_route_home),
    Gestures(R.string.header_gestures),
    Keys(R.string.header_keys),
    Freezer(R.string.header_freezer),
    Pie(R.string.header_pie_settings),
    CustomPanel(R.string.menu_custom_panel),
    SideBar(R.string.menu_side_bar),
    Multi(R.string.menu_multi_actions),
    Theme(R.string.header_theme),
    EdgeLighting(R.string.menu_edge_lighting),
    FluidEffect(R.string.menu_fluid_effect),
    Premium(R.string.menu_premium),
    About(R.string.menu_about),
}

data class HomeUiState(
    val stats: HomeStats,
    val gesturesEnabled: Boolean,
    val debug: Boolean,
    val haptic: Boolean,
    val hapticType: String,
    val gestureExecuteOnRelease: Boolean,
    val hideLauncherIcon: Boolean,
    val keysEnabled: Boolean,
    val edgeLighting: Boolean,
    val moduleActive: Boolean,
    val accent: EdgeXAccent,
    val darkMode: Boolean,
    val autoUpdateCheck: Boolean,
    val premiumStatus: PremiumActivator.Status,
)

@Composable
fun EdgeXApp(
    launchIntent: Intent? = null,
    onConsumeLaunchIntent: () -> Unit = {},
    onRequestNotificationPermission: () -> Unit = {},
) {
    val context = LocalContext.current
    val updateChecking = stringResource(R.string.update_checking)
    val updateAlreadyLatest = stringResource(R.string.update_already_latest)
    val stack = remember { mutableStateListOf(EdgeXRoute.Home) }
    val saveableStateHolder = rememberSaveableStateHolder()
    val coroutineScope = rememberCoroutineScope()
    var uiState by remember { mutableStateOf(context.readHomeUiState()) }
    var toast by remember { mutableStateOf<String?>(null) }
    var availableUpdate by remember { mutableStateOf<UpdateChecker.ReleaseInfo?>(null) }
    var pendingImportBackup by remember { mutableStateOf<ConfigBackupData?>(null) }

    fun refresh() {
        uiState = context.readHomeUiState()
    }

    fun showToast(message: String) {
        toast = message
    }

    val exportConfigLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(ConfigBackupCodec.MIME_TYPE_JSON),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        coroutineScope.launch {
            val result = withContext(Dispatchers.IO) {
                ConfigBackupManager.exportToUri(context, uri)
            }
            result.onSuccess { summary ->
                showToast(context.getString(R.string.config_export_success, summary.entryCount))
            }.onFailure {
                showToast(context.getString(R.string.config_export_failed))
            }
        }
    }

    val importConfigLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        coroutineScope.launch {
            val result = withContext(Dispatchers.IO) {
                ConfigBackupManager.readBackupFromUri(context, uri)
            }
            result.onSuccess { backup ->
                pendingImportBackup = backup
            }.onFailure { throwable ->
                val errorRes = when ((throwable as? ConfigBackupException)?.error) {
                    ConfigBackupError.UNSUPPORTED_VERSION -> R.string.config_import_unsupported_version
                    ConfigBackupError.EMPTY_INPUT,
                    ConfigBackupError.INVALID_JSON,
                    ConfigBackupError.INVALID_FORMAT,
                    ConfigBackupError.INVALID_ENTRIES -> R.string.config_import_invalid_file
                    ConfigBackupError.FILE_TOO_LARGE,
                    null -> R.string.config_import_failed
                }
                showToast(context.getString(errorRes))
            }
        }
    }

    fun popRoute() {
        if (stack.size > 1) {
            val popped = stack.removeAt(stack.lastIndex)
            saveableStateHolder.removeState(popped)
        }
    }

    fun popRouteAndRefresh() {
        refresh()
        popRoute()
    }

    fun checkForUpdates() {
        val activity = context as? Activity ?: return
        showToast(updateChecking)
        UpdateChecker.checkNow(activity) { release ->
            if (release == null) {
                showToast(updateAlreadyLatest)
            } else {
                availableUpdate = release
            }
        }
    }

    LaunchedEffect(toast) {
        if (toast != null) {
            delay(1800)
            toast = null
        }
    }

    LaunchedEffect(launchIntent) {
        val intent = launchIntent ?: return@LaunchedEffect
        when (intent.getStringExtra(HookConfigSnapshot.EXTRA_UPDATE_KIND)) {
            HookConfigSnapshot.UPDATE_KIND_APP -> {
                val tag = intent.getStringExtra(HookConfigSnapshot.EXTRA_UPDATE_TAG).orEmpty()
                val version = intent.getStringExtra(HookConfigSnapshot.EXTRA_UPDATE_VERSION).orEmpty()
                val body = intent.getStringExtra(HookConfigSnapshot.EXTRA_UPDATE_BODY).orEmpty()
                val url = intent.getStringExtra(HookConfigSnapshot.EXTRA_UPDATE_URL).orEmpty()
                if (tag.isNotBlank() && version.isNotBlank()) {
                    availableUpdate = UpdateChecker.ReleaseInfo(tag, version, body, url)
                    UpdateNotificationManager.cancel(context, HookConfigSnapshot.UPDATE_KIND_APP)
                }
                onConsumeLaunchIntent()
            }
            HookConfigSnapshot.UPDATE_KIND_DEX -> {
                if (stack.lastOrNull() != EdgeXRoute.Premium) {
                    stack.add(EdgeXRoute.Premium)
                }
                UpdateNotificationManager.cancel(context, HookConfigSnapshot.UPDATE_KIND_DEX)
                onConsumeLaunchIntent()
            }
        }
    }

    LaunchedEffect(Unit) {
        (context as? Activity)?.let { activity ->
            UpdateChecker.checkOnLaunch(activity) { availableUpdate = it }
        }
        ModuleActivationState.requestRefresh(context)
        delay(350)
        refresh()
    }

    EdgeXTheme(darkTheme = uiState.darkMode, accent = uiState.accent) {
        val colors = LocalEdgeXColors.current
        BackHandler(enabled = stack.size > 1) {
            when (stack.last()) {
                EdgeXRoute.Gestures,
                EdgeXRoute.Theme -> popRouteAndRefresh()
                else -> popRoute()
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.bg)
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            val route = stack.last()
            saveableStateHolder.SaveableStateProvider(key = route) {
                when (route) {
                    EdgeXRoute.Home -> HomeScreen(
                        state = uiState,
                        callbacks = HomeCallbacks(
                            openRoute = { stack.add(it) },
                            showToast = ::showToast,
                            setDebug = {
                                context.putConfig(AppConfig.DEBUG_MATRIX, it)
                                refresh()
                            },
                            setHaptic = {
                                context.putConfig(AppConfig.HAPTIC_FEEDBACK, it)
                                refresh()
                            },
                            setHapticType = {
                                context.putConfig(AppConfig.HAPTIC_FEEDBACK_TYPE, it)
                                refresh()
                            },
                            setGestureExecuteOnRelease = {
                                context.putConfig(AppConfig.GESTURE_EXECUTE_ON_RELEASE, it)
                                refresh()
                            },
                            setHideLauncherIcon = { hidden ->
                                context.putConfig(AppConfig.HIDE_LAUNCHER_ICON, hidden)
                                LauncherIconController.setHidden(context, hidden)
                                refresh()
                            },
                            exportConfig = {
                                runCatching {
                                    exportConfigLauncher.launch(ConfigBackupCodec.defaultBackupFileName())
                                }.onFailure {
                                    showToast(context.getString(R.string.config_export_failed))
                                }
                            },
                            importConfig = {
                                runCatching {
                                    importConfigLauncher.launch(arrayOf("*/*"))
                                }.onFailure {
                                    showToast(context.getString(R.string.config_import_failed))
                                }
                            },
                        ),
                    )
                    EdgeXRoute.Gestures -> GesturesScreen(
                        onBack = ::popRouteAndRefresh,
                        showToast = ::showToast,
                        onOpenMultiActions = { stack.add(EdgeXRoute.Multi) },
                    )
                    EdgeXRoute.Freezer -> FreezerScreen(
                        onBack = ::popRouteAndRefresh,
                        showToast = ::showToast,
                    )
                    EdgeXRoute.Keys -> KeysScreen(
                        onBack = ::popRouteAndRefresh,
                        showToast = ::showToast,
                    )
                    EdgeXRoute.Pie -> PieScreen(
                        onBack = ::popRoute,
                    )
                    EdgeXRoute.CustomPanel -> CustomPanelScreen(
                        onBack = ::popRoute,
                    )
                    EdgeXRoute.SideBar -> SideBarScreen(
                        onBack = ::popRoute,
                    )
                    EdgeXRoute.Multi -> MultiScreen(
                        onBack = ::popRoute,
                        showToast = ::showToast,
                    )
                    EdgeXRoute.Theme -> ThemeScreen(
                        onBack = ::popRouteAndRefresh,
                        onThemeChanged = ::refresh,
                        showToast = ::showToast,
                    )
                    EdgeXRoute.EdgeLighting -> EdgeLightingScreen(
                        onBack = ::popRoute,
                        showToast = ::showToast,
                    )
                    EdgeXRoute.FluidEffect -> FluidEffectScreen(
                        onBack = ::popRoute,
                        showToast = ::showToast,
                    )
                    EdgeXRoute.Premium -> PremiumScreen(
                        onBack = ::popRoute,
                        onOpenEdgeLighting = { stack.add(EdgeXRoute.EdgeLighting) },
                        onOpenFluidEffect = { stack.add(EdgeXRoute.FluidEffect) },
                        showToast = ::showToast,
                    )
                    EdgeXRoute.About -> AboutScreen(
                        onBack = ::popRoute,
                        showToast = ::showToast,
                        autoUpdateCheck = uiState.autoUpdateCheck,
                        onAutoUpdateCheckChanged = { enabled ->
                            context.putConfig(AppConfig.AUTO_UPDATE_CHECK, enabled)
                            UpdateCheckJobService.syncSchedule(context)
                            if (enabled) {
                                onRequestNotificationPermission()
                            } else {
                                UpdateNotificationManager.cancel(context, null)
                            }
                            refresh()
                        },
                        onCheckForUpdates = ::checkForUpdates,
                        onOpenSupportAuthor = { stack.add(EdgeXRoute.Premium) },
                    )
                }
            }

            EdgeXToast(
                message = toast,
                modifier = Modifier.align(androidx.compose.ui.Alignment.BottomCenter),
            )

            availableUpdate?.let { release ->
                UpdateDialog(
                    release = release,
                    onDismiss = { availableUpdate = null },
                    onSkip = {
                        UpdateChecker.skipVersion(context, release)
                        UpdateNotificationManager.cancel(context, HookConfigSnapshot.UPDATE_KIND_APP)
                        availableUpdate = null
                    },
                )
            }

            pendingImportBackup?.let { backup ->
                AlertDialog(
                    onDismissRequest = { pendingImportBackup = null },
                    title = { Text(stringResource(R.string.config_import_confirm_title)) },
                    text = {
                        Text(
                            stringResource(
                                R.string.config_import_confirm_message,
                                backup.entries.size,
                            ),
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                pendingImportBackup = null
                                coroutineScope.launch {
                                    val applied = withContext(Dispatchers.IO) {
                                        ConfigBackupManager.applyBackup(context, backup)
                                    }
                                    if (applied) {
                                        refresh()
                                        showToast(
                                            context.getString(
                                                R.string.config_import_success,
                                                backup.entries.size,
                                            ),
                                        )
                                    } else {
                                        showToast(context.getString(R.string.config_import_failed))
                                    }
                                }
                            },
                        ) {
                            Text(stringResource(R.string.config_import_confirm_action))
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { pendingImportBackup = null }) {
                            Text(stringResource(android.R.string.cancel))
                        }
                    },
                )
            }
        }
    }
}

private fun Context.readHomeUiState(): HomeUiState =
    HomeUiState(
        stats = readHomeStats(),
        gesturesEnabled = getConfigBool(AppConfig.GESTURES_ENABLED),
        debug = getConfigBool(AppConfig.DEBUG_MATRIX),
        haptic = getConfigBool(AppConfig.HAPTIC_FEEDBACK, default = true),
        hapticType = getConfigString(
            AppConfig.HAPTIC_FEEDBACK_TYPE,
            AppConfig.HAPTIC_FEEDBACK_TYPE_CLICK,
        ),
        gestureExecuteOnRelease = getConfigBool(AppConfig.GESTURE_EXECUTE_ON_RELEASE),
        hideLauncherIcon = LauncherIconController.isHidden(this),
        keysEnabled = getConfigBool(AppConfig.KEYS_ENABLED),
        edgeLighting = getConfigBool(AppConfig.EDGE_LIGHTING_ENABLED, default = true),
        moduleActive = ModuleActivationState.isActive(this),
        accent = EdgeXAccent.fromId(getConfigString(AppConfig.UI_ACCENT, EdgeXAccent.Default.id)),
        darkMode = run {
            val darkSetting = getConfigString(AppConfig.UI_DARK_MODE, "system")
            when (darkSetting) {
                "dark" -> true
                "light" -> false
                "system" -> (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                        android.content.res.Configuration.UI_MODE_NIGHT_YES
                else -> darkSetting.toBooleanStrictOrNull() ?: ((resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                        android.content.res.Configuration.UI_MODE_NIGHT_YES)
            }
        },
        autoUpdateCheck = getConfigBool(AppConfig.AUTO_UPDATE_CHECK, default = true),
        premiumStatus = PremiumActivator.status(this),
    )

private fun Context.readHomeStats(): HomeStats {
    val configuredGestures = AppConfig.ZONES.sumOf { zone ->
        AppConfig.GESTURES.count { gesture ->
            val value = getConfigString(AppConfig.gestureAction(zone, gesture), "none")
            value.isNotBlank() && value != "none"
        }
    }
    val prefs = configPrefs()
    val activeZones = AppConfig.ZONES.count { zone ->
        val enabledKey = AppConfig.zoneEnabled(zone)
        if (prefs.contains(enabledKey)) {
            getConfigBool(enabledKey)
        } else {
            AppConfig.GESTURES.any { gesture ->
                AppConfig.isActiveActionValue(getConfigString(AppConfig.gestureAction(zone, gesture), "none"))
            }
        }
    }
    val frozenCount = prefs
        .getString(AppConfig.FREEZER_APP_LIST, null)
        ?.split(',')
        ?.count { it.isNotBlank() }
        ?: 0
    val keyCount = if (getConfigBool(AppConfig.KEYS_ENABLED)) {
        listOf(24, 25, 26).count { keyCode ->
            val enabledKey = AppConfig.keyEnabled(keyCode)
            if (prefs.contains(enabledKey)) {
                getConfigBool(enabledKey)
            } else {
                AppConfig.KEY_TRIGGERS.any { trigger ->
                    AppConfig.isActiveActionValue(getConfigString(AppConfig.keyAction(keyCode, trigger), "none"))
                }
            }
        }
    } else {
        0
    }
    return HomeStats(
        configuredGestures = configuredGestures,
        activeZones = activeZones,
        frozenApps = frozenCount,
        keyCount = keyCount,
    )
}
