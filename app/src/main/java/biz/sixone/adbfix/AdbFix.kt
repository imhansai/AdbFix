package biz.sixone.adbfix

import android.content.Context
import android.util.Log
import java.io.File

/**
 * ADB 5555 持久化门面：常量、数据模型与日志；执行流程见 [AdbFixEngine]。
 *
 * 实车结论（25 款星越L，Android 11 / userdebug / Permissive）：
 * - persist.adb.local_init 必须是 `local_init_enable`（写成 true/1 无效）；
 * - service.adb.listen_addrs 不跨重启，需每次开机重放并 `ctl.restart adbd`；
 * - 车机 ro.debuggable=1 且 SELinux Permissive，普通应用可直接 setprop，无需 root。
 */
object AdbFix {
    const val TAG = "AdbFix"

    /** adbd 需要监听的 TCP 端口。 */
    const val TARGET_PORT = 5555

    private const val LOG_FILE = "adbfix.log"

    private var rollingLog: RollingLogFile? = null

    /** 一条系统属性写入（name=value）。 */
    data class Property(val name: String, val value: String)

    /** 单条命令对用户展示的结果分类；原始返回码只写日志。 */
    enum class PropertyStatus { Success, Failed, Timeout, Skipped }

    /** 单条属性的执行结果；[status] 由 [AdbFixEngine] 按失败原因归类。 */
    data class PropertyResult(
        val property: Property,
        val exitCode: Int,
        val output: String = "",
        val status: PropertyStatus,
    ) {
        val succeeded: Boolean get() = exitCode == 0
    }

    /** 执行后回读的一条关键属性。 */
    data class PropCheck(
        val property: Property,
        val actual: String,
    ) {
        val passed: Boolean get() = actual == property.value
    }

    /** 执行后自检：端口监听 + 关键属性回读。 */
    data class Verification(
        val listening: Boolean,
        val attempts: Int,
        val elapsedMs: Long,
        val checks: List<PropCheck>,
    ) {
        val passed: Boolean get() = listening && checks.all { it.passed }
    }

    /** 一次完整配置的结果。 */
    data class Result(
        val timestamp: String,
        val results: List<PropertyResult>,
        val verification: Verification,
    ) {
        /** 12 条命令是否全部 rc=0。 */
        val commandsSucceeded: Boolean get() = results.all { it.succeeded }

        /** 命令全部成功且自检通过。 */
        val succeeded: Boolean get() = commandsSucceeded && verification.passed
    }

    /** 按执行顺序排列；`ctl.restart adbd` 必须最后。 */
    val PROPERTIES: List<Property> = listOf(
        Property("persist.adb.local_init", "local_init_enable"),
        Property("persist.adb.tcp.port", "5555"),
        Property("persist.adb.tcpip", "5555"),
        Property("persist.service.adb.button.visible", "ON"),
        Property("persist.vendor.bosch.usb2.mode", "peripheral"),
        Property("persist.sv.debug.adb_enable", "1"),
        Property("persist.sv.enable_adb_install", "1"),
        Property("persist.sys.usb.config", "diag,adb"),
        Property("persist.vendor.usb.config", "diag,adb"),
        Property("service.adb.listen_addrs", "tcp:5555"),
        Property("service.adb.tcp.port", "5555"),
        Property("ctl.restart", "adbd"),
    )

    /** 自检回读的关键属性，须与 [PROPERTIES] 中对应条目一致。 */
    val VERIFIED_PROPERTIES: List<Property> = listOf(
        Property("persist.adb.local_init", "local_init_enable"),
        Property("service.adb.listen_addrs", "tcp:5555"),
    )

    /** 生成 setprop 的 argv。 */
    fun command(property: Property): List<String> =
        listOf(AdbFixEngine.SETPROP, property.name, property.value)

    /** 判断 `ss -ltn` 输出中是否有该端口的监听套接字；不误匹配 `:55550`、`:15555`。 */
    fun isPortListening(ssOutput: String, port: Int = TARGET_PORT): Boolean =
        Regex(""":$port(?=\s|$)""").containsMatchIn(ssOutput)

    /** 阻塞执行一次完整配置，调用方需在 IO 线程；[onProgress] 按执行顺序逐条回调进度。 */
    @Synchronized
    fun apply(context: Context, onProgress: (ApplyProgress) -> Unit = {}): Result {
        val app = context.applicationContext
        return AdbFixEngine(
            runner = ProcessCommandRunner(),
            log = { line -> log(app, line) },
            onProgress = onProgress,
        ).apply()
    }

    /** 阻塞读取环境诊断，调用方需在 IO 线程。 */
    fun probeEnvironment(): EnvironmentInfo = EnvironmentProbe(ProcessCommandRunner()).probe()

    @Synchronized
    private fun log(context: Context, line: String) {
        Log.i(TAG, line)
        try {
            val rolling = rollingLog ?: RollingLogFile(File(context.filesDir, LOG_FILE))
                .also { rollingLog = it }
            rolling.append(line)
        } catch (ignored: Throwable) {
            // 日志写入失败不影响配置。
        }
    }
}

/** 一次配置的执行进度：逐条属性开始/结束，以及验证阶段（端口探测 + 回读关键属性）的逐步进度。 */
sealed interface ApplyProgress {
    data class PropertyStarted(val index: Int, val property: AdbFix.Property) : ApplyProgress
    data class PropertyFinished(val index: Int, val result: AdbFix.PropertyResult) : ApplyProgress
    data object VerificationStarted : ApplyProgress
    data object PortCheckStarted : ApplyProgress
    data class PortChecked(val listening: Boolean, val attempts: Int) : ApplyProgress
    data class ReadbackStarted(val property: AdbFix.Property) : ApplyProgress
    data class ReadbackFinished(val check: AdbFix.PropCheck) : ApplyProgress
}
