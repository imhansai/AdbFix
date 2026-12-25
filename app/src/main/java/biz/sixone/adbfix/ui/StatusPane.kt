package biz.sixone.adbfix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import biz.sixone.adbfix.AdbFix
import biz.sixone.adbfix.AppearanceMode
import biz.sixone.adbfix.EnvironmentInfo
import biz.sixone.adbfix.R

private data class EnvWarning(val detail: String, val tint: Color)

private data class EnvRowData(
    val icon: ImageVector,
    val label: String,
    val value: String,
    val valueColor: Color,
    val warning: EnvWarning? = null,
)

private data class EnvDetail(val title: String, val detail: String)

@Composable
fun StatusPane(
    state: AdbFix.LiveState?,
    repairing: Boolean,
    failed: Boolean,
    restartFailed: Boolean,
    restarting: Boolean,
    verifying: Boolean,
    finalChecking: Boolean,
    portChecked: Boolean,
    activeReadback: String?,
    environment: EnvironmentInfo?,
    appearance: AppearanceMode,
    onAppearanceChange: (AppearanceMode) -> Unit,
    onRepair: (() -> Unit)?,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val verifyColor = verifyAccent()
    val checking = state == null && !repairing
    val busy = checking || repairing
    val passed = !checking && !failed && state?.passed == true
    val listening = !checking && !failed && state?.listening == true
    val titleColor = when {
        checking -> scheme.primary
        failed -> scheme.error
        repairing && verifying -> verifyColor
        repairing && restarting -> scheme.primary
        repairing -> scheme.tertiary
        passed -> scheme.primary
        listening -> scheme.tertiary
        else -> scheme.error
    }
    val headline = when {
        checking -> stringResource(R.string.hero_state_loading)
        failed && restartFailed -> stringResource(R.string.hero_state_restart_failed)
        failed -> stringResource(R.string.hero_state_config_failed)
        repairing && verifying -> stringResource(R.string.hero_state_verifying)
        repairing && restarting -> stringResource(R.string.hero_state_restarting)
        repairing -> stringResource(R.string.hero_state_repairing)
        passed -> stringResource(R.string.hero_state_listening)
        listening -> stringResource(R.string.hero_state_partial)
        else -> stringResource(R.string.hero_state_not_listening)
    }
    val readbackStep = activeReadback?.let { name ->
        AdbFix.CONFIG_PROPERTIES.indexOfFirst { it.name == name }.takeIf { it >= 0 }
    }
    val totalSteps = AdbFix.CONFIG_PROPERTIES.size + 1
    val propsOk = state != null &&
        state.checks.size == AdbFix.CONFIG_PROPERTIES.size &&
        state.checks.all { it.passed }
    val description = when {
        checking -> stringResource(R.string.hero_desc_loading)
        failed && restartFailed -> stringResource(R.string.hero_desc_restart_failed)
        failed -> stringResource(R.string.hero_desc_config_failed)
        repairing && verifying && !portChecked ->
            stringResource(R.string.hero_desc_verifying_port, 1, totalSteps, AdbFix.TARGET_PORT)
        repairing && verifying && readbackStep != null ->
            stringResource(
                R.string.hero_desc_verifying_readback,
                readbackStep + 2,
                totalSteps,
                activeReadback.orEmpty(),
            )
        repairing && verifying && finalChecking -> stringResource(R.string.hero_desc_final_check)
        repairing && verifying ->
            stringResource(R.string.hero_desc_verifying_readback_generic)
        repairing && restarting -> stringResource(R.string.hero_desc_restarting)
        repairing -> stringResource(R.string.hero_desc_repairing)
        passed -> stringResource(R.string.hero_desc_success)
        listening -> stringResource(R.string.hero_desc_partial)
        propsOk -> stringResource(R.string.hero_desc_port_down_props_ok)
        else -> stringResource(R.string.hero_desc_not_listening)
    }

    val warn = environment != null && (environment.isPermissive == false || environment.isDebuggable == false)
    val allOk = environment?.isPermissive == true && environment?.isDebuggable == true &&
        environment.buildType.isNotEmpty() && environment.androidRelease.isNotEmpty()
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
    val unknown = stringResource(R.string.diag_unknown)
    val placeholder = stringResource(R.string.value_placeholder)
    val selinuxWarning = if (environment == null) {
        null
    } else {
        when (environment.isPermissive) {
            true -> null
            false -> EnvWarning(stringResource(R.string.diag_warning_selinux_enforcing), scheme.error)
            null -> EnvWarning(stringResource(R.string.diag_warning_selinux_unknown), scheme.tertiary)
        }
    }
    val debuggableWarning = if (environment == null) {
        null
    } else {
        when (environment.isDebuggable) {
            true -> null
            false -> EnvWarning(stringResource(R.string.diag_warning_debuggable_off), scheme.error)
            null -> EnvWarning(stringResource(R.string.diag_warning_debuggable_unknown), scheme.tertiary)
        }
    }
    val buildTypeWarning = if (environment != null && environment.buildType.isEmpty()) {
        EnvWarning(stringResource(R.string.diag_warning_build_type_unknown), scheme.tertiary)
    } else {
        null
    }
    val androidWarning = if (environment != null && environment.androidRelease.isEmpty()) {
        EnvWarning(stringResource(R.string.diag_warning_android_unknown), scheme.tertiary)
    } else {
        null
    }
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
            warning = selinuxWarning,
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
            warning = debuggableWarning,
        ),
        EnvRowData(
            icon = Icons.Outlined.Build,
            label = stringResource(R.string.diag_build_type),
            value = environment?.buildType?.ifEmpty { unknown } ?: placeholder,
            valueColor = if (environment == null) scheme.onSurfaceVariant else scheme.onSurface,
            warning = buildTypeWarning,
        ),
        EnvRowData(
            icon = Icons.Outlined.Android,
            label = stringResource(R.string.diag_android),
            value = environment?.androidRelease?.ifEmpty { unknown } ?: placeholder,
            valueColor = if (environment == null) scheme.onSurfaceVariant else scheme.onSurface,
            warning = androidWarning,
        ),
    )
    var selectedWarning by remember { mutableStateOf<EnvDetail?>(null) }

    Surface(modifier = modifier, shape = RoundedCornerShape(28.dp), color = scheme.surfaceContainerLow) {
        Column(
            modifier = (if (compact) Modifier.fillMaxWidth() else Modifier.fillMaxSize())
                .padding(horizontal = 28.dp, vertical = 20.dp),
        ) {
            // 固定头部高度与按钮槽位：状态切换时标题、按钮和下方内容不跳动。
            val actionWidth = 132.dp
            val actionHeight = 64.dp
            Row(
                modifier = Modifier.fillMaxWidth().height(84.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = headline,
                    fontSize = 62.sp,
                    lineHeight = 72.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-1).sp,
                    color = titleColor,
                    maxLines = 1,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(12.dp))
                when {
                    busy || onRepair == null -> Spacer(Modifier.width(actionWidth))
                    else -> Button(
                        onClick = onRepair,
                        modifier = Modifier.width(actionWidth).height(actionHeight),
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 8.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = scheme.primary,
                            contentColor = scheme.onPrimary,
                        ),
                    ) {
                        Icon(Icons.Outlined.AutoFixHigh, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.action_repair),
                            fontSize = 19.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                        )
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = description,
                fontSize = 20.sp,
                lineHeight = 28.sp,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth(),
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
            val onWarningClick: (EnvRowData) -> Unit = { row ->
                row.warning?.let { selectedWarning = EnvDetail(row.label, it.detail) }
            }
            if (compact) {
                EnvSection(
                    envRows = envRows,
                    appearance = appearance,
                    onWarningClick = onWarningClick,
                    onAppearanceChange = onAppearanceChange,
                    modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                )
            } else {
                Box(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.Center,
                ) {
                    EnvSection(
                        envRows = envRows,
                        appearance = appearance,
                        onWarningClick = onWarningClick,
                        onAppearanceChange = onAppearanceChange,
                        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                    )
                }
            }
        }
    }

    selectedWarning?.let { detail ->
        AlertDialog(
            onDismissRequest = { selectedWarning = null },
            shape = RoundedCornerShape(28.dp),
            containerColor = scheme.surfaceContainerHigh,
            titleContentColor = scheme.onSurface,
            textContentColor = scheme.onSurfaceVariant,
            title = {
                Text(
                    text = detail.title,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                )
            },
            text = {
                Text(
                    text = detail.detail,
                    fontSize = 20.sp,
                    lineHeight = 28.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = { selectedWarning = null }) {
                    Text(
                        text = stringResource(R.string.dialog_close),
                        fontSize = 19.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            },
        )
    }
}

@Composable
private fun EnvSection(
    envRows: List<EnvRowData>,
    appearance: AppearanceMode,
    onWarningClick: (EnvRowData) -> Unit,
    onAppearanceChange: (AppearanceMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        EnvList(envRows = envRows, onWarningClick = onWarningClick, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(14.dp))
        AppearanceSelector(
            appearance = appearance,
            onSelect = onAppearanceChange,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun AppearanceSelector(
    appearance: AppearanceMode,
    onSelect: (AppearanceMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Outlined.Palette,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.appearance_title),
                fontSize = 19.sp,
                color = scheme.onSurface,
            )
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AppearanceMode.entries.forEach { mode ->
                val selected = mode == appearance
                val (labelRes, icon) = when (mode) {
                    AppearanceMode.FollowSystem -> R.string.appearance_follow_system to Icons.Outlined.BrightnessAuto
                    AppearanceMode.Light -> R.string.appearance_light to Icons.Outlined.LightMode
                    AppearanceMode.Dark -> R.string.appearance_dark to Icons.Outlined.DarkMode
                }
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(if (selected) scheme.primary else scheme.surfaceContainerHigh)
                        .selectable(
                            selected = selected,
                            role = Role.RadioButton,
                            onClick = { onSelect(mode) },
                        )
                        .padding(horizontal = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(labelRes),
                        fontSize = 17.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun EnvList(
    envRows: List<EnvRowData>,
    onWarningClick: (EnvRowData) -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier = modifier) {
        envRows.forEachIndexed { index, row ->
            EnvRow(
                row = row,
                onWarningClick = { onWarningClick(row) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp),
            )
            if (index < envRows.lastIndex) {
                HorizontalDivider(color = scheme.outlineVariant, thickness = 1.dp)
            }
        }
    }
}

@Composable
private fun EnvRow(row: EnvRowData, onWarningClick: () -> Unit, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
    ) {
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
        if (row.warning != null) {
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(role = Role.Button, onClick = onWarningClick),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.WarningAmber,
                    contentDescription = stringResource(R.string.diag_warning_details),
                    tint = row.warning.tint,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}
