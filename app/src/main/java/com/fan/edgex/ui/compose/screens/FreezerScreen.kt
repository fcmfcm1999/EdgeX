package com.fan.edgex.ui.compose.screens

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.provider.Settings
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.fan.edgex.R
import com.fan.edgex.config.AppConfig
import com.fan.edgex.config.FreezerAppPolicy
import com.fan.edgex.config.FreezerAppStatus
import com.fan.edgex.config.FreezerBootstrap
import com.fan.edgex.config.FreezerFilterTab
import com.fan.edgex.config.configPrefs
import com.fan.edgex.config.getConfigString
import com.fan.edgex.config.putConfig
import com.fan.edgex.ui.compose.components.EdgeXBottomSheet
import com.fan.edgex.ui.compose.components.EdgeXChip
import com.fan.edgex.ui.compose.components.EdgeXDivider
import com.fan.edgex.ui.compose.components.EdgeXIcon
import com.fan.edgex.ui.compose.components.EdgeXIcons
import com.fan.edgex.ui.compose.components.EdgeXListGroup
import com.fan.edgex.ui.compose.components.EdgeXTopBar
import com.fan.edgex.ui.compose.theme.EdgeXRadius
import com.fan.edgex.ui.compose.theme.LocalEdgeXColors
import com.topjohnwu.superuser.Shell
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.absoluteValue

private data class FreezerApp(
    val packageName: String,
    val label: String,
    val inFreezer: Boolean,
    val isFrozen: Boolean,
    val icon: Drawable?,
) {
    val status: FreezerAppStatus = FreezerAppPolicy.statusOf(inFreezer = inFreezer, isFrozen = isFrozen)
    val avatar: String = label.trim().take(1).ifBlank { packageName.take(1).uppercase() }
}

