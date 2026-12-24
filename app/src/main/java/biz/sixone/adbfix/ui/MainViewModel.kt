package biz.sixone.adbfix.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import biz.sixone.adbfix.AdbFix
import biz.sixone.adbfix.EnvironmentInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface MainUiState {
    data object Running : MainUiState
    data class Finished(val result: AdbFix.Result) : MainUiState
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val _uiState = MutableStateFlow<MainUiState>(MainUiState.Running)
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    private val _environment = MutableStateFlow<EnvironmentInfo?>(null)

    /** 环境诊断信息；首次读取完成前为 null。 */
    val environment: StateFlow<EnvironmentInfo?> = _environment.asStateFlow()

    init {
        // 与原实现一致：打开界面即执行一次配置。
        apply()
    }

    fun apply() {
        _uiState.value = MainUiState.Running
        refreshEnvironment()
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { AdbFix.apply(getApplication()) }
            _uiState.value = MainUiState.Finished(result)
        }
    }

    private fun refreshEnvironment() {
        viewModelScope.launch {
            _environment.value = withContext(Dispatchers.IO) { AdbFix.probeEnvironment() }
        }
    }
}
