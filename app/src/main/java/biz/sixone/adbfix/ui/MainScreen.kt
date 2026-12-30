package biz.sixone.adbfix.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import biz.sixone.adbfix.AdbFix
import biz.sixone.adbfix.AppearanceMode
import biz.sixone.adbfix.EnvironmentInfo
import biz.sixone.adbfix.R

@Composable
fun MainScreen(viewModel: MainViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val environment by viewModel.environment.collectAsStateWithLifecycle()
    val appearance by viewModel.appearance.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, viewModel) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.onForeground()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    if (state is MainUiState.Checking) {
        LaunchScreen()
        return
    }
    MainContent(
        state = state,
        environment = environment,
        appearance = appearance,
        onAppearanceChange = viewModel::setAppearance,
        onRepair = viewModel::repair,
    )
}

/**
 * 内容区宽度 ≥1600dp 时采用 Material 3 双栏，否则切换为可滚动单栏；
 * 顶部叠加 safeDrawing 与 48dp 安全区，避免被车机状态栏或挖孔遮挡。
 */
@Composable
fun MainContent(
    state: MainUiState,
    environment: EnvironmentInfo?,
    appearance: AppearanceMode,
    onAppearanceChange: (AppearanceMode) -> Unit,
    onRepair: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val scheme = MaterialTheme.colorScheme
    val repairingState = state as? MainUiState.Repairing
    val failedState = state as? MainUiState.RepairFailed
    val baseState = when (state) {
        is MainUiState.Ready -> state.state
        is MainUiState.Repairing -> state.base
        is MainUiState.RepairFailed -> state.base
        MainUiState.Checking -> null
    }
    val repairing = repairingState != null
    val failed = failedState != null
    val repairNotice = (state as? MainUiState.Ready)?.repairNotice
    val restarting = repairingState?.restarting == true
    val verifying = repairingState?.verifying == true
    val portChecked = repairingState?.portChecked == true
    val activeIndex = repairingState?.activeIndex
    val activeReadback = repairingState?.activeReadback
    val results = repairingState?.results ?: failedState?.results.orEmpty()
    val verifiedNames = repairingState?.verifiedNames.orEmpty()
    val finalChecking = verifying && verifiedNames.size >= AdbFix.CONFIG_PROPERTIES.size
    val checks = buildMap {
        baseState?.checks?.forEach { put(it.property.name, it) }
        repairingState?.verifiedChecks?.forEach { put(it.key, it.value) }
    }
    val canRepair = baseState != null && !baseState.passed
    val insets = WindowInsets.safeDrawing.union(WindowInsets(top = 48.dp))

    Box(modifier.fillMaxSize().background(scheme.surface)) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(insets)
                .padding(start = 36.dp, end = 36.dp, bottom = 20.dp),
        ) {
            val wide = maxWidth >= 1600.dp
            Column(modifier = Modifier.fillMaxSize()) {
                TopBar()
                Spacer(Modifier.height(14.dp))
                if (wide) {
                    Row(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        horizontalArrangement = Arrangement.spacedBy(24.dp),
                    ) {
                        StatusPane(
                            state = baseState,
                            repairing = repairing,
                            failed = failed,
                            restartFailed = failedState?.restartFailed == true,
                            restarting = restarting,
                            verifying = verifying,
                            finalChecking = finalChecking,
                            portChecked = portChecked,
                            activeReadback = activeReadback,
                            repairNotice = repairNotice,
                            environment = environment,
                            appearance = appearance,
                            onAppearanceChange = onAppearanceChange,
                            onRepair = if (canRepair) onRepair else null,
                            modifier = Modifier.width(560.dp).fillMaxHeight(),
                        )
                        ConfigPane(
                            state = baseState,
                            results = results,
                            activeIndex = activeIndex,
                            attempting = repairing || failed,
                            restarting = restarting,
                            verifying = verifying,
                            failed = failed,
                            restartFailed = failedState?.restartFailed == true,
                            portChecked = portChecked,
                            activeReadback = activeReadback,
                            verifiedNames = verifiedNames,
                            checks = checks,
                            modifier = Modifier.weight(1f).fillMaxHeight(),
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        StatusPane(
                            state = baseState,
                            repairing = repairing,
                            failed = failed,
                            restartFailed = failedState?.restartFailed == true,
                            restarting = restarting,
                            verifying = verifying,
                            finalChecking = finalChecking,
                            portChecked = portChecked,
                            activeReadback = activeReadback,
                            repairNotice = repairNotice,
                            environment = environment,
                            appearance = appearance,
                            onAppearanceChange = onAppearanceChange,
                            onRepair = if (canRepair) onRepair else null,
                            modifier = Modifier.fillMaxWidth(),
                            compact = true,
                        )
                        ConfigPane(
                            state = baseState,
                            results = results,
                            activeIndex = activeIndex,
                            attempting = repairing || failed,
                            restarting = restarting,
                            verifying = verifying,
                            failed = failed,
                            restartFailed = failedState?.restartFailed == true,
                            portChecked = portChecked,
                            activeReadback = activeReadback,
                            verifiedNames = verifiedNames,
                            checks = checks,
                            modifier = Modifier.fillMaxWidth(),
                            compact = true,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TopBar() {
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
    }
}

@Preview(name = "adb修复 · 双栏 · 已监听（浅色）", widthDp = 1920, heightDp = 720, showBackground = true)
@Composable
private fun MainContentSuccessPreview() {
    AdbFixTheme(darkTheme = false) {
        MainContent(
            state = MainUiState.Ready(
                AdbFix.LiveState(
                    timestamp = "2026-12-24 16:36:38",
                    checks = AdbFix.CONFIG_PROPERTIES.map { AdbFix.PropCheck(it, it.value) },
                    listening = true,
                ),
            ),
            environment = EnvironmentInfo("Permissive", "1", "userdebug", "11"),
            appearance = AppearanceMode.Light,
            onAppearanceChange = {},
            onRepair = {},
        )
    }
}

@Preview(name = "adb修复 · 双栏 · 未监听（深色）", widthDp = 1920, heightDp = 720, showBackground = true)
@Composable
private fun MainContentFailurePreview() {
    AdbFixTheme(darkTheme = true) {
        MainContent(
            state = MainUiState.Ready(
                AdbFix.LiveState(
                    timestamp = "2026-12-24 16:49:30",
                    checks = AdbFix.CONFIG_PROPERTIES.mapIndexed { index, property ->
                        val actual = when (index) {
                            0 -> "true"
                            1 -> "tcp:5554"
                            else -> property.value
                        }
                        AdbFix.PropCheck(property, actual)
                    },
                    listening = false,
                ),
            ),
            environment = EnvironmentInfo("", "1", "userdebug", "11"),
            appearance = AppearanceMode.Dark,
            onAppearanceChange = {},
            onRepair = {},
        )
    }
}

@Preview(name = "adb修复 · 窄屏单栏（浅色）", widthDp = 900, heightDp = 720, showBackground = true)
@Composable
private fun MainContentCompactPreview() {
    AdbFixTheme(darkTheme = false) {
        val base = AdbFix.LiveState(
            timestamp = "2026-12-24 16:36:38",
            checks = AdbFix.CONFIG_PROPERTIES.map { AdbFix.PropCheck(it, it.value) },
            listening = false,
        )
        MainContent(
            state = MainUiState.Repairing(
                base = base,
                verifying = true,
                portChecked = true,
                activeReadback = AdbFix.VERIFIED_PROPERTIES.first().name,
            ),
            environment = EnvironmentInfo("Permissive", "1", "userdebug", "11"),
            appearance = AppearanceMode.Light,
            onAppearanceChange = {},
            onRepair = {},
        )
    }
}
