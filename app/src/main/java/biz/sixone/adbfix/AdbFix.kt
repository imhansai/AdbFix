package biz.sixone.adbfix

import android.content.Context
import android.util.Log
import java.io.File

/**
 * 把车机 adbd 配置为监听 tcp:5555（ADB over TCP）。
 *
 * 实车结论（2025 款星越L，Android 11 / userdebug / SELinux Permissive）：
 * - persist.adb.local_init 必须是魔法字符串 local_init_enable，写成 true/1 均无效；
 * - service.adb.listen_addrs 不跨重启，需要每次开机重放，再 ctl.restart adbd 生效；
 * - 车机 ro.debuggable=1 且 SELinux Permissive，普通应用即可 setprop，无需 root。
 *
 * 本对象是面向应用的常量与数据模型门面；执行流程在 [AdbFixEngine]，真实进程调用在 [ProcessCommandRunner]。
 */
object AdbFix {
    const val TAG = "AdbFix"

    /** adbd 需要监听的 TCP 端口（ADB over TCP）。 */
    const val TARGET_PORT = 5555

    private const val LOG_FILE = "adbfix.log"

    /** 日志文件句柄按进程缓存；写入上限由 [RollingLogFile] 保证（默认 64 KB + 1 份 64 KB 归档）。 */
    @Volatile
    private var rollingLog: RollingLogFile? = null

    /** 一条系统属性写入，按 name=value 表示。 */
    data class Property(val name: String, val value: String)

    /** 单条命令对用户展示的结果分类；原始返回码只留在日志里供排查。 */
    enum class PropertyStatus { Success, Failed, Timeout, Skipped }

    /** 单条属性的执行结果。 */
    data class PropertyResult(
        val property: Property,
        val exitCode: Int,
        val output: String = "",
    ) {
        val succeeded: Boolean get() = exitCode == 0

        /** 由返回码与引擎写入的失败说明推导出的人读状态。 */
        val status: PropertyStatus
            get() = when {
                succeeded -> PropertyStatus.Success
                output.startsWith("skipped:") -> PropertyStatus.Skipped
                output.startsWith("timeout") -> PropertyStatus.Timeout
                else -> PropertyStatus.Failed
            }
    }

    /** 执行后回读的一条关键属性。 */
    data class PropCheck(
        val property: Property,
        val actual: String,
    ) {
        val passed: Boolean get() = actual == property.value
    }

    /** 执行后自检结果：端口是否在监听，以及关键属性回读是否与预期一致。 */
    data class Verification(
        val listening: Boolean,
        val attempts: Int,
        val elapsedMs: Long,
        val checks: List<PropCheck>,
    ) {
        val passed: Boolean get() = listening && checks.all { it.passed }
    }

    /** 一次完整配置的结果：12 条命令的执行情况 + 执行后自检。 */
    data class Result(
        val timestamp: String,
        val results: List<PropertyResult>,
        val verification: Verification,
    ) {
        /** 12 条命令是否全部返回 rc=0。 */
        val commandsSucceeded: Boolean get() = results.all { it.succeeded }

        /** 命令全部成功且自检通过。 */
        val succeeded: Boolean get() = commandsSucceeded && verification.passed
    }

    /**
     * 需要写入的属性，顺序即执行顺序。
     * 前 11 条是持久或运行时属性，最后一条 ctl.restart 触发 adbd 重启，必须放在最后。
     */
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

    /** 自检时回读的关键属性，值须与 [PROPERTIES] 中对应条目一致。 */
    val VERIFIED_PROPERTIES: List<Property> = listOf(
        Property("persist.adb.local_init", "local_init_enable"),
        Property("service.adb.listen_addrs", "tcp:5555"),
    )

    /** 生成 setprop 的 argv。 */
    fun command(property: Property): List<String> =
        listOf(AdbFixEngine.SETPROP, property.name, property.value)

    /**
     * 判断 `ss -ltn` 输出里是否有目标端口的监听套接字。
     *
     * 只应传入 `ss -ltn`（仅监听态）的输出；匹配 `*:5555`、`0.0.0.0:5555`、`[::]:5555` 等写法，
     * 不会误匹配 `:55550`、`:15555`。
     */
    fun isPortListening(ssOutput: String, port: Int = TARGET_PORT): Boolean =
        Regex(""":$port(?=\s|$)""").containsMatchIn(ssOutput)

    /**
     * 依次写入全部属性、重启 adbd，然后自检端口与关键属性。
     *
     * 阻塞调用，调用方应放在 IO 线程；方法带锁，多个入口（开机广播、界面）同时触发时会串行执行。
     */
    @Synchronized
    fun apply(context: Context): Result {
        val app = context.applicationContext
        return AdbFixEngine(
            runner = ProcessCommandRunner(),
            log = { line -> log(app, line) },
        ).apply()
    }

    /** 读取车机环境诊断信息（SELinux 模式、ro.debuggable 等）；阻塞调用，需放在 IO 线程。 */
    fun probeEnvironment(): EnvironmentInfo = EnvironmentProbe(ProcessCommandRunner()).probe()

    @Synchronized
    private fun log(context: Context, line: String) {
        Log.i(TAG, line)
        try {
            val rolling = rollingLog ?: RollingLogFile(File(context.filesDir, LOG_FILE))
                .also { rollingLog = it }
            rolling.append(line)
        } catch (ignored: Throwable) {
            // 日志写入失败不影响配置本身。
        }
    }
}
