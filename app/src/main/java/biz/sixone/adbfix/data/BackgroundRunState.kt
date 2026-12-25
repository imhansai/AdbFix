package biz.sixone.adbfix.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** 同进程内 BootReceiver 正在执行配置；界面进入时等待其完成再实时检查，避免读到重启中的中间状态。 */
object BackgroundRunState {
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running.asStateFlow()

    fun setRunning(value: Boolean) {
        _running.value = value
    }
}