@Composable
fun FreezerScreen(
    onBack: () -> Unit,
    showToast: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    var apps by remember { mutableStateOf<List<FreezerApp>>(emptyList()) }
    var freezerPackages by remember { mutableStateOf<Set<String>>(emptySet()) }
    var loading by remember { mutableStateOf(true) }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf(FreezerFilterTab.All) }
    var filterInitialized by remember { mutableStateOf(false) }
    var busyPackage by remember { mutableStateOf<String?>(null) }
    var sheetApp by remember { mutableStateOf<FreezerApp?>(null) }

    fun reload(showSpinner: Boolean = false) {
        scope.launch {
            if (showSpinner) loading = true
            val nextFreezerPackages = FreezerAppPolicy.parseFreezerPackages(
                context.getConfigString(AppConfig.FREEZER_APP_LIST),
            )
            val loadedApps = context.loadFreezerApps(nextFreezerPackages)
            freezerPackages = nextFreezerPackages
            apps = loadedApps
            if (!filterInitialized) {
                filter = FreezerAppPolicy.defaultFilter(hasFreezerApps = loadedApps.any { it.inFreezer })
                filterInitialized = true
            }
            loading = false
        }
    }

    fun runSingleOp(packageName: String, block: suspend () -> Unit) {
        if (busyPackage != null) return
        busyPackage = packageName
        scope.launch {
            try {
                block()
            } finally {
                busyPackage = null
            }
        }
    }

    fun addToFreezer(app: FreezerApp, freezeImmediately: Boolean) {
        runSingleOp(app.packageName) {
            if (!freezeImmediately || app.isFrozen) {
                context.updateFreezerList(app.packageName, inFreezer = true)
                showToast(context.getString(R.string.compose_freezer_added_only, app.label))
                reload()
            } else {
                val success = withContext(Dispatchers.IO) {
                    runRootCommand("pm disable ${app.packageName}")
                }
                if (success) {
                    context.updateFreezerList(app.packageName, inFreezer = true)
                    showToast(context.getString(R.string.compose_freezer_added_frozen, app.label))
                    reload()
                } else {
                    showToast(context.getString(R.string.compose_freeze_failed))
                }
            }
        }
    }

    fun removeFromFreezer(app: FreezerApp) {
        runSingleOp(app.packageName) {
            if (app.isFrozen) {
                val success = withContext(Dispatchers.IO) {
                    runRootCommand("pm enable ${app.packageName}")
                }
                if (success) {
                    context.updateFreezerList(app.packageName, inFreezer = false)
                    showToast(context.getString(R.string.compose_freezer_removed_unfrozen, app.label))
                    reload()
                } else {
                    showToast(context.getString(R.string.compose_unfreeze_failed))
                }
            } else {
                context.updateFreezerList(app.packageName, inFreezer = false)
                showToast(context.getString(R.string.compose_freezer_removed_only, app.label))
                reload()
            }
        }
    }

    fun toggleFreezeKeepInFreezer(app: FreezerApp) {
        runSingleOp(app.packageName) {
            val targetFreeze = !app.isFrozen
            val success = withContext(Dispatchers.IO) {
                runRootCommand(if (targetFreeze) "pm disable ${app.packageName}" else "pm enable ${app.packageName}")
            }
            if (success) {
                val toastRes = if (targetFreeze) {
                    R.string.compose_freezer_refrozen_single
                } else {
                    R.string.compose_freezer_temp_unfrozen
                }
                showToast(context.getString(toastRes, app.label))
                reload()
            } else {
                showToast(
                    context.getString(
                        if (targetFreeze) R.string.compose_freeze_failed else R.string.compose_unfreeze_failed,
                    ),
                )
            }
        }
    }

    fun launchApp(app: FreezerApp) {
        val intent = context.packageManager.getLaunchIntentForPackage(app.packageName)
        if (intent != null) {
            runCatching {
                intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(intent)
            }.onFailure { error ->
                showToast(context.getString(R.string.toast_error, error.message.orEmpty()))
            }
        } else {
            showToast(context.getString(R.string.toast_cannot_launch))
        }
    }

    fun unfreezeAndLaunch(app: FreezerApp) {
        runSingleOp(app.packageName) {
            val success = withContext(Dispatchers.IO) {
                runRootCommand("pm enable ${app.packageName}")
            }
            if (!success) {
                showToast(context.getString(R.string.compose_unfreeze_failed))
                return@runSingleOp
            }
            reload()
            var intent: Intent? = null
            repeat(5) { attempt ->
                intent = context.packageManager.getLaunchIntentForPackage(app.packageName)
                if (intent != null) return@repeat
                if (attempt < 4) delay(150L)
            }
            val resolved = intent
            if (resolved != null) {
                runCatching {
                    resolved.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(resolved)
                }.onFailure { error ->
                    showToast(context.getString(R.string.toast_error, error.message.orEmpty()))
                }
            } else {
                showToast(context.getString(R.string.toast_cannot_launch))
            }
        }
    }

    fun enableExternalApp(app: FreezerApp) {
        runSingleOp(app.packageName) {
            val success = withContext(Dispatchers.IO) {
                runRootCommand("pm enable ${app.packageName}")
            }
            if (success) {
                showToast(context.getString(R.string.compose_freezer_enabled_only, app.label))
                reload()
            } else {
                showToast(context.getString(R.string.compose_unfreeze_failed))
            }
        }
    }

    fun openAppInfo(app: FreezerApp) {
        runCatching {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = "package:${app.packageName}".toUri()
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure { error ->
            showToast(context.getString(R.string.toast_error, error.message.orEmpty()))
        }
    }

    LaunchedEffect(Unit) {
        FreezerBootstrap.ensureMigrated(context)
        reload(showSpinner = true)
    }

    DisposableEffect(lifecycleOwner, context) {
        val lifecycleObserver = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                reload(showSpinner = apps.isEmpty())
            }
        }
        lifecycleOwner.lifecycle.addObserver(lifecycleObserver)

        val packageReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                reload(showSpinner = false)
            }
        }
        val filterIntent = IntentFilter(Intent.ACTION_PACKAGE_CHANGED).apply {
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(
            context,
            packageReceiver,
            filterIntent,
            ContextCompat.RECEIVER_EXPORTED,
        )

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
            runCatching { context.unregisterReceiver(packageReceiver) }
        }
    }

    val inFreezerCount = apps.count { it.inFreezer }
    val frozenInFreezerCount = apps.count { it.status == FreezerAppStatus.InFreezerFrozen }
    val thawedInFreezerCount = apps.count { it.status == FreezerAppStatus.InFreezerThawed }

    val displayed = apps.filter { app ->
        val matchesQuery = query.isBlank()
            || app.label.contains(query, ignoreCase = true)
            || app.packageName.contains(query, ignoreCase = true)
        matchesQuery && FreezerAppPolicy.matchesFilter(app.status, filter)
    }

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 96.dp),
        ) {
            item {
                EdgeXTopBar(title = stringResource(R.string.header_freezer), onBack = onBack)
                FreezerHeader(
                    frozenInFreezerCount = frozenInFreezerCount,
                    inFreezerCount = inFreezerCount,
                    thawedInFreezerCount = thawedInFreezerCount,
                )
                SearchBox(query = query, onQueryChange = { query = it })
                FilterTabs(
                    filter = filter,
                    counts = mapOf(
                        FreezerFilterTab.InFreezer to inFreezerCount,
                        FreezerFilterTab.Thawed to thawedInFreezerCount,
                        FreezerFilterTab.Frozen to frozenInFreezerCount,
                        FreezerFilterTab.All to apps.size,
                    ),
                    onFilter = { filter = it },
                )
            }
            if (loading) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(48.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = LocalEdgeXColors.current.accent)
                    }
                }
            } else {
                item {
                    EdgeXListGroup(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                        displayed.forEachIndexed { index, app ->
                            FreezerAppRow(
                                app = app,
                                busy = busyPackage == app.packageName,
                                onRowClick = { if (busyPackage == null) sheetApp = app },
                                onAddToFreezer = { addToFreezer(app, freezeImmediately = true) },
                                onToggleFreeze = { toggleFreezeKeepInFreezer(app) },
                                onRemoveFromFreezer = { removeFromFreezer(app) },
                            )
                            if (index != displayed.lastIndex) EdgeXDivider()
                        }
                        if (displayed.isEmpty()) {
                            EmptyFreezerRow()
                        }
                    }
                }
            }
        }

        if (freezerPackages.isNotEmpty() || inFreezerCount > 0) {
            FloatingActionButton(
                onClick = {
                    if (busyPackage != null) return@FloatingActionButton
                    scope.launch {
                        val targets = FreezerAppPolicy.packagesToRefreeze(
                            freezerPackages = freezerPackages,
                            enabledStateByPackage = apps.associate { it.packageName to !it.isFrozen },
                        )
                        if (targets.isEmpty()) {
                            showToast(context.getString(R.string.toast_no_apps_to_freeze))
                            return@launch
                        }
                        showToast(context.getString(R.string.compose_refreezing))
                        withContext(Dispatchers.IO) {
                            targets.forEach { pkg ->
                                runRootCommand("pm disable $pkg")
                            }
                        }
                        reload()
                        showToast(context.getString(R.string.compose_refrozen))
                    }
                },
                containerColor = LocalEdgeXColors.current.accent,
                contentColor = LocalEdgeXColors.current.onAccent,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(22.dp)
                    .testTag("freezer_refreeze_all_fab"),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    EdgeXIcon(EdgeXIcons.Refreeze, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text(
                        text = if (thawedInFreezerCount > 0) {
                            stringResource(R.string.compose_refreeze_all_count, thawedInFreezerCount)
                        } else {
                            stringResource(R.string.compose_refreeze_all)
                        },
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }

        FreezerAppActionSheet(
            app = sheetApp,
            onDismiss = { sheetApp = null },
            onUnfreezeAndLaunch = { app ->
                sheetApp = null
                unfreezeAndLaunch(app)
            },
            onUnfreezeTemporarily = { app ->
                sheetApp = null
                toggleFreezeKeepInFreezer(app)
            },
            onRefreeze = { app ->
                sheetApp = null
                toggleFreezeKeepInFreezer(app)
            },
            onLaunch = { app ->
                sheetApp = null
                launchApp(app)
            },
            onRemoveFromFreezer = { app ->
                sheetApp = null
                removeFromFreezer(app)
            },
            onAddAndFreeze = { app ->
                sheetApp = null
                addToFreezer(app, freezeImmediately = true)
            },
            onAddWithoutFreezing = { app ->
                sheetApp = null
                addToFreezer(app, freezeImmediately = false)
            },
            onEnableExternal = { app ->
                sheetApp = null
                enableExternalApp(app)
            },
            onOpenAppInfo = { app ->
                sheetApp = null
                openAppInfo(app)
            },
        )
    }
}

@Composable
private fun FreezerHeader(
    frozenInFreezerCount: Int,
    inFreezerCount: Int,
    thawedInFreezerCount: Int,
) {
    val colors = LocalEdgeXColors.current
    Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = "$frozenInFreezerCount",
                color = colors.onSurface,
                fontWeight = FontWeight.Bold,
                fontSize = 32.sp,
                lineHeight = 34.sp,
            )
            Text(
                text = " / $inFreezerCount",
                color = colors.onSurfaceDim,
                fontWeight = FontWeight.Bold,
                fontSize = 26.sp,
                lineHeight = 30.sp,
            )
            Text(
                text = stringResource(R.string.compose_freezer_unit),
                color = colors.onSurfaceDim,
                fontWeight = FontWeight.Medium,
                fontSize = 13.sp,
                modifier = Modifier.padding(start = 6.dp, bottom = 3.dp),
            )
        }
        when {
            thawedInFreezerCount > 0 -> {
                Row(
                    modifier = Modifier.padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(colors.warn),
                    )
                    Text(
                        text = stringResource(R.string.compose_freezer_thawed_hint, thawedInFreezerCount),
                        color = colors.warn,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 13.sp,
                    )
                }
            }
            inFreezerCount == 0 -> {
                Text(
                    text = stringResource(R.string.compose_freezer_empty_hint),
                    color = colors.onSurfaceDim,
                    fontWeight = FontWeight.Medium,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            else -> Unit
        }
    }
}

