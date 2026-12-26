package biz.sixone.adbfix.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.FactCheck
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import biz.sixone.adbfix.AdbFix
import biz.sixone.adbfix.AdbRepair
import biz.sixone.adbfix.R

private enum class RowPhase { Checking, Ok, Abnormal, Pending, Running, Written, Failed, Timeout, Skipped }

private enum class FlowStage { Idle, Standby, Config, Restart, Verify, Done, ConfigFailed, RestartFailed }

private enum class StagePhase { Pending, Active, Complete, Failed, Skipped }

@Composable
fun ConfigPane(
    state: AdbFix.LiveState?,
    results: List<AdbFix.PropertyResult?>,
    activeIndex: Int?,
    attempting: Boolean,
    restarting: Boolean,
    verifying: Boolean,
    failed: Boolean,
    restartFailed: Boolean,
    portChecked: Boolean,
    activeReadback: String?,
    verifiedNames: Set<String>,
    checks: Map<String, AdbFix.PropCheck>,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val checking = state == null && !attempting
    val succeededCount = AdbFix.CONFIG_PROPERTIES.count { checks[it.name]?.passed == true }
    val allPassed = succeededCount == AdbFix.CONFIG_PROPERTIES.size
    val retryIndices = if (attempting && state != null) AdbRepair.abnormalIndices(state).toSet() else emptySet()
    val allChecksPassed = state != null &&
        state.checks.size == AdbFix.CONFIG_PROPERTIES.size &&
        state.checks.all { it.passed }
    val stage = when {
        checking -> FlowStage.Idle
        !attempting -> when {
            state?.passed == true -> FlowStage.Done
            allChecksPassed -> FlowStage.Standby
            else -> FlowStage.Idle
        }
        failed && restartFailed -> FlowStage.RestartFailed
        failed -> FlowStage.ConfigFailed
        restarting -> FlowStage.Restart
        verifying -> FlowStage.Verify
        else -> FlowStage.Config
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(32.dp),
        color = scheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.7f)),
    ) {
        Column(
            modifier = (if (compact) Modifier.fillMaxWidth() else Modifier.fillMaxSize())
                .padding(start = 28.dp, end = 28.dp, top = 16.dp, bottom = 12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().height(40.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = stringResource(R.string.config_title),
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onSurface,
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    text = stringResource(R.string.config_caption),
                    fontSize = 16.sp,
                    color = scheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(12.dp))
                if (!checking) {
                    Surface(
                        shape = CircleShape,
                        color = if (allPassed) scheme.primaryContainer else scheme.errorContainer,
                        contentColor = if (allPassed) scheme.onPrimaryContainer else scheme.onErrorContainer,
                    ) {
                        Text(
                            text = stringResource(
                                R.string.config_count,
                                succeededCount,
                                AdbFix.CONFIG_PROPERTIES.size,
                            ),
                            fontSize = 18.sp,
                            lineHeight = 24.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp),
                        )
                    }
                } else {
                    Spacer(Modifier.width(42.dp))
                }
            }
            Spacer(Modifier.height(12.dp))
            StageRail(
                stage = stage,
                portChecked = portChecked,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            val listModifier = if (compact) {
                Modifier.fillMaxWidth()
            } else {
                Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())
            }
            Column(modifier = listModifier) {
                AdbFix.CONFIG_PROPERTIES.forEachIndexed { index, property ->
                    val check = checks[property.name]
                    val isRetrying = attempting && index in retryIndices
                    val item = if (isRetrying) results.getOrNull(index) else null
                    val phase = when {
                        checking -> RowPhase.Checking
                        isRetrying -> when {
                            activeIndex == index -> RowPhase.Running
                            item == null -> RowPhase.Pending
                            property.name in verifiedNames -> {
                                if (check?.passed == true) RowPhase.Ok else RowPhase.Abnormal
                            }
                            item.status == AdbFix.PropertyStatus.Success -> RowPhase.Written
                            item.status == AdbFix.PropertyStatus.Timeout -> RowPhase.Timeout
                            item.status == AdbFix.PropertyStatus.Skipped -> RowPhase.Skipped
                            else -> RowPhase.Failed
                        }
                        check?.passed == true -> RowPhase.Ok
                        else -> RowPhase.Abnormal
                    }
                    val verifyActive = attempting && verifying && activeReadback == property.name
                    val verifyPending = attempting && verifying && isRetrying &&
                        !verifyActive && property.name !in verifiedNames
                    val showCheck = !isRetrying || property.name in verifiedNames
                    ConfigRow(
                        property = property,
                        phase = phase,
                        check = check.takeIf { showCheck },
                        verifyActive = verifyActive,
                        verifyPending = verifyPending,
                        showTopLine = index > 0,
                        showBottomLine = index < AdbFix.CONFIG_PROPERTIES.lastIndex,
                        modifier = Modifier.fillMaxWidth().height(70.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun StageRail(
    stage: FlowStage,
    portChecked: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val verifyColor = verifyAccent()
    val configPhase = when (stage) {
        FlowStage.Standby, FlowStage.Done, FlowStage.Restart, FlowStage.Verify, FlowStage.RestartFailed ->
            StagePhase.Complete
        FlowStage.Config -> StagePhase.Active
        FlowStage.ConfigFailed -> StagePhase.Failed
        FlowStage.Idle -> StagePhase.Pending
    }
    val restartPhase = when (stage) {
        FlowStage.Done, FlowStage.Verify -> StagePhase.Complete
        FlowStage.Restart -> StagePhase.Active
        FlowStage.RestartFailed -> StagePhase.Failed
        FlowStage.ConfigFailed -> StagePhase.Skipped
        FlowStage.Idle, FlowStage.Standby, FlowStage.Config -> StagePhase.Pending
    }
    val verifyPhase = when (stage) {
        FlowStage.Done -> StagePhase.Complete
        FlowStage.Verify -> StagePhase.Active
        FlowStage.ConfigFailed, FlowStage.RestartFailed -> StagePhase.Skipped
        FlowStage.Idle, FlowStage.Standby, FlowStage.Config, FlowStage.Restart -> StagePhase.Pending
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = scheme.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StageNode(
                icon = Icons.Outlined.Tune,
                label = stringResource(R.string.stage_config),
                subtitle = stringResource(
                    when (configPhase) {
                        StagePhase.Active -> R.string.stage_config_active
                        StagePhase.Complete -> R.string.stage_config_done
                        StagePhase.Failed -> R.string.stage_config_failed
                        StagePhase.Skipped -> R.string.stage_skipped
                        StagePhase.Pending -> R.string.stage_wait_trigger
                    },
                ),
                phase = configPhase,
                accent = scheme.primary,
                onAccent = scheme.onPrimary,
                modifier = Modifier.weight(1f),
            )
            StageConnector(
                color = when (restartPhase) {
                    StagePhase.Complete, StagePhase.Active -> scheme.primary
                    StagePhase.Failed -> scheme.error
                    else -> scheme.outlineVariant
                },
            )
            StageNode(
                icon = Icons.Outlined.RestartAlt,
                label = stringResource(R.string.stage_restart),
                subtitle = stringResource(
                    when (restartPhase) {
                        StagePhase.Active -> R.string.stage_restart_active
                        StagePhase.Complete -> R.string.stage_restart_done
                        StagePhase.Failed -> R.string.stage_restart_failed
                        StagePhase.Skipped -> R.string.stage_skipped
                        StagePhase.Pending -> if (stage == FlowStage.Standby) {
                            R.string.stage_wait_trigger
                        } else {
                            R.string.stage_restart_pending
                        }
                    },
                ),
                phase = restartPhase,
                accent = scheme.primary,
                onAccent = scheme.onPrimary,
                modifier = Modifier.weight(1f),
            )
            StageConnector(
                color = when (verifyPhase) {
                    StagePhase.Complete, StagePhase.Active -> verifyColor
                    else -> scheme.outlineVariant
                },
            )
            StageNode(
                icon = Icons.AutoMirrored.Outlined.FactCheck,
                label = stringResource(R.string.stage_verify),
                subtitle = stringResource(
                    when (verifyPhase) {
                        StagePhase.Active -> if (portChecked) {
                            R.string.stage_verify_readback
                        } else {
                            R.string.stage_verify_port
                        }
                        StagePhase.Complete -> R.string.stage_verify_done
                        StagePhase.Skipped, StagePhase.Failed -> R.string.stage_skipped
                        StagePhase.Pending -> R.string.stage_verify_pending
                    },
                ),
                phase = verifyPhase,
                accent = verifyColor,
                onAccent = scheme.onSecondary,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun StageConnector(color: Color, modifier: Modifier = Modifier) {
    // 整行已垂直居中，连接线与节点圆、文字块共用同一水平中线。
    Box(
        modifier = modifier
            .width(34.dp)
            .height(2.dp)
            .clip(CircleShape)
            .background(color),
    )
}

@Composable
private fun StageNode(
    icon: ImageVector,
    label: String,
    subtitle: String,
    phase: StagePhase,
    accent: Color,
    onAccent: Color,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val container = when (phase) {
        StagePhase.Active -> accent
        StagePhase.Complete -> accent.copy(alpha = 0.16f)
        StagePhase.Failed -> scheme.errorContainer
        StagePhase.Skipped, StagePhase.Pending -> scheme.surfaceContainerHigh
    }
    val content = when (phase) {
        StagePhase.Active -> onAccent
        StagePhase.Complete -> accent
        StagePhase.Failed -> scheme.onErrorContainer
        StagePhase.Skipped, StagePhase.Pending -> scheme.onSurfaceVariant
    }
    val nodeIcon = when (phase) {
        StagePhase.Complete -> Icons.Outlined.CheckCircle
        StagePhase.Failed -> Icons.Outlined.ErrorOutline
        StagePhase.Skipped -> Icons.Outlined.Block
        StagePhase.Active, StagePhase.Pending -> icon
    }
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.size(32.dp).clip(CircleShape).background(container),
            contentAlignment = Alignment.Center,
        ) {
            Icon(nodeIcon, contentDescription = null, tint = content, modifier = Modifier.size(18.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column {
            Text(
                text = label,
                fontSize = 16.sp,
                lineHeight = 20.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (phase == StagePhase.Active || phase == StagePhase.Complete) {
                    accent
                } else {
                    scheme.onSurface
                },
                maxLines = 1,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = subtitle,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                color = if (phase == StagePhase.Active) accent else scheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ConfigRow(
    property: AdbFix.Property,
    phase: RowPhase,
    check: AdbFix.PropCheck?,
    verifyActive: Boolean,
    verifyPending: Boolean,
    showTopLine: Boolean,
    showBottomLine: Boolean,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val verifyColor = verifyAccent()
    val accent: Color
    val icon: ImageVector
    val statusRes: Int
    when (phase) {
        RowPhase.Checking -> {
            accent = scheme.onSurfaceVariant
            icon = Icons.Outlined.RadioButtonUnchecked
            statusRes = R.string.prop_status_checking
        }
        RowPhase.Pending -> {
            accent = scheme.onSurfaceVariant
            icon = Icons.Outlined.RadioButtonUnchecked
            statusRes = R.string.prop_status_pending
        }
        RowPhase.Running -> {
            accent = scheme.primary
            icon = Icons.Outlined.RadioButtonUnchecked
            statusRes = R.string.prop_status_running
        }
        RowPhase.Ok -> {
            accent = scheme.primary
            icon = Icons.Outlined.CheckCircle
            statusRes = R.string.prop_status_ok
        }
        RowPhase.Abnormal -> {
            accent = scheme.error
            icon = Icons.Outlined.ErrorOutline
            statusRes = R.string.prop_status_abnormal
        }
        RowPhase.Written -> {
            accent = scheme.primary
            icon = Icons.Outlined.CheckCircle
            statusRes = R.string.prop_status_written
        }
        RowPhase.Failed -> {
            accent = scheme.error
            icon = Icons.Outlined.ErrorOutline
            statusRes = R.string.prop_status_failed
        }
        RowPhase.Timeout -> {
            accent = scheme.tertiary
            icon = Icons.Outlined.HourglassEmpty
            statusRes = R.string.prop_status_timeout
        }
        RowPhase.Skipped -> {
            accent = scheme.onSurfaceVariant
            icon = Icons.Outlined.Block
            statusRes = R.string.prop_status_skipped
        }
    }
    val circleColor = when (phase) {
        RowPhase.Running -> scheme.primaryContainer
        RowPhase.Ok, RowPhase.Written -> scheme.primaryContainer
        RowPhase.Abnormal, RowPhase.Failed -> scheme.errorContainer
        RowPhase.Timeout -> scheme.tertiaryContainer
        RowPhase.Checking, RowPhase.Pending, RowPhase.Skipped -> scheme.surfaceContainerHigh
    }
    val iconTint = when (phase) {
        RowPhase.Checking, RowPhase.Pending, RowPhase.Skipped -> scheme.onSurfaceVariant
        else -> accent
    }
    val railColor = scheme.outlineVariant.copy(alpha = 0.8f)

    Row(
        modifier = modifier.semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.width(42.dp).fillMaxHeight(),
            contentAlignment = Alignment.Center,
        ) {
            if (showTopLine) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .width(2.dp)
                        .height(35.dp)
                        .background(railColor),
                )
            }
            if (showBottomLine) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .width(2.dp)
                        .height(35.dp)
                        .background(railColor),
                )
            }
            Box(
                modifier = Modifier.size(32.dp).clip(CircleShape).background(circleColor),
                contentAlignment = Alignment.Center,
            ) {
                if (phase == RowPhase.Running) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = scheme.primary,
                    )
                } else {
                    Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(19.dp))
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = property.name,
                fontFamily = FontFamily.Monospace,
                fontSize = 18.sp,
                lineHeight = 23.sp,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.config_value_format, property.value),
                fontFamily = FontFamily.Monospace,
                fontSize = 15.sp,
                lineHeight = 20.sp,
                color = scheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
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
            modifier = Modifier.widthIn(min = 44.dp),
        )
    }
}
