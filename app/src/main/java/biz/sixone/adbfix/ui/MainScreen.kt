package biz.sixone.adbfix.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import biz.sixone.adbfix.AdbFix
import biz.sixone.adbfix.R

@Composable
fun MainScreen(viewModel: MainViewModel = viewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    MainContent(state = state, onApply = viewModel::apply)
}

@Composable
fun MainContent(
    state: MainUiState,
    onApply: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(modifier = Modifier.widthIn(max = 640.dp).fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = stringResource(R.string.main_subtitle),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(20.dp))
                StatusCard(state = state)
                Spacer(Modifier.height(16.dp))
                Button(
                    onClick = onApply,
                    enabled = state !is MainUiState.Running,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(stringResource(R.string.action_apply))
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    text = stringResource(R.string.footer_uninstall),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun StatusCard(state: MainUiState) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            when (state) {
                MainUiState.Running -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = stringResource(R.string.status_running),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }

                is MainUiState.Finished -> {
                    val result = state.result
                    val okCount = result.results.count { it.succeeded }
                    val accent = if (result.succeeded) successColor() else MaterialTheme.colorScheme.error
                    Text(
                        text = stringResource(
                            if (result.succeeded) R.string.status_success else R.string.status_partial,
                            okCount,
                            result.results.size,
                        ),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = accent,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.status_last_run, result.timestamp),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(12.dp))
                    result.results.forEach { item -> PropertyRow(item) }
                    VerificationSection(result.verification)
                }
            }
        }
    }
}

@Composable
private fun VerificationSection(verification: AdbFix.Verification) {
    Spacer(Modifier.height(12.dp))
    Text(
        text = stringResource(R.string.verify_title),
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
    )
    Spacer(Modifier.height(4.dp))
    ResultRow(
        text = stringResource(R.string.verify_listening),
        trailing = if (verification.listening) {
            stringResource(R.string.verify_listening_ok)
        } else {
            stringResource(R.string.verify_listening_fail, verification.attempts)
        },
        passed = verification.listening,
    )
    verification.checks.forEach { check -> CheckRow(check) }
}

@Composable
private fun PropertyRow(item: AdbFix.PropertyResult) {
    ResultRow(
        text = "${item.property.name}=${item.property.value}",
        trailing = "rc=${item.exitCode}",
        passed = item.succeeded,
    )
}

@Composable
private fun CheckRow(check: AdbFix.PropCheck) {
    ResultRow(
        text = "${check.property.name}=${check.property.value}",
        trailing = if (check.passed) {
            stringResource(R.string.verify_prop_ok)
        } else {
            stringResource(
                R.string.verify_prop_mismatch,
                check.actual.ifEmpty { stringResource(R.string.verify_prop_empty) },
            )
        },
        passed = check.passed,
    )
}

@Composable
private fun ResultRow(text: String, trailing: String, passed: Boolean) {
    val color = if (passed) successColor() else MaterialTheme.colorScheme.error
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(color, CircleShape))
        Spacer(Modifier.width(10.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = trailing,
            style = MaterialTheme.typography.labelSmall,
            fontFamily = FontFamily.Monospace,
            color = color,
        )
    }
}

@Composable
private fun successColor(): Color = if (isSystemInDarkTheme()) Color(0xFF81C995) else Color(0xFF1E8E3E)

@Preview(showBackground = true, widthDp = 800, heightDp = 480)
@Composable
private fun MainContentPreview() {
    AdbFixTheme(dynamicColor = false) {
        MainContent(
            state = MainUiState.Finished(
                AdbFix.Result(
                    timestamp = "2026-12-24 15:30:00",
                    results = AdbFix.PROPERTIES.map { AdbFix.PropertyResult(it, exitCode = 0) },
                    verification = AdbFix.Verification(
                        listening = true,
                        attempts = 2,
                        elapsedMs = 1600L,
                        checks = AdbFix.VERIFIED_PROPERTIES.map { AdbFix.PropCheck(it, it.value) },
                    ),
                ),
            ),
            onApply = {},
        )
    }
}