@Composable
private fun SearchBox(query: String, onQueryChange: (String) -> Unit) {
    val colors = LocalEdgeXColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, top = 10.dp, end = 16.dp, bottom = 12.dp)
            .height(50.dp)
            .clip(RoundedCornerShape(25.dp))
            .background(colors.surface1)
            .border(1.dp, colors.outline, RoundedCornerShape(25.dp))
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        EdgeXIcon(
            EdgeXIcons.Search,
            contentDescription = null,
            tint = colors.onSurfaceDim,
            modifier = Modifier.size(18.dp),
        )
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            textStyle = TextStyle(
                color = colors.onSurface,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
            ),
            cursorBrush = SolidColor(colors.accent),
            modifier = Modifier
                .testTag("freezer_search")
                .weight(1f),
            decorationBox = { innerTextField ->
                if (query.isBlank()) {
                    Text(
                        stringResource(R.string.compose_search_apps_hint),
                        color = colors.onSurfaceDim,
                        fontSize = 15.sp,
                    )
                }
                innerTextField()
            },
        )
        if (query.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(colors.surface2)
                    .clickable { onQueryChange("") },
                contentAlignment = Alignment.Center,
            ) {
                EdgeXIcon(
                    EdgeXIcons.Close,
                    contentDescription = stringResource(R.string.compose_freezer_clear_search),
                    tint = colors.onSurfaceDim,
                    modifier = Modifier.size(14.dp),
                )
            }
        }
    }
}

