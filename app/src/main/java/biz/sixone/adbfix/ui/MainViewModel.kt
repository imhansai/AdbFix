package biz.sixone.adbfix.ui

import android.content.Context
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import biz.sixone.adbfix.AdbFix
import biz.sixone.adbfix.AppearanceMode
import biz.sixone.adbfix.ApplyProgress
import biz.sixone.adbfix.EnvironmentInfo
import biz.sixone.adbfix.data.AdbFixRepository
import biz.sixone.adbfix.data.AppSettingsRepository
import biz.sixone.adbfix.data.BackgroundRunState
import biz.sixone.adbfix.data.DataStoreAppSettingsRepository
import biz.sixone.adbfix.data.DefaultAdbFixRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 最近一次修复完成后端口仍未恢复的提示；仅当前会话有效，不持久化。 */
data class RepairNotice(val adbEnabled: Boolean?)

sealed interface MainUiState {
    /** 正在首次实时检查当前状态。 */
    data object Checking : MainUiState

    /** 当前实时检查结果；[repairNotice] 仅在刚结束的修复未恢复端口时存在。 */
    data class Ready(
        val state: AdbFix.LiveState,
        val repairNotice: RepairNotice? = null,
    ) : MainUiState

    /** 正在修复异常项；[base] 为修复前的状态，供未重试行与说明使用。 */
    data class Repairing(
        val base: AdbFix.LiveState,
        val results: List<AdbFix.PropertyResult?> = List(AdbFix.CONFIG_PROPERTIES.size) { null },
        val activeIndex: Int? = null,
        val restarting: Boolean = false,
        val verifying: Boolean = false,
        val portChecked: Boolean = false,
        val activeReadback: String? = null,
        val verifiedChecks: Map<String, AdbFix.PropCheck> = emptyMap(),
        val verifiedNames: Set<String> = emptySet(),
    ) : MainUiState

    /** 修复在配置或重启阶段失败；未进入回读，保留本次命令结果供界面展示。 */
    data class RepairFailed(
        val base: AdbFix.LiveState,
        val results: List<AdbFix.PropertyResult?> = List(AdbFix.CONFIG_PROPERTIES.size) { null },
        val restartFailed: Boolean = false,
    ) : MainUiState
}

