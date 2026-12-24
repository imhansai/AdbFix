package biz.sixone.adbfix.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.RadioButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import biz.sixone.adbfix.AdbFix
import biz.sixone.adbfix.EnvironmentInfo
import biz.sixone.adbfix.R

@Composable
fun MainScreen(viewModel: MainViewModel = viewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val environment by viewModel.environment.collectAsStateWithLifecycle()
    val appearance by viewModel.appearance.collectAsStateWithLifecycle()
    MainContent(
        state = state,
        environment = environment,
        appearance = appearance,
        onAppearanceChange = viewModel::setAppearance,
        onApply = viewModel::apply,
    )
}

/**
 * 适配 1920×720 车机横屏的 Material 3 双栏布局：左侧状态 + 环境，右侧单列配置清单。
 * 顶部通过 safeDrawing 并至少预留 48dp，避免被车机状态栏/挖孔遮挡。
 */
@Composable
fun MainContent(
    state: MainUiState,
    environment: EnvironmentInfo?,
    appearance: AppearanceMode,
    onAppearanceChange: (AppearanceMode) -> Unit,
    onApply: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val runningState = state as? MainUiState.Running
    val result = (state as? MainUiState.Finished)?.result
    val liveResults: List<AdbFix.PropertyResult?> = result?.results ?: runningState?.results.orEmpty()
    val activeIndex = runningState?.activeIndex
    val verifying = runningState?.verifying == true
    val portChecked = runningState?.portChecked == true
    val activeReadback = runningState?.activeReadback
    val checks: Map<String, AdbFix.PropCheck> =
        result?.verification?.checks?.associateBy { it.property.name } ?: runningState?.checks.orEmpty()
    var showAppearanceDialog by rememberSaveable { mutableStateOf(false) }
    val insets = WindowInsets.safeDrawing.union(WindowInsets(top = 48.dp))

    Box(modifier.fillMaxSize().background(scheme.surface)) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(insets)
                .padding(start = 36.dp, end = 36.dp, bottom = 20.dp),
        ) {
            TopBar(
                timestamp = result?.timestamp,
                onAppearanceClick = { showAppearanceDialog = true },
            )
            Spacer(Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth().weight(1f),
                horizontalArrangement = Arrangement.spacedBy(22.dp),
            ) {
                StatusPane(
                    result = result,
                    verifying = verifying,
                    portChecked = portChecked,
                    activeReadback = activeReadback,
                    environment = environment,
                    onApply = onApply,
                    modifier = Modifier.width(600.dp).fillMaxHeight(),
                )
                ConfigPane(
                    result = result,
                    results = liveResults,
                    activeIndex = activeIndex,
                    verifying = verifying,
                    activeReadback = activeReadback,
                    checks = checks,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }
        }
    }

    if (showAppearanceDialog) {
        AppearanceDialog(
            current = appearance,
            onSelect = onAppearanceChange,
            onDismiss = { showAppearanceDialog = false },
        )
    }
}

