package com.fan.edgex.ui.compose.screens

import android.content.Context
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.widget.ImageView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.fan.edgex.R
import com.fan.edgex.config.ActionEntryPoint
import com.fan.edgex.config.ActionPickerScope
import com.fan.edgex.config.AppConfig
import com.fan.edgex.config.MultiActionStore
import com.fan.edgex.config.ThemeColorResolver
import com.fan.edgex.config.configPrefs
import com.fan.edgex.config.getConfigBool
import com.fan.edgex.config.getConfigString
import com.fan.edgex.config.putConfig
import com.fan.edgex.config.putConfigsSync
import com.fan.edgex.ui.ActionSelectionActivity
import com.fan.edgex.ui.MultiActionIconUtils
import com.fan.edgex.ui.compose.components.ActionSelectionItem
import com.fan.edgex.ui.compose.components.ActionSelectionSheet
import com.fan.edgex.ui.compose.components.EdgeXDivider
import com.fan.edgex.ui.compose.components.EdgeXIcon
import com.fan.edgex.ui.compose.components.EdgeXIconBox
import com.fan.edgex.ui.compose.components.EdgeXIcons
import com.fan.edgex.ui.compose.components.EdgeXListGroup
import com.fan.edgex.ui.compose.components.EdgeXSegmentedControl
import com.fan.edgex.ui.compose.components.EdgeXSwitchRow
import com.fan.edgex.ui.compose.components.EdgeXTopBar
import com.fan.edgex.ui.compose.components.PhoneFrame
import com.fan.edgex.ui.compose.components.PreviewSectionHeader
import com.fan.edgex.ui.compose.components.SecondaryActionDispatcher
import com.fan.edgex.ui.compose.components.SecondaryType
import com.fan.edgex.ui.compose.theme.EdgeXRadius
import androidx.compose.ui.graphics.Color
import com.fan.edgex.ui.compose.theme.LocalEdgeXColors

private enum class SideBarSide(
    val id: String,
    val labelRes: Int,
    val icon: Int,
    val colorKey: String,
    val showActionNameKey: String,
) {
    Left(
        "left",
        R.string.compose_edge_left_short,
        EdgeXIcons.SideBarLeft,
        AppConfig.SIDE_BAR_LEFT_COLOR,
        AppConfig.SIDE_BAR_LEFT_SHOW_ACTION_NAME,
    ),
    Right(
        "right",
        R.string.compose_edge_right_short,
        EdgeXIcons.SideBarRight,
        AppConfig.SIDE_BAR_RIGHT_COLOR,
        AppConfig.SIDE_BAR_RIGHT_SHOW_ACTION_NAME,
    ),
}

private data class SideBarColorUi(val followsTheme: Boolean, val customColor: Color)

private data class PanelSlotUi(
    val key: String,
    val titleKey: String,
    val title: String,
    val action: String,
    val label: String,
    val icon: Int,
    val appIcon: Drawable?,
)

private const val PHONE_FRAME_WIDTH_DP = 176f
private const val PHONE_FRAME_HEIGHT_DP = 320f

