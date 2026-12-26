package biz.sixone.adbfix.ui

import biz.sixone.adbfix.AdbFix
import biz.sixone.adbfix.AdbRepair
import biz.sixone.adbfix.AppearanceMode
import biz.sixone.adbfix.ApplyProgress
import biz.sixone.adbfix.EnvironmentInfo
import biz.sixone.adbfix.data.AdbFixRepository
import biz.sixone.adbfix.data.AppSettingsRepository
import biz.sixone.adbfix.data.BackgroundRunState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private fun passedLiveState(timestamp: String): AdbFix.LiveState = AdbFix.LiveState(
    timestamp = timestamp,
    checks = AdbFix.CONFIG_PROPERTIES.map { AdbFix.PropCheck(it, it.value) },
    listening = true,
)

private fun liveState(
    timestamp: String,
    mismatches: Map<Int, String> = emptyMap(),
    listening: Boolean = true,
): AdbFix.LiveState = AdbFix.LiveState(
    timestamp = timestamp,
    checks = AdbFix.CONFIG_PROPERTIES.mapIndexed { index, property ->
        AdbFix.PropCheck(property, mismatches[index] ?: property.value)
    },
    listening = listening,
)

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val environment = EnvironmentInfo("Permissive", "1", "userdebug", "11")

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        BackgroundRunState.setRunning(false)
    }

    @After
    fun tearDown() {
        BackgroundRunState.setRunning(false)
        Dispatchers.resetMain()
    }

    @Test
    fun `initial inspection shows Checking then Ready with live state`() = runTest(dispatcher) {
        val state = passedLiveState("2026-12-24 12:00:00")
        val repository = FakeAdbFixRepository(environment, listOf(state))
        val viewModel = createViewModel(TestScope(dispatcher.scheduler), repository = repository)
        assertTrue(viewModel.uiState.value is MainUiState.Checking)

        runCurrent()
        val ready = viewModel.uiState.value as MainUiState.Ready
        assertEquals(state, ready.state)
        assertEquals(1, repository.inspectCalls)
    }

    @Test
    fun `inspection failure is logged and falls back to abnormal state`() = runTest(dispatcher) {
        val logs = mutableListOf<String>()
        val repository = FakeAdbFixRepository(
            environment,
            listOf(passedLiveState("2026-12-24 12:00:00")),
            inspectFailure = IllegalStateException("boom"),
        )
        val viewModel = createViewModel(
            TestScope(dispatcher.scheduler),
            repository = repository,
            log = { logs += it },
        )
        runCurrent()

        val ready = viewModel.uiState.value as MainUiState.Ready
        assertFalse(ready.state.passed)
        assertEquals(AdbFix.CONFIG_PROPERTIES.size, ready.state.checks.size)
        assertTrue(logs.any { it.contains("inspect failed") && it.contains("boom") })
    }

    @Test
    fun `environment is loaded into state`() = runTest(dispatcher) {
        val viewModel = createViewModel(TestScope(dispatcher.scheduler), environment = environment)
        runCurrent()
        assertEquals(environment, viewModel.environment.value)
    }

    @Test
    fun `foreground refreshes environment diagnostics`() = runTest(dispatcher) {
        val updated = EnvironmentInfo("Enforcing", "0", "user", "11")
        val repository = FakeAdbFixRepository(
            environment,
            listOf(passedLiveState("2026-12-24 12:00:00")),
        )
        val viewModel = createViewModel(TestScope(dispatcher.scheduler), repository = repository)
        runCurrent()
        assertEquals(environment, viewModel.environment.value)

        repository.nextEnvironment = updated
        viewModel.onForeground()
        runCurrent()
        assertEquals(updated, viewModel.environment.value)
        assertEquals(2, repository.environmentCalls)
    }

    @Test
    fun `waits for background receiver run before inspecting`() = runTest(dispatcher) {
        val state = passedLiveState("2026-12-24 12:00:00")
        val repository = FakeAdbFixRepository(environment, listOf(state))
        BackgroundRunState.setRunning(true)
        val viewModel = createViewModel(TestScope(dispatcher.scheduler), repository = repository)
        runCurrent()
        assertTrue(viewModel.uiState.value is MainUiState.Checking)
        assertEquals(0, repository.inspectCalls)

        BackgroundRunState.setRunning(false)
        runCurrent()
        val ready = viewModel.uiState.value as MainUiState.Ready
        assertEquals(state, ready.state)
        assertEquals(1, repository.inspectCalls)
    }

    @Test
    fun `foreground re-inspects silently and updates state`() = runTest(dispatcher) {
        val initial = passedLiveState("2026-12-24 12:00:00")
        val anomaly = liveState(
            timestamp = "2026-12-24 12:01:00",
            mismatches = mapOf(0 to "true"),
            listening = false,
        )
        val repository = FakeAdbFixRepository(environment, listOf(initial, anomaly))
        val viewModel = createViewModel(TestScope(dispatcher.scheduler), repository = repository)
        runCurrent()
        assertEquals(initial, (viewModel.uiState.value as MainUiState.Ready).state)

        viewModel.onForeground()
        assertTrue(viewModel.uiState.value is MainUiState.Ready)
        runCurrent()
        assertEquals(anomaly, (viewModel.uiState.value as MainUiState.Ready).state)
        assertEquals(2, repository.inspectCalls)
    }

    @Test
    fun `repair replays only abnormal properties then shows fresh live state`() = runTest(dispatcher) {
        val base = liveState(
            timestamp = "2026-12-24 12:00:00",
            mismatches = mapOf(0 to "true", 2 to "host"),
            listening = false,
        )
        val fresh = passedLiveState("2026-12-24 12:05:00")
        val repository = FakeAdbFixRepository(environment, listOf(base), repairResult = fresh)
        val viewModel = createViewModel(TestScope(dispatcher.scheduler), repository = repository)
        runCurrent()
        assertEquals(base, (viewModel.uiState.value as MainUiState.Ready).state)

        viewModel.repair()
        runCurrent()
        val first = viewModel.uiState.value as MainUiState.Repairing
        assertEquals(0, first.activeIndex)
        assertNull(first.results[0])

        advanceTimeBy(MIN_STEP)
        runCurrent()
        val second = viewModel.uiState.value as MainUiState.Repairing
        assertEquals(2, second.activeIndex)
        assertEquals(AdbFix.PropertyStatus.Success, second.results[0]?.status)
        assertNull(second.results[2])

        advanceUntilIdle()
        val ready = viewModel.uiState.value as MainUiState.Ready
        assertEquals(fresh, ready.state)
        assertNull(ready.repairNotice)
        assertEquals(0, repository.adbEnabledCalls)
        assertEquals(1, repository.repairCalls)
        assertEquals(
            listOf("persist.adb.local_init", "persist.vendor.bosch.usb2.mode"),
            repository.repairedProperties.map { it.name },
        )
    }

    @Test
    fun `repair shows restarting and verifying stages before fresh result`() = runTest(dispatcher) {
        val base = liveState(
            timestamp = "2026-12-24 12:00:00",
            mismatches = mapOf(0 to "true"),
            listening = false,
        )
        val fresh = passedLiveState("2026-12-24 12:05:00")
        val repository = FakeAdbFixRepository(environment, listOf(base), repairResult = fresh)
        val viewModel = createViewModel(TestScope(dispatcher.scheduler), repository = repository)
        runCurrent()

        viewModel.repair()
        runCurrent()
        assertEquals(0, (viewModel.uiState.value as MainUiState.Repairing).activeIndex)

        advanceTimeBy(MIN_STEP)
        runCurrent()
        val restarting = viewModel.uiState.value as MainUiState.Repairing
        assertTrue(restarting.restarting)
        assertNull(restarting.activeIndex)
        assertEquals(AdbFix.PropertyStatus.Success, restarting.results[0]?.status)

        advanceTimeBy(MIN_STEP)
        runCurrent()
        val verifying = viewModel.uiState.value as MainUiState.Repairing
        assertTrue(verifying.verifying)
        assertFalse(verifying.restarting)
        assertFalse(verifying.portChecked)

        advanceUntilIdle()
        assertEquals(fresh, (viewModel.uiState.value as MainUiState.Ready).state)
    }

    @Test
    fun `repair shows each readback step before final result`() = runTest(dispatcher) {
        val base = liveState(
            timestamp = "2026-12-24 12:00:00",
            mismatches = mapOf(0 to "true"),
            listening = false,
        )
        val fresh = passedLiveState("2026-12-24 12:05:00")
        val repository = FakeAdbFixRepository(environment, listOf(base), repairResult = fresh)
        val viewModel = createViewModel(TestScope(dispatcher.scheduler), repository = repository)
        runCurrent()

        viewModel.repair()
        runCurrent()
        advanceTimeBy(MIN_STEP)
        runCurrent()
        advanceTimeBy(MIN_STEP)
        runCurrent()
        advanceTimeBy(PORT_CHECK_STEP)
        runCurrent()
        val firstReadback = viewModel.uiState.value as MainUiState.Repairing
        assertTrue(firstReadback.portChecked)
        assertEquals(AdbFix.CONFIG_PROPERTIES[0].name, firstReadback.activeReadback)
        assertTrue(firstReadback.verifiedNames.isEmpty())

        advanceTimeBy(MIN_STEP)
        runCurrent()
        val secondReadback = viewModel.uiState.value as MainUiState.Repairing
        assertEquals(AdbFix.CONFIG_PROPERTIES[1].name, secondReadback.activeReadback)
        assertEquals(setOf(AdbFix.CONFIG_PROPERTIES[0].name), secondReadback.verifiedNames)

        advanceUntilIdle()
        assertEquals(fresh, (viewModel.uiState.value as MainUiState.Ready).state)
    }

    @Test
    fun `repair completing with port still down shows notice and checks adb switch`() = runTest(dispatcher) {
        val base = liveState(
            timestamp = "2026-12-24 12:00:00",
            mismatches = mapOf(0 to "true"),
            listening = false,
        )
        val stillDown = liveState(
            timestamp = "2026-12-24 12:05:00",
            listening = false,
        )
        val repository = FakeAdbFixRepository(environment, listOf(base), repairResult = stillDown)
        repository.adbEnabled = false
        val viewModel = createViewModel(TestScope(dispatcher.scheduler), repository = repository)
        runCurrent()

        viewModel.repair()
        advanceUntilIdle()

        val ready = viewModel.uiState.value as MainUiState.Ready
        assertEquals(stillDown, ready.state)
        assertEquals(RepairNotice(adbEnabled = false), ready.repairNotice)
        assertEquals(1, repository.adbEnabledCalls)

        // 回到前台重新检查后清除一次性提示。
        viewModel.onForeground()
        runCurrent()
        assertNull((viewModel.uiState.value as MainUiState.Ready).repairNotice)
    }

    @Test
    fun `repair config failure shows failed rows without re-inspecting`() = runTest(dispatcher) {
        val base = liveState(
            timestamp = "2026-12-24 12:00:00",
            mismatches = mapOf(0 to "true", 2 to "host"),
            listening = false,
        )
        val repository = FakeAdbFixRepository(environment, listOf(base), configFailure = true)
        val viewModel = createViewModel(TestScope(dispatcher.scheduler), repository = repository)
        runCurrent()

        viewModel.repair()
        advanceUntilIdle()
        val failed = viewModel.uiState.value as MainUiState.RepairFailed
        assertEquals(base, failed.base)
        assertEquals(AdbFix.PropertyStatus.Failed, failed.results[0]?.status)
        assertEquals(AdbFix.PropertyStatus.Success, failed.results[2]?.status)
        assertFalse(failed.restartFailed)
        assertEquals(1, repository.repairCalls)
        assertEquals(1, repository.inspectCalls)
        assertEquals(
            listOf("persist.adb.local_init", "persist.vendor.bosch.usb2.mode"),
            repository.repairedProperties.map { it.name },
        )
    }

    @Test
    fun `repair restart failure keeps written rows and marks restart failed`() = runTest(dispatcher) {
        val base = liveState(
            timestamp = "2026-12-24 12:00:00",
            mismatches = mapOf(0 to "true"),
            listening = false,
        )
        val repository = FakeAdbFixRepository(environment, listOf(base), restartFailure = true)
        val viewModel = createViewModel(TestScope(dispatcher.scheduler), repository = repository)
        runCurrent()

        viewModel.repair()
        advanceUntilIdle()
        val failed = viewModel.uiState.value as MainUiState.RepairFailed
        assertEquals(AdbFix.PropertyStatus.Success, failed.results[0]?.status)
        assertTrue(failed.restartFailed)
        assertEquals(1, repository.inspectCalls)
    }

    @Test
    fun `repair is ignored when current state is healthy`() = runTest(dispatcher) {
        val base = passedLiveState("2026-12-24 12:00:00")
        val repository = FakeAdbFixRepository(environment, listOf(base))
        val viewModel = createViewModel(TestScope(dispatcher.scheduler), repository = repository)
        runCurrent()

        viewModel.repair()
        advanceUntilIdle()
        assertEquals(0, repository.repairCalls)
        assertEquals(base, (viewModel.uiState.value as MainUiState.Ready).state)
    }

    @Test
    fun `repair failure logs and falls back to a fresh inspection`() = runTest(dispatcher) {
        val base = liveState(
            timestamp = "2026-12-24 12:00:00",
            mismatches = mapOf(1 to "5554"),
            listening = false,
        )
        val fallback = liveState(
            timestamp = "2026-12-24 12:05:00",
            mismatches = mapOf(1 to "5554"),
            listening = false,
        )
        val logs = mutableListOf<String>()
        val repository = FakeAdbFixRepository(
            environment,
            listOf(base, fallback),
            repairFailure = IllegalStateException("repair boom"),
        )
        val viewModel = createViewModel(
            TestScope(dispatcher.scheduler),
            repository = repository,
            log = { logs += it },
        )
        runCurrent()
        assertEquals(base, (viewModel.uiState.value as MainUiState.Ready).state)

        viewModel.repair()
        advanceUntilIdle()
        assertEquals(fallback, (viewModel.uiState.value as MainUiState.Ready).state)
        assertEquals(1, repository.repairCalls)
        assertEquals(2, repository.inspectCalls)
        assertTrue(logs.any { it.contains("repair failed") && it.contains("repair boom") })
    }

    @Test
    fun `appearance defaults to follow system and persists changes`() = runTest(dispatcher) {
        val settings = FakeSettings()
        val viewModel = createViewModel(TestScope(dispatcher.scheduler), settings = settings)
        runCurrent()
        assertEquals(AppearanceMode.FollowSystem, viewModel.appearance.value)

        viewModel.setAppearance(AppearanceMode.Dark)
        runCurrent()
        assertEquals(AppearanceMode.Dark, settings.current.value)
        assertEquals(AppearanceMode.Dark, viewModel.appearance.value)
    }

    private fun createViewModel(
        scope: TestScope,
        environment: EnvironmentInfo = this.environment,
        settings: FakeSettings = FakeSettings(),
        repository: AdbFixRepository? = null,
        log: (String) -> Unit = {},
    ): MainViewModel = MainViewModel(
        adbFix = repository ?: FakeAdbFixRepository(environment, listOf(passedLiveState("2026-12-24 12:00:00"))),
        settings = settings,
        ioDispatcher = dispatcher,
        nowMs = { scope.testScheduler.currentTime },
        log = log,
    )

    private class FakeAdbFixRepository(
        private val environment: EnvironmentInfo,
        inspectStates: List<AdbFix.LiveState>,
        private val repairResult: AdbFix.LiveState = passedLiveState("2026-12-24 12:05:00"),
        private val inspectFailure: Throwable? = null,
        private val repairFailure: Throwable? = null,
        private val configFailure: Boolean = false,
        private val restartFailure: Boolean = false,
    ) : AdbFixRepository {
        private val inspectQueue = ArrayDeque(inspectStates)
        var inspectCalls = 0
            private set
        var repairCalls = 0
            private set
        var environmentCalls = 0
            private set
        var adbEnabledCalls = 0
            private set
        var nextEnvironment: EnvironmentInfo? = null
        var adbEnabled: Boolean? = null
        val repairedProperties = mutableListOf<AdbFix.Property>()

        override fun inspect(): AdbFix.LiveState {
            inspectCalls++
            inspectFailure?.let { throw it }
            return if (inspectQueue.size > 1) inspectQueue.removeFirst() else inspectQueue.firstOrNull() ?: AdbFix.failedState()
        }

        override fun repair(state: AdbFix.LiveState, onProgress: (ApplyProgress) -> Unit): AdbFix.RepairOutcome {
            repairCalls++
            val properties = AdbRepair.propertiesToRetry(state)
            repairedProperties += properties
            repairFailure?.let { throw it }
            val results = properties.mapIndexed { position, property ->
                val index = AdbFix.CONFIG_PROPERTIES.indexOf(property)
                onProgress(ApplyProgress.PropertyStarted(index, property))
                val succeeds = !(configFailure && position == 0)
                val result = AdbFix.PropertyResult(
                    property = property,
                    exitCode = if (succeeds) 0 else 1,
                    status = if (succeeds) AdbFix.PropertyStatus.Success else AdbFix.PropertyStatus.Failed,
                )
                onProgress(ApplyProgress.PropertyFinished(index, result))
                result
            }
            if (results.any { !it.succeeded }) {
                return AdbFix.RepairOutcome.Failed(results, restart = null)
            }
            onProgress(ApplyProgress.RestartStarted)
            val restartResult = AdbFix.PropertyResult(
                property = AdbFix.RESTART_ACTION,
                exitCode = if (restartFailure) 1 else 0,
                status = if (restartFailure) AdbFix.PropertyStatus.Failed else AdbFix.PropertyStatus.Success,
            )
            onProgress(ApplyProgress.RestartFinished(restartResult))
            if (restartFailure) {
                return AdbFix.RepairOutcome.Failed(results, restart = restartResult)
            }
            onProgress(ApplyProgress.VerificationStarted)
            onProgress(ApplyProgress.PortCheckStarted)
            onProgress(ApplyProgress.PortChecked(listening = repairResult.listening, attempts = 1))
            AdbFix.CONFIG_PROPERTIES.forEach { property ->
                onProgress(ApplyProgress.ReadbackStarted(property))
                onProgress(ApplyProgress.ReadbackFinished(AdbFix.PropCheck(property, property.value)))
            }
            return AdbFix.RepairOutcome.Completed(repairResult)
        }

        override fun probeEnvironment(): EnvironmentInfo {
            environmentCalls++
            val next = nextEnvironment
            if (next != null) {
                nextEnvironment = null
                return next
            }
            return environment
        }

        override fun probeAdbEnabled(): Boolean? {
            adbEnabledCalls++
            return adbEnabled
        }
    }

    private class FakeSettings : AppSettingsRepository {
        val current = MutableStateFlow(AppearanceMode.FollowSystem)
        override val appearance: Flow<AppearanceMode> = current
        override suspend fun setAppearance(mode: AppearanceMode) {
            current.value = mode
        }
    }

    private companion object {
        const val MIN_STEP = 150L
        const val PORT_CHECK_STEP = 400L
    }
}