@Composable
private fun TopBar(timestamp: String?, onAppearanceClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().height(56.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(scheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                painter = painterResource(R.drawable.ic_brand_glyph),
                contentDescription = null,
                colorFilter = ColorFilter.tint(scheme.onPrimary),
                modifier = Modifier.requiredSize(30.dp),
            )
        }
        Spacer(Modifier.width(14.dp))
        Text(
            text = stringResource(R.string.app_name),
            fontSize = 32.sp,
            fontWeight = FontWeight.Bold,
            color = scheme.onSurface,
        )
        Spacer(Modifier.weight(1f))
        if (timestamp != null) {
            Icon(
                imageVector = Icons.Outlined.Schedule,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = stringResource(R.string.last_run_label, timestamp.substringAfterLast(' ')),
                fontSize = 19.sp,
                fontWeight = FontWeight.Medium,
                color = scheme.onSurfaceVariant,
            )
            Spacer(Modifier.width(14.dp))
        }
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(scheme.surfaceContainerHigh)
                .clickable(onClick = onAppearanceClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.Palette,
                contentDescription = stringResource(R.string.appearance_button),
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

// 左侧：端口状态、立即执行与环境诊断

private data class EnvRowData(
    val icon: ImageVector,
    val label: String,
    val value: String,
    val valueColor: Color,
)

@Composable
private fun StatusPane(
    result: AdbFix.Result?,
    verifying: Boolean,
    portChecked: Boolean,
    activeReadback: String?,
    environment: EnvironmentInfo?,
    onApply: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val verifyColor = verifyAccent()
    val verification = result?.verification
    val running = result == null
    val listening = verification?.listening == true
    val succeeded = result?.succeeded == true
    val titleColor = when {
        running && verifying -> verifyColor
        running -> scheme.primary
        succeeded -> scheme.primary
        listening -> scheme.tertiary
        else -> scheme.error
    }
    val headline = when {
        running && verifying -> stringResource(R.string.hero_state_verifying)
        running -> stringResource(R.string.hero_state_running)
        succeeded -> stringResource(R.string.hero_state_listening)
        listening -> stringResource(R.string.hero_state_partial)
        else -> stringResource(R.string.hero_state_not_listening)
    }
    val readbackStep = activeReadback?.let { name ->
        AdbFix.VERIFIED_PROPERTIES.indexOfFirst { it.name == name }.takeIf { it >= 0 }
    }
    val description = when {
        running && verifying && !portChecked -> stringResource(R.string.hero_desc_verifying_port)
        running && verifying && readbackStep != null ->
            stringResource(R.string.hero_desc_verifying_readback, readbackStep + 2, activeReadback.orEmpty())
        running && verifying -> stringResource(R.string.hero_desc_verifying_readback_generic)
        running -> stringResource(R.string.hero_desc_running)
        succeeded -> stringResource(R.string.hero_desc_success)
        listening -> stringResource(R.string.hero_desc_partial)
        result!!.commandsSucceeded -> stringResource(R.string.hero_desc_not_listening_cmds_ok)
        else -> stringResource(R.string.hero_desc_not_listening_cmds_failed)
    }

    val warn = environment != null && (environment.isPermissive == false || environment.isDebuggable == false)
    val allOk = environment?.isPermissive == true && environment?.isDebuggable == true
    val stateText = when {
        environment == null -> stringResource(R.string.diag_state_loading)
        warn -> stringResource(R.string.diag_state_warn)
        allOk -> stringResource(R.string.diag_state_ok)
        else -> stringResource(R.string.diag_state_unknown)
    }
    val stateContainer = when {
        warn -> scheme.errorContainer
        allOk -> scheme.primaryContainer
        else -> scheme.surfaceContainerHigh
    }
    val stateContent = when {
        warn -> scheme.onErrorContainer
        allOk -> scheme.onPrimaryContainer
        else -> scheme.onSurfaceVariant
    }
    val note = when {
        environment == null -> null
        warn -> stringResource(R.string.diagnostics_warning) to scheme.error
        environment.isPermissive == null -> stringResource(R.string.diagnostics_unreadable) to scheme.onSurfaceVariant
        else -> null
    }
    val unknown = stringResource(R.string.diag_unknown)
    val placeholder = stringResource(R.string.value_placeholder)
    val envRows = listOf(
        EnvRowData(
            icon = Icons.Outlined.Security,
            label = stringResource(R.string.diag_selinux),
            value = when {
                environment == null -> placeholder
                else -> environment.selinuxMode.ifEmpty { stringResource(R.string.diag_unknown_restricted) }
            },
            valueColor = when (environment?.isPermissive) {
                true -> scheme.primary
                false -> scheme.error
                null -> scheme.onSurfaceVariant
            },
        ),
        EnvRowData(
            icon = Icons.Outlined.BugReport,
            label = stringResource(R.string.diag_debuggable),
            value = environment?.debugBuild?.ifEmpty { unknown } ?: placeholder,
            valueColor = when (environment?.isDebuggable) {
                true -> scheme.primary
                false -> scheme.error
                null -> scheme.onSurfaceVariant
            },
        ),
        EnvRowData(
            icon = Icons.Outlined.Build,
            label = stringResource(R.string.diag_build_type),
            value = environment?.buildType?.ifEmpty { unknown } ?: placeholder,
            valueColor = if (environment == null) scheme.onSurfaceVariant else scheme.onSurface,
        ),
        EnvRowData(
            icon = Icons.Outlined.Android,
            label = stringResource(R.string.diag_android),
            value = environment?.androidRelease?.ifEmpty { unknown } ?: placeholder,
            valueColor = if (environment == null) scheme.onSurfaceVariant else scheme.onSurface,
        ),
    )

    Surface(modifier = modifier, shape = RoundedCornerShape(28.dp), color = scheme.surfaceContainerLow) {
        Column(modifier = Modifier.fillMaxSize().padding(horizontal = 28.dp, vertical = 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = headline,
                    fontSize = 78.sp,
                    lineHeight = 84.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-1).sp,
                    color = titleColor,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(12.dp))
                Button(
                    onClick = onApply,
                    enabled = !running,
                    modifier = Modifier.height(64.dp),
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 22.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = scheme.primary,
                        contentColor = scheme.onPrimary,
                        disabledContainerColor = scheme.onSurface.copy(alpha = 0.12f),
                        disabledContentColor = scheme.onSurface.copy(alpha = 0.5f),
                    ),
                ) {
                    if (running) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.5.dp,
                            color = LocalContentColor.current,
                        )
                    } else {
                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(if (running) R.string.action_running else R.string.action_apply),
                        fontSize = 21.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = description,
                fontSize = 20.sp,
                lineHeight = 28.sp,
                color = scheme.onSurfaceVariant,
            )
            HorizontalDivider(
                color = scheme.outlineVariant.copy(alpha = 0.7f),
                modifier = Modifier.padding(top = 14.dp, bottom = 12.dp),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.diagnostics_title),
                    fontSize = 23.sp,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                Surface(shape = CircleShape, color = stateContainer, contentColor = stateContent) {
                    Row(
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (allOk) {
                            Icon(Icons.Outlined.CheckCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(5.dp))
                        } else if (warn) {
                            Icon(Icons.Outlined.WarningAmber, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(5.dp))
                        }
                        Text(text = stateText, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Column(
                modifier = Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.Center,
            ) {
                envRows.forEachIndexed { index, row ->
                    EnvRow(row, Modifier.fillMaxWidth().height(54.dp))
                    if (index < envRows.lastIndex) {
                        HorizontalDivider(color = scheme.outlineVariant, thickness = 1.dp)
                    }
                }
            }
            if (note != null) {
                Row(verticalAlignment = Alignment.Top) {
                    Icon(
                        imageVector = Icons.Outlined.WarningAmber,
                        contentDescription = null,
                        tint = note.second,
                        modifier = Modifier.padding(top = 2.dp).size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = note.first,
                        fontSize = 16.5.sp,
                        lineHeight = 23.sp,
                        fontWeight = FontWeight.Medium,
                        color = note.second,
                    )
                }
            }
        }
    }
}

@Composable
private fun EnvRow(row: EnvRowData, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(scheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(row.icon, contentDescription = null, tint = scheme.onSurfaceVariant, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.width(12.dp))
        Text(
            text = row.label,
            fontSize = 19.sp,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = row.value,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = row.valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// 右侧：按执行顺序排列的单列配置清单

@Composable
private fun ConfigPane(
    result: AdbFix.Result?,
    results: List<AdbFix.PropertyResult?>,
    activeIndex: Int?,
    verifying: Boolean,
    activeReadback: String?,
    checks: Map<String, AdbFix.PropCheck>,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val running = result == null
    val succeededCount = result?.results?.count { it.succeeded }
    val allSucceeded = result != null && succeededCount == result.results.size

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(28.dp),
        color = scheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, scheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(start = 30.dp, end = 30.dp, top = 16.dp, bottom = 10.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth().height(34.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = stringResource(R.string.config_title),
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.config_caption),
                    fontSize = 17.sp,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                if (result != null) {
                    Text(
                        text = stringResource(R.string.config_count, succeededCount ?: 0, result.results.size),
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (allSucceeded) scheme.primary else scheme.error,
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Column(modifier = Modifier.fillMaxWidth().weight(1f)) {
                AdbFix.PROPERTIES.forEachIndexed { index, property ->
                    val check = checks[property.name]
                    val isVerified = AdbFix.VERIFIED_PROPERTIES.any { it.name == property.name }
                    ConfigRow(
                        property = property,
                        item = results.getOrNull(index),
                        active = activeIndex == index,
                        check = check,
                        verifyActive = activeReadback == property.name,
                        verifyPending = running && verifying && isVerified && check == null && activeReadback != property.name,
                        running = running,
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    )
                    if (index < AdbFix.PROPERTIES.lastIndex) {
                        HorizontalDivider(color = scheme.outlineVariant, thickness = 1.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun ConfigRow(
    property: AdbFix.Property,
    item: AdbFix.PropertyResult?,
    active: Boolean,
    check: AdbFix.PropCheck?,
    verifyActive: Boolean,
    verifyPending: Boolean,
    running: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val verifyColor = verifyAccent()
    val status = item?.status
    val accent: Color
    val icon: ImageVector
    val statusRes: Int
    when (status) {
        null -> {
            if (active) {
                accent = scheme.primary
                icon = Icons.Outlined.RadioButtonUnchecked
                statusRes = R.string.prop_status_running
            } else {
                accent = scheme.onSurfaceVariant
                icon = Icons.Outlined.RadioButtonUnchecked
                statusRes = R.string.prop_status_pending
            }
        }
        AdbFix.PropertyStatus.Success -> {
            accent = scheme.primary
            icon = Icons.Outlined.CheckCircle
            statusRes = R.string.prop_status_ok
        }
        AdbFix.PropertyStatus.Failed -> {
            accent = scheme.error
            icon = Icons.Outlined.ErrorOutline
            statusRes = R.string.prop_status_failed
        }
        AdbFix.PropertyStatus.Timeout -> {
            accent = scheme.tertiary
            icon = Icons.Outlined.HourglassEmpty
            statusRes = R.string.prop_status_timeout
        }
        AdbFix.PropertyStatus.Skipped -> {
            accent = scheme.onSurfaceVariant
            icon = Icons.Outlined.Block
            statusRes = R.string.prop_status_skipped
        }
    }
    val isRestart = property.name == "ctl.restart"
    val circleColor = when {
        isRestart -> scheme.secondaryContainer
        active -> scheme.primaryContainer
        status == null -> scheme.surfaceContainerHigh
        else -> scheme.primaryContainer
    }
    val iconTint = when {
        status == null -> if (active) scheme.primary else scheme.onSurfaceVariant
        else -> accent
    }

    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier.size(32.dp).clip(CircleShape).background(circleColor),
            contentAlignment = Alignment.Center,
        ) {
            if (status == null && active) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = scheme.primary,
                )
            } else {
                Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(19.dp))
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = property.name,
            fontFamily = FontFamily.Monospace,
            fontSize = 18.sp,
            lineHeight = 23.sp,
            fontWeight = FontWeight.SemiBold,
            color = scheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = "= ${property.value}",
            fontFamily = FontFamily.Monospace,
            fontSize = 15.sp,
            lineHeight = 20.sp,
            color = scheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (verifyActive) {
            Spacer(Modifier.width(10.dp))
            CircularProgressIndicator(
                modifier = Modifier.size(15.dp),
                strokeWidth = 2.dp,
                color = verifyColor,
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = stringResource(R.string.prop_verify_running),
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = verifyColor,
                maxLines = 1,
            )
        } else if (verifyPending) {
            Spacer(Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.prop_verify_pending),
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.Medium,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
            )
        } else if (check != null) {
            val ok = check.passed
            val badgeColor = if (ok) scheme.primary else scheme.error
            Spacer(Modifier.width(10.dp))
            Icon(
                imageVector = if (ok) Icons.Outlined.CheckCircle else Icons.Outlined.ErrorOutline,
                contentDescription = null,
                tint = badgeColor,
                modifier = Modifier.size(15.dp),
            )
            Spacer(Modifier.width(3.dp))
            Text(
                text = if (ok) {
                    stringResource(R.string.verify_readback_ok)
                } else if (check.actual.isEmpty()) {
                    stringResource(R.string.verify_readback_fail_empty)
                } else {
                    stringResource(R.string.verify_readback_fail, check.actual)
                },
                fontSize = 15.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = badgeColor,
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = stringResource(statusRes),
            fontSize = 16.sp,
            lineHeight = 22.sp,
            fontWeight = FontWeight.SemiBold,
            color = accent,
            maxLines = 1,
            textAlign = TextAlign.End,
            modifier = Modifier.widthIn(min = 36.dp),
        )
    }
}

// 外观设置

@Composable
private fun AppearanceDialog(
    current: AppearanceMode,
    onSelect: (AppearanceMode) -> Unit,
    onDismiss: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(28.dp),
        containerColor = scheme.surfaceContainerHigh,
        titleContentColor = scheme.onSurface,
        textContentColor = scheme.onSurfaceVariant,
        title = {
            Text(
                text = stringResource(R.string.appearance_title),
                fontSize = 26.sp,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                AppearanceMode.entries.forEach { mode ->
                    val selected = mode == current
                    val (labelRes, icon) = when (mode) {
                        AppearanceMode.FollowSystem -> R.string.appearance_follow_system to Icons.Outlined.BrightnessAuto
                        AppearanceMode.Light -> R.string.appearance_light to Icons.Outlined.LightMode
                        AppearanceMode.Dark -> R.string.appearance_dark to Icons.Outlined.DarkMode
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable {
                                onSelect(mode)
                                onDismiss()
                            }
                            .padding(horizontal = 8.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(
                            selected = selected,
                            onClick = null,
                            colors = RadioButtonDefaults.colors(selectedColor = scheme.primary),
                        )
                        Spacer(Modifier.width(10.dp))
                        Icon(
                            imageVector = icon,
                            contentDescription = null,
                            tint = if (selected) scheme.primary else scheme.onSurfaceVariant,
                            modifier = Modifier.size(24.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            text = stringResource(labelRes),
                            fontSize = 21.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) scheme.onSurface else scheme.onSurfaceVariant,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = stringResource(R.string.appearance_done),
                    fontSize = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        },
    )
}

// 预览

@Preview(name = "adb修复 · B 双栏 · 已监听（浅色）", widthDp = 1920, heightDp = 720, showBackground = true)
@Composable
private fun MainContentSuccessPreview() {
    AdbFixTheme(darkTheme = false) {
        MainContent(
            state = MainUiState.Finished(
                AdbFix.Result(
                    timestamp = "2026-12-24 16:36:38",
                    results = AdbFix.PROPERTIES.map {
                        AdbFix.PropertyResult(it, exitCode = 0, status = AdbFix.PropertyStatus.Success)
                    },
                    verification = AdbFix.Verification(
                        listening = true,
                        attempts = 2,
                        elapsedMs = 1600L,
                        checks = AdbFix.VERIFIED_PROPERTIES.map { AdbFix.PropCheck(it, it.value) },
                    ),
                ),
            ),
            environment = EnvironmentInfo(
                selinuxMode = "Permissive",
                debugBuild = "1",
                buildType = "userdebug",
                androidRelease = "11",
            ),
            appearance = AppearanceMode.Light,
            onAppearanceChange = {},
            onApply = {},
        )
    }
}

@Preview(name = "adb修复 · B 双栏 · 未监听（深色）", widthDp = 1920, heightDp = 720, showBackground = true)
@Composable
private fun MainContentFailurePreview() {
    AdbFixTheme(darkTheme = true) {
        MainContent(
            state = MainUiState.Finished(
                AdbFix.Result(
                    timestamp = "2026-12-24 16:49:30",
                    results = AdbFix.PROPERTIES.mapIndexed { index, property ->
                        AdbFix.PropertyResult(
                            property = property,
                            exitCode = if (index == 3) -1 else 1,
                            status = when (index) {
                                3 -> AdbFix.PropertyStatus.Skipped
                                6 -> AdbFix.PropertyStatus.Timeout
                                else -> AdbFix.PropertyStatus.Failed
                            },
                        )
                    },
                    verification = AdbFix.Verification(
                        listening = false,
                        attempts = 5,
                        elapsedMs = 3500L,
                        checks = AdbFix.VERIFIED_PROPERTIES.map { AdbFix.PropCheck(it, "") },
                    ),
                ),
            ),
            environment = EnvironmentInfo(
                selinuxMode = "",
                debugBuild = "1",
                buildType = "userdebug",
                androidRelease = "11",
            ),
            appearance = AppearanceMode.Dark,
            onAppearanceChange = {},
            onApply = {},
        )
    }
}
