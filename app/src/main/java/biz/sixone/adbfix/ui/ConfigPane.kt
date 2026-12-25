package biz.sixone.adbfix.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Block
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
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

@Composable
fun ConfigPane(
    state: AdbFix.LiveState?,
    results: List<AdbFix.PropertyResult?>,
    activeIndex: Int?,
    attempting: Boolean,
    verifying: Boolean,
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

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(28.dp),
        color = scheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, scheme.outlineVariant),
    ) {
        Column(
            modifier = (if (compact) Modifier.fillMaxWidth() else Modifier.fillMaxSize())
                .padding(start = 30.dp, end = 30.dp, top = 16.dp, bottom = 10.dp),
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
                if (!checking) {
                    Text(
                        text = stringResource(R.string.config_count, succeededCount, AdbFix.CONFIG_PROPERTIES.size),
                        fontSize = 21.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (allPassed) scheme.primary else scheme.error,
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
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
                        modifier = Modifier.fillMaxWidth().heightIn(min = 42.dp),
                    )
                    if (index < AdbFix.CONFIG_PROPERTIES.lastIndex) {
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
    phase: RowPhase,
    check: AdbFix.PropCheck?,
    verifyActive: Boolean,
    verifyPending: Boolean,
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

    Row(
        modifier = modifier.semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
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
        Spacer(Modifier.width(10.dp))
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
