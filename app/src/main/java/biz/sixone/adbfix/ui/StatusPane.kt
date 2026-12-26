package biz.sixone.adbfix.ui

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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

private data class HeroTone(
    val accent: Color,
    val container: Color,
    val content: Color,
)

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
    repairNotice: RepairNotice? = null,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val verifyColor = verifyAccent()
    val checking = state == null && !repairing
    val busy = checking || repairing
    val passed = !checking && !failed && state?.passed == true
    val listening = !checking && !failed && state?.listening == true
    val noticeActive = repairNotice != null && !checking && !failed && !repairing
    val adbSwitchOff = noticeActive && repairNotice?.adbEnabled == false
    val tone = when {
        checking -> HeroTone(scheme.primary, scheme.primaryContainer, scheme.onPrimaryContainer)
        failed -> HeroTone(scheme.error, scheme.errorContainer, scheme.onErrorContainer)
        repairing && verifying -> HeroTone(scheme.secondary, scheme.secondaryContainer, scheme.onSecondaryContainer)
        repairing && restarting -> HeroTone(scheme.primary, scheme.primaryContainer, scheme.onPrimaryContainer)
        repairing -> HeroTone(scheme.tertiary, scheme.tertiaryContainer, scheme.onTertiaryContainer)
        passed -> HeroTone(scheme.primary, scheme.primaryContainer, scheme.onPrimaryContainer)
        listening -> HeroTone(scheme.tertiary, scheme.tertiaryContainer, scheme.onTertiaryContainer)
        else -> HeroTone(scheme.error, scheme.errorContainer, scheme.onErrorContainer)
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
        noticeActive && adbSwitchOff -> stringResource(R.string.hero_desc_repair_port_down_adb_off)
        noticeActive -> stringResource(R.string.hero_desc_repair_port_down)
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
    val adbSwitchOffTitle = stringResource(R.string.adb_switch_off_title)
    val adbSwitchOffDetail = stringResource(R.string.adb_switch_off_detail)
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

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(32.dp),
        color = scheme.surfaceContainerLow,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.55f)),
    ) {
        Column(
            modifier = (if (compact) Modifier.fillMaxWidth() else Modifier.fillMaxSize())
                .padding(horizontal = 24.dp, vertical = 20.dp),
        ) {
            // 固定头部高度与按钮槽位：状态切换时标题、按钮和下方内容不跳动。
            Surface(
                modifier = Modifier.fillMaxWidth().height(152.dp),
                shape = RoundedCornerShape(24.dp),
                color = tone.container,
                contentColor = tone.content,
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 22.dp, vertical = 20.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth().height(62.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = headline,
                                fontSize = 50.sp,
                                lineHeight = 58.sp,
                                fontWeight = FontWeight.ExtraBold,
                                letterSpacing = (-0.5).sp,
                                color = tone.accent,
                                maxLines = 1,
                                modifier = Modifier.weight(1f),
                            )
                            Spacer(Modifier.width(12.dp))
                            when {
                                busy || onRepair == null -> Spacer(Modifier.width(132.dp).height(56.dp))
                                else -> Button(
                                    onClick = onRepair,
                                    modifier = Modifier.width(132.dp).height(56.dp),
                                    shape = CircleShape,
                                    contentPadding = PaddingValues(horizontal = 8.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = scheme.primary,
                                        contentColor = scheme.onPrimary,
                                    ),
                                ) {
                                    Icon(
                                        Icons.Outlined.AutoFixHigh,
                                        contentDescription = null,
                                        modifier = Modifier.size(20.dp),
                                    )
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
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = description,
                            fontSize = 18.sp,
                            lineHeight = 26.sp,
                            color = tone.content.copy(alpha = 0.86f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    if (busy) {
                        LinearProgressIndicator(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                                .height(3.dp),
                            color = tone.accent,
                            trackColor = Color.Transparent,
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.diagnostics_title),
                    fontSize = 23.sp,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                    modifier = Modifier.weight(1f),
                )
                if (adbSwitchOff) {
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .clickable(role = Role.Button) {
                                selectedWarning = EnvDetail(adbSwitchOffTitle, adbSwitchOffDetail)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.WarningAmber,
                            contentDescription = stringResource(R.string.diag_warning_details),
                            tint = scheme.tertiary,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    Spacer(Modifier.width(2.dp))
                }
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
            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                envRows.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth().height(104.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        pair.forEach { row ->
                            EnvTile(
                                row = row,
                                onWarningClick = {
                                    row.warning?.let { selectedWarning = EnvDetail(row.label, it.detail) }
                                },
                                modifier = Modifier.weight(1f).fillMaxSize(),
                            )
                        }
                    }
                }
            }
            if (compact) {
                Spacer(Modifier.height(16.dp))
            } else {
                Spacer(Modifier.weight(1f))
            }
            AppearanceSelector(
                appearance = appearance,
                onSelect = onAppearanceChange,
                modifier = Modifier.fillMaxWidth(),
            )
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
private fun EnvTile(
    row: EnvRowData,
    onWarningClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = scheme.surfaceContainerHigh,
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(start = 12.dp, end = 8.dp, top = 12.dp, bottom = 6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = row.icon,
                    contentDescription = null,
                    tint = scheme.onSurfaceVariant,
                    modifier = Modifier.size(17.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = row.label,
                    fontSize = 16.sp,
                    lineHeight = 20.sp,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(2.dp))
            Row(
                modifier = Modifier.fillMaxWidth().weight(1f),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = row.value,
                    fontSize = 22.sp,
                    lineHeight = 28.sp,
                    fontWeight = FontWeight.Bold,
                    color = row.valueColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (row.warning != null) {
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
                } else {
                    Spacer(Modifier.width(4.dp))
                }
            }
        }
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
        Row(
            modifier = Modifier.padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Outlined.Palette,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(19.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.appearance_title),
                fontSize = 18.sp,
                color = scheme.onSurfaceVariant,
                fontWeight = FontWeight.Medium,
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
                        .clip(CircleShape)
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