@Composable
private fun FilterTabs(
    filter: FreezerFilterTab,
    counts: Map<FreezerFilterTab, Int>,
    onFilter: (FreezerFilterTab) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FreezerFilterTab.entries.forEach { tab ->
            val count = counts[tab] ?: 0
            EdgeXChip(
                label = "${stringResource(freezerFilterLabel(tab))} $count",
                selected = tab == filter,
                onClick = { onFilter(tab) },
                modifier = Modifier.testTag(freezerFilterTag(tab)),
            )
        }
    }
}

private fun freezerFilterLabel(filter: FreezerFilterTab): Int =
    when (filter) {
        FreezerFilterTab.InFreezer -> R.string.compose_filter_in_freezer
        FreezerFilterTab.Thawed -> R.string.compose_filter_thawed
        FreezerFilterTab.Frozen -> R.string.compose_app_frozen
        FreezerFilterTab.All -> R.string.compose_filter_all
    }

private fun freezerFilterTag(filter: FreezerFilterTab): String =
    when (filter) {
        FreezerFilterTab.InFreezer -> "freezer_filter_in_freezer"
        FreezerFilterTab.Thawed -> "freezer_filter_thawed"
        FreezerFilterTab.Frozen -> "freezer_filter_frozen"
        FreezerFilterTab.All -> "freezer_filter_all"
    }

