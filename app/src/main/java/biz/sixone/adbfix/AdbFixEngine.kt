package biz.sixone.adbfix

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/** 可注入的进程执行器，便于在纯 JVM 单测里替换真实进程。 */
fun interface CommandRunner {
    /**
     * 运行 argv 并限时等待；超时须强杀进程并返回 exitCode = -1。
     * 允许抛出异常，调用方会按单条失败处理。
     */
    fun run(argv: List<String>, timeoutMs: Long): ExecOutcome
}

/** 一次外部命令的退出码与（合并 stderr 后的）输出。 */
data class ExecOutcome(val exitCode: Int, val output: String)

/** 真实进程实现：ProcessBuilder + 后台线程排空输出，避免输出塞满管道导致父子进程互相等待。 */
class ProcessCommandRunner : CommandRunner {
    override fun run(argv: List<String>, timeoutMs: Long): ExecOutcome {
        val process = ProcessBuilder(argv)
            .redirectErrorStream(true)
            .start()
        val buffer = StringBuilder()
        val drain = Thread {
            try {
                process.inputStream.bufferedReader().use { reader -> buffer.append(reader.readText()) }
            } catch (_: Throwable) {
                // 进程被强杀时读端可能抛异常，忽略即可。
            }
        }
        drain.isDaemon = true
        drain.start()

        val finished = process.waitFor(timeoutMs.coerceAtLeast(1L), TimeUnit.MILLISECONDS)
        if (!finished) {
            process.destroyForcibly()
            process.waitFor(500L, TimeUnit.MILLISECONDS)
        }
        drain.join(500L)

        val output = buffer.toString().trim()
        if (!finished) {
            val note = "timeout after ${timeoutMs}ms"
            return ExecOutcome(-1, if (output.isEmpty()) note else "$note out=$output")
        }
        return ExecOutcome(process.exitValue(), output)
    }
}

/**
 * ADB 5555 配置的核心流程：写入 [AdbFix.PROPERTIES]、重启 adbd，再自检端口与关键属性。
 *
 * 所有平台交互（执行命令、计时、休眠、打日志）都通过构造参数注入，可在纯 JVM 单测中确定性地验证
 * 超时、总预算耗尽、自检轮询等分支。生产环境由 [AdbFix.apply] 用真实实现组装。
 */
