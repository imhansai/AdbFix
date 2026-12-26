package biz.sixone.adbfix

import android.content.Context
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * ADB 5555 持久化门面：常量、模型与日志；流程见 [AdbFixEngine]。
 * [apply]、[inspect]、[repair] 都使用本单例对象的 `@Synchronized` 锁，
 * 开机广播、手动广播与界面操作在进程内串行执行，避免并发重启 adbd 或交叉回读。
 * 实车前提：`persist.adb.local_init=local_init_enable`，`service.adb.listen_addrs` 每次开机重放并重启 adbd，
 * 且 ro.debuggable=1、SELinux Permissive（普通应用可直接 setprop）。
 */
object AdbFix {
    const val TAG = "AdbFix"

    /** adbd 需要监听的 TCP 端口。 */
    const val TARGET_PORT = 5555

    /** 重启 adbd 的控制命令属性名。 */
    const val RESTART_PROPERTY = "ctl.restart"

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
        val succeeded: Boolean get() = status == PropertyStatus.Success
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

    /** 一次完整配置的结果；配置或重启未成功时 [verification] 为 null。 */
    data class Result(
        val timestamp: String,
        val results: List<PropertyResult>,
        val verification: Verification? = null,
        val restart: PropertyResult? = null,
    ) {
        /** 配置属性命令是否全部 rc=0。 */
        val commandsSucceeded: Boolean get() = results.all { it.succeeded }

        /** 配置命令与重启 adbd 是否均成功。 */
        val restarted: Boolean get() = commandsSucceeded && restart?.succeeded == true

        /** 配置、重启与自检验证全部通过。 */
        val succeeded: Boolean get() = restarted && verification?.passed == true
    }

    /** 修复流程结果：配置、重启成功并回读；或配置/重启失败且未进入回读。 */
    sealed interface RepairOutcome {
        data class Completed(val state: LiveState) : RepairOutcome

        data class Failed(
            val results: List<PropertyResult>,
            val restart: PropertyResult? = null,
        ) : RepairOutcome
    }

    /** 实时检查结果：当前端口监听状态与逐项属性实际值。 */
    data class LiveState(
        val timestamp: String,
        val checks: List<PropCheck>,
        val listening: Boolean,
        val attempts: Int = 1,
        val elapsedMs: Long = 0L,
    ) {
        /** 端口监听且全部配置属性与期望值一致。 */
        val passed: Boolean
            get() = listening &&
                checks.size == CONFIG_PROPERTIES.size &&
                checks.all { it.passed }
    }

    /** 经实车精简验证后的最小配置集，按写入顺序排列。 */
    val CONFIG_PROPERTIES: List<Property> = listOf(
        Property("persist.adb.local_init", "local_init_enable"),
        Property("persist.service.adb.button.visible", "ON"),
        Property("persist.vendor.bosch.usb2.mode", "peripheral"),
        Property("persist.sys.usb.config", "diag,adb"),
        Property("persist.vendor.usb.config", "diag,adb"),
        Property("service.adb.listen_addrs", "tcp:5555"),
    )

    /** 重启 adbd 的动作属性；不作为配置项检查或回读。 */
    val RESTART_ACTION: Property = Property(RESTART_PROPERTY, "adbd")

    /** 完整配置顺序：配置属性在前，`ctl.restart adbd` 最后。 */
    val PROPERTIES: List<Property> = CONFIG_PROPERTIES + RESTART_ACTION

    /** 开机路径自检回读的关键属性。 */
    val VERIFIED_PROPERTIES: List<Property> = listOf(
        CONFIG_PROPERTIES.first { it.name == "persist.adb.local_init" },
        CONFIG_PROPERTIES.first { it.name == "service.adb.listen_addrs" },
    )

    /** 当前时间的统一展示格式。 */
    fun formatTimestamp(): String = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())

    /** 实时检查异常时的兜底状态：全部属性视为未读到且端口未监听。 */
    fun failedState(timestamp: String = formatTimestamp()): LiveState = LiveState(
        timestamp = timestamp,
        checks = CONFIG_PROPERTIES.map { PropCheck(it, "") },
        listening = false,
        attempts = 0,
    )

    /** 生成 setprop 的 argv。 */
    fun command(property: Property): List<String> =
        listOf(AdbFixEngine.SETPROP, property.name, property.value)

    /** 判断 `ss -ltn` 输出中是否有该端口的监听套接字；不误匹配 `:55550`、`:15555`。 */
    fun isPortListening(ssOutput: String, port: Int = TARGET_PORT): Boolean =
        Regex(""":$port(?=\s|$)""").containsMatchIn(ssOutput)

    /** 阻塞执行一次完整配置（开机/广播），调用方需在 IO 线程；[onProgress] 按执行顺序逐条回调进度。 */
    @Synchronized
    fun apply(context: Context, onProgress: (ApplyProgress) -> Unit = {}): Result {
        val app = context.applicationContext
        return engine(app, onProgress).apply()
    }

    /** 阻塞实时检查端口与全部配置属性，调用方需在 IO 线程。 */
    @Synchronized
    fun inspect(context: Context): LiveState = engine(context.applicationContext, {}).inspect()

    /**
     * 阻塞修复当前异常项：仅当配置命令全部成功才重启 adbd，重启成功后才回读全部配置属性；
     * 配置失败则跳过重启与回读，重启失败则跳过回读。无异常项时原样返回。
     */
    @Synchronized
    fun repair(
        context: Context,
        state: LiveState,
        onProgress: (ApplyProgress) -> Unit = {},
    ): RepairOutcome {
        if (state.passed) return RepairOutcome.Completed(state)
        val properties = AdbRepair.propertiesToRetry(state)
        val app = context.applicationContext
        return engine(app, onProgress).repair(properties)
    }

    private fun engine(app: Context, onProgress: (ApplyProgress) -> Unit): AdbFixEngine = AdbFixEngine(
        runner = ProcessCommandRunner(),
        log = { line -> log(app, line) },
        onProgress = onProgress,
    )

    /** 阻塞读取环境诊断，调用方需在 IO 线程。 */
    fun probeEnvironment(): EnvironmentInfo = EnvironmentProbe(ProcessCommandRunner()).probe()

    /** 阻塞读取系统 ADB 总开关（adb_enabled）；返回 null 表示未知。 */
    fun probeAdbEnabled(): Boolean? = EnvironmentProbe(ProcessCommandRunner()).readAdbEnabled()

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

/** 一次配置的执行进度：逐条属性开始/结束，以及重启、端口探测与属性回读的逐步进度。 */
sealed interface ApplyProgress {
    data class PropertyStarted(val index: Int, val property: AdbFix.Property) : ApplyProgress
    data class PropertyFinished(val index: Int, val result: AdbFix.PropertyResult) : ApplyProgress
    data object VerificationStarted : ApplyProgress
    data object RestartStarted : ApplyProgress
    data class RestartFinished(val result: AdbFix.PropertyResult) : ApplyProgress
    data object PortCheckStarted : ApplyProgress
    data class PortChecked(val listening: Boolean, val attempts: Int) : ApplyProgress
    data class ReadbackStarted(val property: AdbFix.Property) : ApplyProgress
    data class ReadbackFinished(val check: AdbFix.PropCheck) : ApplyProgress
}
