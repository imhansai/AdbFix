package biz.sixone.adbfix.data

import android.content.Context
import biz.sixone.adbfix.AdbFix
import biz.sixone.adbfix.ApplyProgress
import biz.sixone.adbfix.EnvironmentInfo

/** 实时检查、修复与环境探测的入口，便于测试替换。 */
interface AdbFixRepository {
    fun inspect(): AdbFix.LiveState
    fun repair(state: AdbFix.LiveState, onProgress: (ApplyProgress) -> Unit): AdbFix.RepairOutcome
    fun probeEnvironment(): EnvironmentInfo

    /** 端口未恢复时按需读取系统 ADB 总开关；未知返回 null。 */
    fun probeAdbEnabled(): Boolean?
}

class DefaultAdbFixRepository(context: Context) : AdbFixRepository {
    private val appContext = context.applicationContext

    override fun inspect(): AdbFix.LiveState = AdbFix.inspect(appContext)

    override fun repair(
        state: AdbFix.LiveState,
        onProgress: (ApplyProgress) -> Unit,
    ): AdbFix.RepairOutcome = AdbFix.repair(appContext, state, onProgress)

    override fun probeEnvironment(): EnvironmentInfo = AdbFix.probeEnvironment()

    override fun probeAdbEnabled(): Boolean? = AdbFix.probeAdbEnabled()
}