class AdbFixEngine(
    private val runner: CommandRunner,
    private val log: (String) -> Unit = {},
    private val nanoTime: () -> Long = System::nanoTime,
    private val sleep: (Long) -> Unit = ::defaultSleep,
    private val config: Config = Config(),
) {
    /**
     * 超时参数，默认值即生产配置。
     * 最坏总耗时约 9 秒（命令预算 4s + 自检窗口 3.5s + 收尾命令超时），在开机广播 goAsync 的 10 秒限制内；
     * 正常情况下 setprop 毫秒级返回，自检一旦看到 5555 监听即结束。
     */
    data class Config(
        /** 单条 setprop 的超时。setprop 正常为毫秒级返回，2 秒足够兜底。 */
        val commandTimeoutMs: Long = 2_000L,
        /** 12 条命令的总预算；超预算后剩余命令直接记为跳过。 */
        val commandBudgetMs: Long = 4_000L,
        /** 自检总窗口（从开始等待算起，含初始延迟）。 */
        val verifyWindowMs: Long = 3_500L,
        /** ctl.restart adbd 后先短暂等待，避免读到旧 adbd 尚未退出的监听状态。 */
        val verifyInitialDelayMs: Long = 800L,
        val verifyIntervalMs: Long = 400L,
        val verifyCmdTimeoutMs: Long = 800L,
        val propReadTimeoutMs: Long = 500L,
    )

    /**
     * 依次写入全部属性、重启 adbd，然后自检端口与关键属性。
     *
     * 阻塞调用，调用方应放在 IO 线程；方法带锁，多个入口（开机广播、界面）同时触发时会串行执行。
     */
    @Synchronized
    fun apply(): AdbFix.Result {
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        log("=== apply $timestamp ===")
        val deadlineNanos = nanoTime() + toNanos(config.commandBudgetMs)
        val results = AdbFix.PROPERTIES.map { property -> runSetprop(property, deadlineNanos) }
        val verification = runVerification()
        val result = AdbFix.Result(timestamp, results, verification)
        log(
            "=== done commands=${result.commandsSucceeded} listening=${verification.listening} " +
                "verify=${verification.passed} ===",
        )
        return result
    }

    private fun runSetprop(property: AdbFix.Property, deadlineNanos: Long): AdbFix.PropertyResult {
        val remainingMs = toMillis(deadlineNanos - nanoTime())
        if (remainingMs <= 0) {
            val note = "skipped: total timeout ${config.commandBudgetMs}ms exceeded"
            log("cmd ${property.name}=${property.value} rc=-1 $note")
            return AdbFix.PropertyResult(property, -1, note)
        }
        val timeoutMs = minOf(config.commandTimeoutMs, remainingMs)
        return try {
            val outcome = runner.run(AdbFix.command(property), timeoutMs)
            val suffix = if (outcome.output.isEmpty()) "" else " out=${outcome.output}"
            log("cmd ${property.name}=${property.value} rc=${outcome.exitCode}$suffix")
            AdbFix.PropertyResult(property, outcome.exitCode, outcome.output)
        } catch (t: Throwable) {
            log("cmd ${property.name} error: $t")
            AdbFix.PropertyResult(property, -1, t.toString())
        }
    }

    /**
     * 执行后自检：在 [Config.verifyWindowMs] 内轮询 `ss -ltn` 直到 5555 出现 LISTEN，再回读关键属性。
     * 自检本身失败不会抛出，只会把结果标记为未通过并写入日志。
     */
    private fun runVerification(): AdbFix.Verification {
        val startNanos = nanoTime()
        val deadlineNanos = startNanos + toNanos(config.verifyWindowMs)
        sleep(config.verifyInitialDelayMs)

        var attempts = 0
        var listening = false
        while (true) {
            val remainingMs = toMillis(deadlineNanos - nanoTime())
            if (remainingMs <= 0) break
            attempts++
            val outcome = try {
                runner.run(listOf(SS, "-ltn"), minOf(config.verifyCmdTimeoutMs, remainingMs))
            } catch (t: Throwable) {
                log("verify ss failed: $t")
                ExecOutcome(-1, t.toString())
            }
            listening = outcome.exitCode == 0 && AdbFix.isPortListening(outcome.output)
            if (listening) break
            val waitMs = minOf(
                config.verifyIntervalMs,
                toMillis(deadlineNanos - nanoTime()),
            )
            if (waitMs <= 0) break
            sleep(waitMs)
        }

        val checks = AdbFix.VERIFIED_PROPERTIES.map { property ->
            AdbFix.PropCheck(property, readProp(property.name))
        }
        val elapsedMs = toMillis(nanoTime() - startNanos)
        val verification = AdbFix.Verification(listening, attempts, elapsedMs, checks)
        log(
            "verify listening=$listening attempts=$attempts elapsed=${elapsedMs}ms " +
                "checks=${checks.joinToString { "${it.property.name}=${it.actual.ifEmpty { "(empty)" }}${if (it.passed) " ok" else " MISMATCH"}" }}",
        )
        return verification
    }

    private fun readProp(name: String): String = try {
        val outcome = runner.run(listOf(GETPROP, name), config.propReadTimeoutMs)
        if (outcome.exitCode == 0) outcome.output.trim() else ""
    } catch (t: Throwable) {
        log("getprop $name failed: $t")
        ""
    }

    companion object {
        const val SETPROP = "/system/bin/setprop"
        const val GETPROP = "/system/bin/getprop"
        const val SS = "/system/bin/ss"

        private fun toMillis(nanos: Long): Long = TimeUnit.NANOSECONDS.toMillis(nanos)

        private fun toNanos(ms: Long): Long = TimeUnit.MILLISECONDS.toNanos(ms)

        private fun defaultSleep(ms: Long) {
            if (ms <= 0) return
            try {
                Thread.sleep(ms)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }
}