class MainViewModel(
    private val adbFix: AdbFixRepository,
    private val settings: AppSettingsRepository,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val nowMs: () -> Long = { System.nanoTime() / 1_000_000 },
    private val log: (String) -> Unit = {},
) : ViewModel() {
    private var inspectJob: Job? = null
    private var repairJob: Job? = null
    private var environmentJob: Job? = null

    private val _uiState = MutableStateFlow<MainUiState>(MainUiState.Checking)
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private val _environment = MutableStateFlow<EnvironmentInfo?>(null)

    /** 首次读取完成前为 null。 */
    val environment: StateFlow<EnvironmentInfo?> = _environment.asStateFlow()

    val appearance: StateFlow<AppearanceMode> = settings.appearance
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppearanceMode.FollowSystem)

    init {
        refreshEnvironment()
        startInspect()
    }

    /** 每次回到前台并行刷新环境诊断并静默复查；修复进行中时忽略。 */
    fun onForeground() {
        if (_uiState.value is MainUiState.Repairing) return
        refreshEnvironment()
        if (inspectJob?.isActive == true) return
        startInspect(keepCurrent = true)
    }

    private fun startInspect(keepCurrent: Boolean = false) {
        if (inspectJob?.isActive == true) return
        if (!keepCurrent) _uiState.value = MainUiState.Checking
        val job = viewModelScope.launch {
            try {
                // 同进程开机任务尚未结束时先等待，避免读到重启中的中间状态。
                BackgroundRunState.running.first { !it }
                val inspected = withContext(ioDispatcher) { adbFix.inspect() }
                _uiState.value = MainUiState.Ready(inspected)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                log("inspect failed: $t")
                _uiState.value = MainUiState.Ready(AdbFix.failedState())
            } finally {
                if (inspectJob === coroutineContext[Job]) inspectJob = null
            }
        }
        inspectJob = job
    }

    /** 只修复当前实时状态中的异常项；状态正常时忽略。 */
    fun repair() {
        val base = when (val current = _uiState.value) {
            is MainUiState.Ready -> current.state
            is MainUiState.RepairFailed -> current.base
            else -> return
        }
        if (base.passed) return
        if (repairJob?.isActive == true) return
        inspectJob?.cancel()
        inspectJob = null
        startRepair(base)
    }

    private fun startRepair(base: AdbFix.LiveState) {
        _uiState.value = MainUiState.Repairing(base)
        val job = viewModelScope.launch {
            try {
                val events = Channel<ApplyProgress>(Channel.UNLIMITED)
                val resultDeferred = async(ioDispatcher) {
                    try {
                        Result.success(adbFix.repair(base) { event -> events.trySend(event) })
                    } catch (t: Throwable) {
                        Result.failure(t)
                    } finally {
                        events.close()
                    }
                }
                // 按顺序回放进度；真机执行很快，保证每一步至少展示 MIN_STEP_MS 便于看清。
                var startedAt = 0L
                for (event in events) {
                    when (event) {
                        is ApplyProgress.PropertyStarted -> {
                            startedAt = nowMs()
                            updateRepairing { state ->
                                val updated = state.results.toMutableList()
                                if (event.index in updated.indices) updated[event.index] = null
                                state.copy(results = updated, activeIndex = event.index)
                            }
                        }

                        is ApplyProgress.PropertyFinished -> {
                            delayUntil(startedAt, MIN_STEP_MS)
                            updateRepairing { state ->
                                val updated = state.results.toMutableList()
                                if (event.index in updated.indices) updated[event.index] = event.result
                                state.copy(results = updated, activeIndex = null)
                            }
                        }

                        ApplyProgress.RestartStarted -> {
                            startedAt = nowMs()
                            updateRepairing {
                                it.copy(activeIndex = null, restarting = true, verifying = false)
                            }
                        }

                        is ApplyProgress.RestartFinished -> {
                            delayUntil(startedAt, MIN_STEP_MS)
                            updateRepairing { it.copy(restarting = false) }
                        }

                        ApplyProgress.VerificationStarted -> updateRepairing {
                            it.copy(
                                activeIndex = null,
                                restarting = false,
                                verifying = true,
                                verifiedChecks = emptyMap(),
                                verifiedNames = emptySet(),
                            )
                        }

                        ApplyProgress.PortCheckStarted -> {
                            startedAt = nowMs()
                            updateRepairing { it.copy(verifying = true, portChecked = false) }
                        }

                        is ApplyProgress.PortChecked -> {
                            delayUntil(startedAt, MIN_PORT_CHECK_MS)
                            updateRepairing { it.copy(portChecked = true) }
                        }

                        is ApplyProgress.ReadbackStarted -> {
                            startedAt = nowMs()
                            updateRepairing { it.copy(activeReadback = event.property.name) }
                        }

                        is ApplyProgress.ReadbackFinished -> {
                            delayUntil(startedAt, MIN_STEP_MS)
                            updateRepairing { state ->
                                state.copy(
                                    activeReadback = null,
                                    verifiedChecks = state.verifiedChecks + (event.check.property.name to event.check),
                                    verifiedNames = state.verifiedNames + event.check.property.name,
                                )
                            }
                        }
                    }
                }
                val outcome = resultDeferred.await()
                val repairOutcome = outcome.getOrNull()
                if (repairOutcome != null) {
                    when (repairOutcome) {
                        is AdbFix.RepairOutcome.Completed -> {
                            val notice = if (repairOutcome.state.listening) {
                                null
                            } else {
                                RepairNotice(adbEnabled = probeAdbEnabled())
                            }
                            _uiState.value = MainUiState.Ready(repairOutcome.state, notice)
                        }

                        is AdbFix.RepairOutcome.Failed -> {
                            val fullResults = List<AdbFix.PropertyResult?>(AdbFix.CONFIG_PROPERTIES.size) {
                                null
                            }.toMutableList()
                            repairOutcome.results.forEach { result ->
                                val index = AdbFix.CONFIG_PROPERTIES.indexOfFirst {
                                    it.name == result.property.name
                                }
                                if (index >= 0) fullResults[index] = result
                            }
                            _uiState.value = MainUiState.RepairFailed(
                                base = base,
                                results = fullResults,
                                restartFailed = repairOutcome.restart != null,
                            )
                        }
                    }
                } else {
                    val error = outcome.exceptionOrNull() ?: IllegalStateException("unknown error")
                    log("repair failed: $error")
                    val fallback = try {
                        withContext(ioDispatcher) { adbFix.inspect() }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        log("inspect after repair failed: $t")
                        AdbFix.failedState()
                    }
                    _uiState.value = MainUiState.Ready(fallback)
                }
            } finally {
                if (repairJob === coroutineContext[Job]) repairJob = null
            }
        }
        repairJob = job
    }

    fun setAppearance(mode: AppearanceMode) {
        viewModelScope.launch {
            try {
                settings.setAppearance(mode)
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                log("setAppearance failed: $t")
            }
        }
    }

    private fun updateRepairing(transform: (MainUiState.Repairing) -> MainUiState.Repairing) {
        _uiState.update { state -> if (state is MainUiState.Repairing) transform(state) else state }
    }

    private suspend fun delayUntil(startedAt: Long, minMs: Long) {
        val remaining = minMs - (nowMs() - startedAt)
        if (remaining > 0) delay(remaining)
    }

    private fun refreshEnvironment() {
        if (environmentJob?.isActive == true) return
        val job = viewModelScope.launch {
            try {
                _environment.value = withContext(ioDispatcher) { adbFix.probeEnvironment() }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                // 探测失败时保留上次有效结果，避免界面闪烁为未知。
                log("probe environment failed: $t")
            } finally {
                if (environmentJob === coroutineContext[Job]) environmentJob = null
            }
        }
        environmentJob = job
    }

    private suspend fun probeAdbEnabled(): Boolean? = try {
        withContext(ioDispatcher) { adbFix.probeAdbEnabled() }
    } catch (e: CancellationException) {
        throw e
    } catch (t: Throwable) {
        log("probe adb_enabled failed: $t")
        null
    }

    companion object {
        private const val MIN_STEP_MS = 150L
        private const val MIN_PORT_CHECK_MS = 400L

        fun factory(context: Context): ViewModelProvider.Factory {
            val appContext = context.applicationContext
            return object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = MainViewModel(
                    adbFix = DefaultAdbFixRepository(appContext),
                    settings = DataStoreAppSettingsRepository(appContext),
                    log = { message -> Log.e(AdbFix.TAG, message) },
                ) as T
            }
        }
    }
}