@Composable
private fun FreezerAppRow(
    app: FreezerApp,
    busy: Boolean,
    onRowClick: () -> Unit,
    onAddToFreezer: () -> Unit,
    onToggleFreeze: () -> Unit,
    onRemoveFromFreezer: () -> Unit,
) {
    val colors = LocalEdgeXColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onRowClick)
            .padding(start = 16.dp, top = 12.dp, end = 14.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        AppAvatar(app)
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = app.label,
                    color = colors.onSurface,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                StatusBadge(app.status)
            }
            Text(
                text = app.packageName,
                color = colors.onSurfaceDim,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (busy) {
            CircularProgressIndicator(
                modifier = Modifier.size(24.dp),
                color = colors.accent,
                strokeWidth = 2.5.dp,
            )
        } else if (!app.inFreezer) {
            ActionPillButton(
                label = stringResource(R.string.compose_freezer_action_add),
                containerColor = colors.accentSoft,
                contentColor = colors.onAccentSoft,
                onClick = onAddToFreezer,
            )
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (app.isFrozen) {
                    ActionPillButton(
                        label = stringResource(R.string.compose_freezer_action_unfreeze),
                        containerColor = colors.surface2,
                        contentColor = colors.onSurface,
                        onClick = onToggleFreeze,
                    )
                } else {
                    ActionPillButton(
                        label = stringResource(R.string.compose_freezer_action_refreeze_short),
                        containerColor = colors.infoSoft,
                        contentColor = colors.info,
                        onClick = onToggleFreeze,
                    )
                }
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(colors.surface2)
                        .clickable(onClick = onRemoveFromFreezer),
                    contentAlignment = Alignment.Center,
                ) {
                    EdgeXIcon(
                        imageVector = EdgeXIcons.Close,
                        contentDescription = stringResource(R.string.compose_freezer_action_remove),
                        tint = colors.onSurfaceDim,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ActionPillButton(
    label: String,
    containerColor: Color,
    contentColor: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .height(32.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(containerColor)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            color = contentColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

@Composable
private fun StatusBadge(status: FreezerAppStatus) {
    val colors = LocalEdgeXColors.current
    val (labelRes, fg, bg) = when (status) {
        FreezerAppStatus.InFreezerFrozen -> Triple(R.string.compose_app_frozen, colors.info, colors.infoSoft)
        FreezerAppStatus.InFreezerThawed -> Triple(R.string.compose_app_thawed, colors.warn, colors.warnSoft)
        FreezerAppStatus.ExternalDisabled -> Triple(
            R.string.compose_app_external_disabled,
            colors.onSurfaceDim,
            colors.surface2,
        )
        FreezerAppStatus.Normal -> return
    }
    Text(
        text = stringResource(labelRes),
        color = fg,
        fontSize = 10.sp,
        fontWeight = FontWeight.Bold,
        modifier = Modifier
            .padding(start = 6.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 7.dp, vertical = 2.dp),
    )
}

@Composable
private fun FreezerAppActionSheet(
    app: FreezerApp?,
    onDismiss: () -> Unit,
    onUnfreezeAndLaunch: (FreezerApp) -> Unit,
    onUnfreezeTemporarily: (FreezerApp) -> Unit,
    onRefreeze: (FreezerApp) -> Unit,
    onLaunch: (FreezerApp) -> Unit,
    onRemoveFromFreezer: (FreezerApp) -> Unit,
    onAddAndFreeze: (FreezerApp) -> Unit,
    onAddWithoutFreezing: (FreezerApp) -> Unit,
    onEnableExternal: (FreezerApp) -> Unit,
    onOpenAppInfo: (FreezerApp) -> Unit,
) {
    val colors = LocalEdgeXColors.current
    EdgeXBottomSheet(
        open = app != null,
        title = app?.label.orEmpty(),
        onDismissRequest = onDismiss,
    ) {
        if (app == null) return@EdgeXBottomSheet
        val statusRes = when (app.status) {
            FreezerAppStatus.InFreezerFrozen -> R.string.compose_freezer_status_in_frozen
            FreezerAppStatus.InFreezerThawed -> R.string.compose_freezer_status_in_thawed
            FreezerAppStatus.ExternalDisabled -> R.string.compose_freezer_status_external
            FreezerAppStatus.Normal -> R.string.compose_freezer_status_normal
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 6.dp, end = 6.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = stringResource(statusRes),
                color = colors.onSurfaceDim,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            )
            StatusBadge(app.status)
        }
        EdgeXDivider()
        Column(
            modifier = Modifier.padding(top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            when (app.status) {
                FreezerAppStatus.InFreezerFrozen -> {
                    SheetActionRow(
                        icon = EdgeXIcons.LaunchApp,
                        iconBg = colors.accentSoft,
                        iconTint = colors.onAccentSoft,
                        title = stringResource(R.string.compose_freezer_sheet_unfreeze_launch),
                        subtitle = stringResource(R.string.compose_freezer_sheet_unfreeze_launch_desc),
                        onClick = { onUnfreezeAndLaunch(app) },
                    )
                    SheetActionRow(
                        icon = EdgeXIcons.Execute,
                        iconBg = colors.warnSoft,
                        iconTint = colors.warn,
                        title = stringResource(R.string.compose_freezer_sheet_unfreeze_only),
                        subtitle = stringResource(R.string.compose_freezer_sheet_unfreeze_only_desc),
                        onClick = { onUnfreezeTemporarily(app) },
                    )
                    SheetActionRow(
                        icon = EdgeXIcons.Close,
                        iconBg = colors.danger.copy(alpha = 0.14f),
                        iconTint = colors.danger,
                        title = stringResource(R.string.compose_freezer_sheet_remove_unfreeze),
                        subtitle = stringResource(R.string.compose_freezer_sheet_remove_unfreeze_desc),
                        titleColor = colors.danger,
                        onClick = { onRemoveFromFreezer(app) },
                    )
                }
                FreezerAppStatus.InFreezerThawed -> {
                    SheetActionRow(
                        icon = EdgeXIcons.Refreeze,
                        iconBg = colors.infoSoft,
                        iconTint = colors.info,
                        title = stringResource(R.string.compose_freezer_sheet_refreeze),
                        subtitle = stringResource(R.string.compose_freezer_sheet_refreeze_desc),
                        onClick = { onRefreeze(app) },
                    )
                    SheetActionRow(
                        icon = EdgeXIcons.LaunchApp,
                        iconBg = colors.accentSoft,
                        iconTint = colors.onAccentSoft,
                        title = stringResource(R.string.compose_freezer_sheet_launch),
                        subtitle = stringResource(R.string.compose_freezer_sheet_launch_desc),
                        onClick = { onLaunch(app) },
                    )
                    SheetActionRow(
                        icon = EdgeXIcons.Close,
                        iconBg = colors.danger.copy(alpha = 0.14f),
                        iconTint = colors.danger,
                        title = stringResource(R.string.compose_freezer_sheet_remove_only),
                        subtitle = stringResource(R.string.compose_freezer_sheet_remove_only_desc),
                        titleColor = colors.danger,
                        onClick = { onRemoveFromFreezer(app) },
                    )
                }
                FreezerAppStatus.Normal -> {
                    SheetActionRow(
                        icon = EdgeXIcons.Refreeze,
                        iconBg = colors.infoSoft,
                        iconTint = colors.info,
                        title = stringResource(R.string.compose_freezer_sheet_add_freeze),
                        subtitle = stringResource(R.string.compose_freezer_sheet_add_freeze_desc),
                        onClick = { onAddAndFreeze(app) },
                    )
                    SheetActionRow(
                        icon = EdgeXIcons.Plus,
                        iconBg = colors.accentSoft,
                        iconTint = colors.onAccentSoft,
                        title = stringResource(R.string.compose_freezer_sheet_add_only),
                        subtitle = stringResource(R.string.compose_freezer_sheet_add_only_desc),
                        onClick = { onAddWithoutFreezing(app) },
                    )
                    SheetActionRow(
                        icon = EdgeXIcons.LaunchApp,
                        iconBg = colors.surface2,
                        iconTint = colors.onSurface,
                        title = stringResource(R.string.compose_freezer_sheet_launch),
                        subtitle = stringResource(R.string.compose_freezer_sheet_launch_desc),
                        onClick = { onLaunch(app) },
                    )
                }
                FreezerAppStatus.ExternalDisabled -> {
                    SheetActionRow(
                        icon = EdgeXIcons.Plus,
                        iconBg = colors.accentSoft,
                        iconTint = colors.onAccentSoft,
                        title = stringResource(R.string.compose_freezer_action_add),
                        subtitle = stringResource(R.string.compose_freezer_sheet_add_existing_disabled_desc),
                        onClick = { onAddAndFreeze(app) },
                    )
                    SheetActionRow(
                        icon = EdgeXIcons.Execute,
                        iconBg = colors.warnSoft,
                        iconTint = colors.warn,
                        title = stringResource(R.string.compose_freezer_sheet_enable_only),
                        subtitle = stringResource(R.string.compose_freezer_sheet_enable_only_desc),
                        onClick = { onEnableExternal(app) },
                    )
                }
            }
            SheetActionRow(
                icon = EdgeXIcons.Info,
                iconBg = colors.surface2,
                iconTint = colors.onSurfaceDim,
                title = stringResource(R.string.compose_freezer_sheet_app_info),
                subtitle = app.packageName,
                onClick = { onOpenAppInfo(app) },
            )
        }
    }
}

@Composable
private fun SheetActionRow(
    @DrawableRes icon: Int,
    iconBg: Color,
    iconTint: Color,
    title: String,
    subtitle: String,
    titleColor: Color = LocalEdgeXColors.current.onSurface,
    onClick: () -> Unit,
) {
    val colors = LocalEdgeXColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(iconBg),
            contentAlignment = Alignment.Center,
        ) {
            EdgeXIcon(
                imageVector = icon,
                contentDescription = null,
                tint = iconTint,
                modifier = Modifier.size(19.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                color = titleColor,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                color = colors.onSurfaceDim,
                fontSize = 12.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun AppAvatar(app: FreezerApp) {
    val bitmap = remember(app.packageName, app.icon) {
        runCatching { app.icon?.toBitmap(width = 96, height = 96)?.asImageBitmap() }.getOrNull()
    }
    val grayscaleFilter = remember {
        ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = app.label,
            colorFilter = if (app.isFrozen) grayscaleFilter else null,
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(EdgeXRadius.sm))
                .alpha(if (app.isFrozen) 0.72f else 1f),
        )
        return
    }

    val colors = avatarColors(app.packageName)
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(EdgeXRadius.sm))
            .background(colors.first)
            .alpha(if (app.isFrozen) 0.72f else 1f),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = app.avatar,
            color = colors.second,
            fontWeight = FontWeight.Bold,
            fontSize = 17.sp,
        )
    }
}

@Composable
private fun EmptyFreezerRow() {
    val colors = LocalEdgeXColors.current
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            stringResource(R.string.compose_no_matching_apps),
            color = colors.onSurfaceDim,
            fontWeight = FontWeight.Medium,
        )
    }
}

private suspend fun Context.loadFreezerApps(freezerPackages: Set<String>): List<FreezerApp> =
    withContext(Dispatchers.IO) {
        val pm = packageManager
        val flags = PackageManager.ApplicationInfoFlags.of(PackageManager.MATCH_DISABLED_COMPONENTS.toLong())
        pm.getInstalledApplications(flags)
            .filter { it.packageName != packageName }
            .map { info ->
                FreezerApp(
                    packageName = info.packageName,
                    label = runCatching { info.loadLabel(pm).toString() }.getOrDefault(info.packageName),
                    inFreezer = info.packageName in freezerPackages,
                    isFrozen = !info.enabled,
                    icon = runCatching { info.loadIcon(pm) }.getOrNull(),
                )
            }
            .sortedWith(
                compareBy<FreezerApp> { FreezerAppPolicy.sortRank(it.status) }
                    .thenBy { it.label.lowercase(Locale.getDefault()) },
            )
    }

private fun Context.updateFreezerList(packageName: String, inFreezer: Boolean) {
    val current = FreezerAppPolicy.parseFreezerPackages(
        configPrefs().getString(AppConfig.FREEZER_APP_LIST, ""),
    )
    val updated = FreezerAppPolicy.updateFreezerPackages(
        current = current,
        packageName = packageName,
        inFreezer = inFreezer,
    )
    putConfig(AppConfig.FREEZER_APP_LIST, updated.joinToString(","))
}

private fun runRootCommand(command: String): Boolean =
    runCatching {
        Shell.cmd(command).exec().isSuccess
    }.getOrDefault(false)

private fun avatarColors(seed: String): Pair<Color, Color> {
    val palette = listOf(
        Color(0xFFFF8A00),
        Color(0xFF3A92B8),
        Color(0xFFE86D58),
        Color(0xFF37A04B),
        Color(0xFF7A6241),
        Color(0xFF23AAA5),
        Color(0xFF6977D9),
    )
    return palette[seed.hashCode().absoluteValue % palette.size] to Color.White
}