@Composable
fun CustomPanelScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val colors = LocalEdgeXColors.current
    var refreshTick by remember { mutableStateOf(0) }
    val slots = remember(refreshTick) { context.loadCustomPanelSlots() }
    var selectedSlot by remember { mutableStateOf<PanelSlotUi?>(null) }
    var secondarySheet by remember { mutableStateOf<SecondaryType?>(null) }
    var followThemeColor by remember {
        mutableStateOf(context.getConfigString(AppConfig.CUSTOM_PANEL_COLOR).isBlank())
    }
    var customColor by remember {
        mutableStateOf(context.getConfiguredColor(AppConfig.CUSTOM_PANEL_COLOR, colors.accent))
    }
    var showActionName by remember {
        mutableStateOf(
            context.getConfigBool(
                AppConfig.CUSTOM_PANEL_SHOW_ACTION_NAME,
                AppConfig.CUSTOM_PANEL_SHOW_ACTION_NAME_DEFAULT,
            ),
        )
    }
    val previewColor = if (followThemeColor) colors.accent else customColor

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                context.syncPanelSlotTitles(context.customPanelSlotSpecs())
                refreshTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        EdgeXTopBar(title = stringResource(R.string.menu_custom_panel), onBack = onBack)
        PreviewSectionHeader(
            title = stringResource(R.string.compose_panel_preview),
            subtitle = stringResource(R.string.compose_custom_panel_subtitle),
        )
        CustomPanelPreview(
            slots = slots,
            backgroundColor = previewColor,
            showActionName = showActionName,
            onSlotClick = { slot -> selectedSlot = slot },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        PanelSettingsCard(
            configKey = AppConfig.CUSTOM_PANEL_COLOR,
            customColorTitle = stringResource(R.string.compose_custom_panel_color),
            followThemeColor = followThemeColor,
            customColor = customColor,
            onFollowThemeColorChange = { follow ->
                followThemeColor = follow
                if (follow) {
                    context.putConfigsSync(AppConfig.CUSTOM_PANEL_COLOR to "")
                } else {
                    customColor = colors.accent
                    context.putConfigsSync(AppConfig.CUSTOM_PANEL_COLOR to colors.accent.toArgbHex())
                }
            },
            onCustomColorChange = { color ->
                customColor = color
                followThemeColor = false
                context.putConfigsSync(AppConfig.CUSTOM_PANEL_COLOR to color.toArgbHex())
            },
            showActionName = showActionName,
            onShowActionNameChange = { enabled ->
                showActionName = enabled
                context.putConfigsSync(AppConfig.CUSTOM_PANEL_SHOW_ACTION_NAME to enabled.toString())
            },
            testTagPrefix = "custom_panel",
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        )
        Spacer(modifier = Modifier.height(28.dp))
    }

    val panelScope = remember { ActionPickerScope(ActionEntryPoint.CUSTOM_PANEL_SLOT) }
    ActionSelectionSheet(
        open = selectedSlot != null && secondarySheet == null,
        title = selectedSlot?.title.orEmpty(),
        scope = panelScope,
        onDismiss = { selectedSlot = null },
        onSelect = { action ->
            val slot = selectedSlot ?: return@ActionSelectionSheet
            if (action.needsSecondary) {
                secondarySheet = SecondaryType.fromCode(action.code)
            } else {
                context.handlePanelAction(slot.key, slot.title, action)
                selectedSlot = null
                refreshTick++
            }
        },
    )

    val activeSlot = selectedSlot
    val activeSecondary = secondarySheet
    if (activeSlot != null && activeSecondary != null) {
        SecondaryActionDispatcher(
            type = activeSecondary,
            prefKey = activeSlot.key,
            title = activeSlot.title,
            scope = panelScope,
            onDismiss = { secondarySheet = null },
            onSaved = {
                secondarySheet = null
                selectedSlot = null
                refreshTick++
            },
        )
    }
}

