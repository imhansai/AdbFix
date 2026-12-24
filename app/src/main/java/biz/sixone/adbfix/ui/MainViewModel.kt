package biz.sixone.adbfix.ui

import android.app.Application
import android.content.Context
import android.os.SystemClock
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import biz.sixone.adbfix.AdbFix
import biz.sixone.adbfix.ApplyProgress
import biz.sixone.adbfix.EnvironmentInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface MainUiState {
    /** 执行中；[activeIndex] 为当前写入的配置项，[activeReadback] 为当前回读的属性名。 */
    data class Running(
        val results: List<AdbFix.PropertyResult?> = List(AdbFix.PROPERTIES.size) { null },
        val activeIndex: Int? = null,
        val verifying: Boolean = false,
        val portChecked: Boolean = false,
        val activeReadback: String? = null,
        val checks: Map<String, AdbFix.PropCheck> = emptyMap(),
    ) : MainUiState

    data class Finished(val result: AdbFix.Result) : MainUiState
}

/** 应用外观设置，[key] 用于 SharedPreferences 持久化。 */
enum class AppearanceMode(val key: String) {
    FollowSystem("system"),
    Light("light"),
    Dark("dark");

    companion object {
        fun fromKey(key: String?): AppearanceMode =
            entries.firstOrNull { it.key == key } ?: FollowSystem
    }
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = application.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private var playbackJob: Job? = null

    private val _uiState = MutableStateFlow<MainUiState>(MainUiState.Running())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private val _environment = MutableStateFlow<EnvironmentInfo?>(null)

    /** 首次读取完成前为 null。 */
    val environment: StateFlow<EnvironmentInfo?> = _environment.asStateFlow()

    private val _appearance = MutableStateFlow(
        AppearanceMode.fromKey(prefs.getString(KEY_APPEARANCE, null)),
    )
    val appearance: StateFlow<AppearanceMode> = _appearance.asStateFlow()

    init {
        apply()
    }

    fun apply() {
        playbackJob?.cancel()
        _uiState.value = MainUiState.Running()
        refreshEnvironment()
        playbackJob = viewModelScope.launch {
            val events = Channel<ApplyProgress>(Channel.UNLIMITED)
            val resultDeferred = async(Dispatchers.IO) {
                try {
                    AdbFix.apply(getApplication()) { event -> events.trySend(event) }
                } finally {
                    events.close()
                }
            }
            // 按顺序回放进度；真机执行很快，保证每一步至少展示 MIN_STEP_MS 便于看清。
            var startedAt = 0L
            for (event in events) {
                when (event) {
                    is ApplyProgress.PropertyStarted -> {
                        startedAt = SystemClock.uptimeMillis()
                        updateRunning { it.copy(activeIndex = event.index) }
                    }

                    is ApplyProgress.PropertyFinished -> {
                        delayUntil(startedAt, MIN_STEP_MS)
                        updateRunning { state ->
                            val updated = state.results.toMutableList()
                            updated[event.index] = event.result
                            state.copy(results = updated, activeIndex = null)
                        }
                    }

                    ApplyProgress.VerificationStarted -> updateRunning {
                        it.copy(activeIndex = null, verifying = true)
                    }

                    ApplyProgress.PortCheckStarted -> {
                        startedAt = SystemClock.uptimeMillis()
                        updateRunning { it.copy(verifying = true, portChecked = false) }
                    }

                    is ApplyProgress.PortChecked -> {
                        delayUntil(startedAt, MIN_PORT_CHECK_MS)
                        updateRunning { it.copy(portChecked = true) }
                    }

                    is ApplyProgress.ReadbackStarted -> {
                        startedAt = SystemClock.uptimeMillis()
                        updateRunning { it.copy(activeReadback = event.property.name) }
                    }

                    is ApplyProgress.ReadbackFinished -> {
                        delayUntil(startedAt, MIN_STEP_MS)
                        updateRunning { state ->
                            state.copy(
                                activeReadback = null,
                                checks = state.checks + (event.check.property.name to event.check),
                            )
                        }
                    }
                }
            }
            _uiState.value = MainUiState.Finished(resultDeferred.await())
        }
    }

    fun setAppearance(mode: AppearanceMode) {
        _appearance.value = mode
        prefs.edit().putString(KEY_APPEARANCE, mode.key).apply()
    }

    private fun updateRunning(transform: (MainUiState.Running) -> MainUiState.Running) {
        _uiState.update { state -> if (state is MainUiState.Running) transform(state) else state }
    }

    private suspend fun delayUntil(startedAt: Long, minMs: Long) {
        val remaining = minMs - (SystemClock.uptimeMillis() - startedAt)
        if (remaining > 0) delay(remaining)
    }

    private fun refreshEnvironment() {
        viewModelScope.launch {
            _environment.value = withContext(Dispatchers.IO) { AdbFix.probeEnvironment() }
        }
    }

    private companion object {
        const val PREFS_NAME = "adbfix_prefs"
        const val KEY_APPEARANCE = "appearance"
        const val MIN_STEP_MS = 150L
        const val MIN_PORT_CHECK_MS = 400L
    }
}
