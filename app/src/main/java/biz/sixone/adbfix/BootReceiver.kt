package biz.sixone.adbfix

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import biz.sixone.adbfix.data.BackgroundRunState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** 开机（BOOT_COMPLETED）、覆盖安装（MY_PACKAGE_REPLACED）或手动广播时重放 5555 配置。 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action
        if (action !in HANDLED_ACTIONS) {
            Log.i(AdbFix.TAG, "BootReceiver ignored action=$action")
            return
        }
        Log.i(AdbFix.TAG, "BootReceiver action=$action")
        // goAsync 让进程在 onReceive 返回后仍存活到配置完成；先置位，避免界面抢先开始检查。
        val pendingResult = goAsync()
        BackgroundRunState.setRunning(true)
        receiverScope.launch {
            try {
                AdbFix.apply(context.applicationContext)
            } catch (t: Throwable) {
                Log.e(AdbFix.TAG, "BootReceiver apply failed", t)
            } finally {
                BackgroundRunState.setRunning(false)
                pendingResult.finish()
            }
        }
    }

    companion object {
        /** 接收器生命周期短于任务，需要独立作用域配合 goAsync。 */
        private val receiverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        /** 手动触发用的自定义广播，需与 AndroidManifest.xml 中 intent-filter 保持一致。 */
        const val ACTION_APPLY = "biz.sixone.adbfix.action.APPLY"

        private val HANDLED_ACTIONS = setOf(
            Intent.ACTION_BOOT_COMPLETED,
            Intent.ACTION_MY_PACKAGE_REPLACED,
            ACTION_APPLY,
        )
    }
}