@Composable
fun SideBarScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val colors = LocalEdgeXColors.current
    var side by remember { mutableStateOf(SideBarSide.Left) }
    var refreshTick by remember { mutableStateOf(0) }
    val slots = remember(side, refreshTick) { context.loadSideBarSlots(side) }
    var selectedSlot by remember { mutableStateOf<PanelSlotUi?>(null) }
    var secondarySheet by remember { mutableStateOf<SecondaryType?>(null) }
    var colorStates by remember {
        mutableStateOf(
            SideBarSide.entries.associateWith { entry ->
                SideBarColorUi(
                    followsTheme = context.getConfigString(entry.colorKey).isBlank(),
                    customColor = context.getConfiguredColor(entry.colorKey, colors.accent),
                )
            },
        )
    }
    var showActionNameStates by remember {
        mutableStateOf(
            SideBarSide.entries.associateWith { entry ->
                context.getConfigBool(entry.showActionNameKey, AppConfig.SIDE_BAR_SHOW_ACTION_NAME_DEFAULT)
            },
        )
    }
    val colorState = colorStates.getValue(side)
    val showActionName = showActionNameStates.getValue(side)
    val previewColor = if (colorState.followsTheme) colors.accent else colorState.customColor
    val sideLabels = mapOf(
        SideBarSide.Left to stringResource(SideBarSide.Left.labelRes),
        SideBarSide.Right to stringResource(SideBarSide.Right.labelRes),
    )
    val sideBarScope = remember { ActionPickerScope(ActionEntryPoint.SIDE_BAR_SLOT) }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                context.syncPanelSlotTitles(context.sideBarSlotSpecs(side))
                refreshTick++
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        EdgeXTopBar(title = stringResource(R.string.menu_side_bar), onBack = onBack)
        EdgeXSegmentedControl(
            options = SideBarSide.entries,
            selected = side,
            label = { sideLabels.getValue(it) },
            onSelected = { side = it },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
        )
        PreviewSectionHeader(
            title = stringResource(R.string.compose_panel_preview),
            subtitle = stringResource(R.string.compose_side_bar_subtitle),
        )
        SideBarPreview(
            side = side,
            slots = slots,
            backgroundColor = previewColor,
            showActionName = showActionName,
            onSlotClick = { slot -> selectedSlot = slot },
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
        )
        PanelSettingsCard(
            configKey = side.colorKey,
            customColorTitle = stringResource(R.string.compose_side_bar_color),
            followThemeColor = colorState.followsTheme,
            customColor = colorState.customColor,
            onFollowThemeColorChange = { follow ->
                val nextColor = if (follow) colorState.customColor else colors.accent
                colorStates = colorStates + (side to SideBarColorUi(follow, nextColor))
                if (follow) {
                    context.putConfigsSync(side.colorKey to "")
                } else {
                    context.putConfigsSync(side.colorKey to colors.accent.toArgbHex())
                }
            },
            onCustomColorChange = { color ->
                colorStates = colorStates + (side to SideBarColorUi(false, color))
                context.putConfigsSync(side.colorKey to color.toArgbHex())
            },
            showActionName = showActionName,
            onShowActionNameChange = { enabled ->
                showActionNameStates = showActionNameStates + (side to enabled)
                context.putConfigsSync(side.showActionNameKey to enabled.toString())
            },
            testTagPrefix = "side_bar_${side.id}",
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
        )
        Spacer(modifier = Modifier.height(28.dp))
    }

    ActionSelectionSheet(
        open = selectedSlot != null && secondarySheet == null,
        title = selectedSlot?.title.orEmpty(),
        scope = sideBarScope,
        onDismiss = { selectedSlot = null },
        onSelect = { action ->
            val slot = selectedSlot ?: return@ActionSelectionSheet
            if (action.needsSecondary) {
                secondarySheet = SecondaryType.fromCode(action.code)
            } else {
                context.handlePanelAction(slot.key, slot.title, action)
                selectedSlot = null
                refreshTick++
            }
        },
    )

    val activeSlot = selectedSlot
    val activeSecondary = secondarySheet
    if (activeSlot != null && activeSecondary != null) {
        SecondaryActionDispatcher(
            type = activeSecondary,
            prefKey = activeSlot.key,
            title = activeSlot.title,
            scope = sideBarScope,
            onDismiss = { secondarySheet = null },
            onSaved = {
                secondarySheet = null
                selectedSlot = null
                refreshTick++
            },
        )
    }
}

@Composable
private fun PanelSettingsCard(
    configKey: String,
    customColorTitle: String,
    followThemeColor: Boolean,
    customColor: Color,
    onFollowThemeColorChange: (Boolean) -> Unit,
    onCustomColorChange: (Color) -> Unit,
    showActionName: Boolean,
    onShowActionNameChange: (Boolean) -> Unit,
    testTagPrefix: String,
    modifier: Modifier = Modifier,
) {
    EdgeXListGroup(modifier = modifier.testTag("${testTagPrefix}_color_settings")) {
        EdgeXSwitchRow(
            title = stringResource(R.string.compose_panel_show_action_name),
            subtitle = stringResource(R.string.compose_panel_show_action_name_subtitle),
            icon = EdgeXIcons.Title,
            checked = showActionName,
            onCheckedChange = onShowActionNameChange,
            modifier = Modifier.testTag("${testTagPrefix}_show_action_name_setting"),
        )
        EdgeXDivider()
        ThemeColorSettingRow(
            configKey = configKey,
            customColorTitle = customColorTitle,
            followThemeColor = followThemeColor,
            customColor = customColor,
            onFollowThemeColorChange = onFollowThemeColorChange,
            onCustomColorChange = onCustomColorChange,
            testTagPrefix = testTagPrefix,
        )
    }
}

@Composable
private fun CustomPanelPreview(
    slots: List<PanelSlotUi>,
    backgroundColor: Color,
    showActionName: Boolean,
    onSlotClick: (PanelSlotUi) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val phoneWidth = minOf(maxWidth, 320.dp)
        val phoneHeight = phoneWidth * (PHONE_FRAME_HEIGHT_DP / PHONE_FRAME_WIDTH_DP)
        val scale = phoneWidth / PHONE_FRAME_WIDTH_DP.dp
        PhoneFrame(width = phoneWidth, height = phoneHeight) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(
                        top = 24.dp * scale,
                        bottom = 8.dp * scale,
                        start = 8.dp * scale,
                        end = 8.dp * scale,
                    ),
                verticalArrangement = Arrangement.Center,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp * scale))
                        .background(backgroundColor)
                        .padding(8.dp * scale),
                    verticalArrangement = Arrangement.spacedBy(6.dp * scale),
                ) {
                    repeat(AppConfig.CUSTOM_PANEL_ROWS) { row ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp * scale),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            repeat(AppConfig.CUSTOM_PANEL_COLUMNS) { column ->
                                val slot = slots[row * AppConfig.CUSTOM_PANEL_COLUMNS + column]
                                PreviewSlot(
                                    slot = slot,
                                    onClick = { onSlotClick(slot) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .aspectRatio(1f),
                                    showActionName = showActionName,
                                    useOverlayStyle = true,
                                    labelTestTag = "custom_panel_slot_label_${row}_${column}",
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SideBarPreview(
    side: SideBarSide,
    slots: List<PanelSlotUi>,
    backgroundColor: Color,
    showActionName: Boolean,
    onSlotClick: (PanelSlotUi) -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier = modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val phoneWidth = minOf(maxWidth, 320.dp)
        val phoneHeight = phoneWidth * (PHONE_FRAME_HEIGHT_DP / PHONE_FRAME_WIDTH_DP)
        val scale = phoneWidth / PHONE_FRAME_WIDTH_DP.dp
        val barWidth = (if (showActionName) 52.dp else 48.dp) * scale
        PhoneFrame(width = phoneWidth, height = phoneHeight) {
            Box(modifier = Modifier.fillMaxSize().padding(6.dp * scale)) {
                Column(
                    modifier = Modifier
                        .align(if (side == SideBarSide.Left) Alignment.CenterStart else Alignment.CenterEnd)
                        .width(barWidth)
                        .clip(RoundedCornerShape(10.dp * scale))
                        .background(backgroundColor)
                        .padding(4.dp * scale),
                    verticalArrangement = Arrangement.spacedBy(4.dp * scale),
                ) {
                    slots.forEachIndexed { index, slot ->
                        PreviewSlot(
                            slot = slot,
                            onClick = { onSlotClick(slot) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(38.dp * scale),
                            compact = true,
                            showActionName = showActionName,
                            useOverlayStyle = true,
                            labelTestTag = "side_bar_${side.id}_slot_label_$index",
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewSlot(
    slot: PanelSlotUi,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    showActionName: Boolean = !compact,
    useOverlayStyle: Boolean = false,
    labelTestTag: String? = null,
) {
    val colors = LocalEdgeXColors.current
    val configured = AppConfig.isActiveActionValue(slot.action)
    val background = when {
        useOverlayStyle -> Color.Transparent
        configured -> colors.accentSoft
        else -> colors.surface1
    }
    val borderModifier = if (useOverlayStyle) {
        Modifier
    } else {
        Modifier.border(
            1.dp,
            if (configured) colors.accent else colors.outline,
            RoundedCornerShape(EdgeXRadius.sm),
        )
    }
    val contentPadding = when {
        compact && showActionName -> Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
        compact -> Modifier.padding(6.dp)
        useOverlayStyle -> Modifier.padding(5.dp)
        else -> Modifier.padding(8.dp)
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(EdgeXRadius.sm))
            .background(background)
            .then(borderModifier)
            .clickable(onClick = onClick)
            .then(contentPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        PanelSlotIcon(
            slot = slot,
            configured = configured,
            useOverlayStyle = useOverlayStyle,
            large = !showActionName,
        )
        if (showActionName) {
            Text(
                text = slot.label,
                color = if (useOverlayStyle) {
                    Color.White.copy(alpha = if (configured) 0.9f else 0.62f)
                } else if (configured) {
                    colors.onAccentSoft
                } else {
                    colors.onSurfaceDim
                },
                fontWeight = FontWeight.SemiBold,
                fontSize = if (compact) 10.sp else 11.sp,
                maxLines = if (compact) 1 else 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .then(if (labelTestTag != null) Modifier.testTag(labelTestTag) else Modifier)
                    .padding(top = if (compact) 2.dp else if (useOverlayStyle) 3.dp else 6.dp),
            )
        }
    }
}

@Composable
private fun PanelSlotIcon(
    slot: PanelSlotUi,
    configured: Boolean,
    useOverlayStyle: Boolean,
    large: Boolean = false,
) {
    val colors = LocalEdgeXColors.current
    val iconBoxSize = when {
        useOverlayStyle && large -> 28.dp
        useOverlayStyle -> 24.dp
        else -> 34.dp
    }
    val appIconSize = when {
        useOverlayStyle && large -> 26.dp
        useOverlayStyle -> 22.dp
        else -> 28.dp
    }
    val vectorIconSize = if (useOverlayStyle && large) 24.dp else 20.dp
    Box(modifier = Modifier.size(iconBoxSize), contentAlignment = Alignment.Center) {
        if (slot.appIcon != null) {
            AndroidView(
                factory = { context ->
                    ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_INSIDE }
                },
                update = { imageView ->
                    val drawable = slot.appIcon.constantState?.newDrawable()?.mutate() ?: slot.appIcon
                    imageView.setImageDrawable(drawable)
                },
                modifier = Modifier.size(appIconSize),
            )
        } else if (configured) {
            EdgeXIcon(
                slot.icon,
                contentDescription = null,
                tint = if (useOverlayStyle) Color.White.copy(alpha = 0.9f) else colors.accent,
                modifier = Modifier.size(vectorIconSize),
            )
        } else if (useOverlayStyle) {
            EdgeXIcon(
                EdgeXIcons.Plus,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.62f),
                modifier = Modifier.size(vectorIconSize),
            )
        } else {
            EdgeXIconBox(
                imageVector = EdgeXIcons.Plus,
                contentDescription = null,
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape),
                background = colors.surface2,
                tint = colors.onSurfaceDim,
            )
        }
    }
}

private fun Context.loadCustomPanelSlots(): List<PanelSlotUi> =
    customPanelSlotSpecs().map { spec -> loadPanelSlot(spec) }

private fun Context.getConfiguredColor(configKey: String, themeColor: Color): Color =
    getConfigString(configKey)
        .takeIf { it.isNotBlank() }
        ?.let(ThemeColorResolver::parseColorOrNull)
        ?.let(::Color)
        ?: themeColor

private fun Context.loadSideBarSlots(side: SideBarSide): List<PanelSlotUi> =
    sideBarSlotSpecs(side).map { spec -> loadPanelSlot(spec) }

private fun Context.customPanelSlotSpecs(): List<Triple<String, String, String>> =
    (0 until AppConfig.CUSTOM_PANEL_ROWS).flatMap { row ->
        (0 until AppConfig.CUSTOM_PANEL_COLUMNS).map { column ->
            Triple(
                AppConfig.customPanelSlot(row, column),
                AppConfig.customPanelSlotTitle(row, column),
                getString(R.string.compose_panel_cell_title, row + 1, column + 1),
            )
        }
    }

private fun Context.sideBarSlotSpecs(side: SideBarSide): List<Triple<String, String, String>> =
    (0 until AppConfig.SIDE_BAR_SLOTS).map { index ->
        Triple(
            AppConfig.sideBarSlot(side.id, index),
            AppConfig.sideBarSlotTitle(side.id, index),
            getString(R.string.panel_slot_title, index + 1),
        )
    }

private fun Context.loadPanelSlot(spec: Triple<String, String, String>): PanelSlotUi {
    val action = getConfigString(spec.first, "none")
    val savedLabel = getConfigString("${spec.first}_label", getString(R.string.action_none))
    val label = displayPanelTitleForAction(action, savedLabel)
    val appIcon = loadPanelAppIcon(action)
    return PanelSlotUi(
        key = spec.first,
        titleKey = spec.second,
        title = spec.third,
        action = action,
        label = label,
        icon = ActionSelectionActivity.actionIconRes(action),
        appIcon = appIcon,
    )
}

private fun Context.syncPanelSlotTitles(specs: List<Triple<String, String, String>>) {
    val entries = specs.map { spec ->
        val action = getConfigString(spec.first, "none")
        val label = getConfigString("${spec.first}_label", getString(R.string.action_none))
        spec.second to displayPanelTitleForAction(action, label)
    }.toTypedArray()
    putConfigsSync(*entries)
}

private fun Context.handlePanelAction(prefKey: String, title: String, action: ActionSelectionItem) {
    putConfig(prefKey, action.code)
    putConfig("${prefKey}_label", getString(action.labelRes))
    val titleKey = prefKey + "_title"
    putConfig(titleKey, displayPanelTitleForAction(action.code, getString(action.labelRes)))
}

private fun Context.loadPanelAppIcon(action: String): Drawable? {
    MultiActionStore.extractId(action)?.let { id ->
        val iconRef = MultiActionStore.get(configPrefs(), id)?.iconRef.orEmpty()
        if (iconRef.isNotEmpty()) {
            return MultiActionIconUtils.resolveDrawable(this, iconRef)?.foregroundOrSelf()
        }
        return null
    }
    val packageName = when {
        action.startsWith("launch_app:") -> action.removePrefix("launch_app:")
        action.startsWith("app_shortcut:") -> action.removePrefix("app_shortcut:").substringBefore(":")
        else -> return null
    }
    return runCatching { packageManager.getApplicationIcon(packageName).foregroundOrSelf() }.getOrNull()
}

private fun Context.displayPanelTitleForAction(action: String, savedLabel: String): String {
    if (action.isBlank() || action == "none") return getString(R.string.action_none)
    return when {
        action.startsWith("launch_app:") -> appLabel(action.removePrefix("launch_app:"))
            ?: stripKnownPrefix(savedLabel, "App:", "App: ", "应用：", "应用:", "应用: ")
                .ifBlank { getString(R.string.action_launch_app) }
        action.startsWith("app_shortcut:") -> stripKnownPrefix(
            savedLabel,
            "Shortcut:",
            "Shortcut: ",
            "快捷方式:",
            "快捷方式: ",
            "快捷方式：",
        ).ifBlank {
            val packageName = action.removePrefix("app_shortcut:").substringBefore(":")
            appLabel(packageName) ?: getString(R.string.action_app_shortcut)
        }
        action.startsWith("shell:") -> shellCommandTitle(action, savedLabel)
        else -> {
            val resolved = ActionSelectionActivity.resolveActionLabel(this, action, savedLabel)
            resolved.ifBlank { action }
        }
    }
}

private fun Context.appLabel(packageName: String): String? = runCatching {
    val appInfo = packageManager.getApplicationInfo(packageName, 0)
    appInfo.loadLabel(packageManager).toString()
}.getOrNull()

private fun Context.shellCommandTitle(action: String, savedLabel: String): String {
    val command = action.removePrefix("shell:").split(":", limit = 2).getOrNull(1).orEmpty().trim()
    val saved = savedLabel.trim()
    return when {
        saved.isNotBlank() &&
            saved != getString(R.string.action_shell_command) &&
            saved != "Shell" &&
            saved != "Shell Command" &&
            saved != "Shell 命令" -> saved
        command.isNotBlank() -> command
        else -> getString(R.string.action_shell_command)
    }
}

private fun stripKnownPrefix(value: String, vararg prefixes: String): String {
    val trimmed = value.trim()
    val match = prefixes.firstOrNull { trimmed.startsWith(it) } ?: return trimmed
    return trimmed.removePrefix(match).trim()
}

private fun Drawable.foregroundOrSelf(): Drawable =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && this is AdaptiveIconDrawable) {
        foreground?.mutate() ?: mutate()
    } else {
        mutate()
    }
