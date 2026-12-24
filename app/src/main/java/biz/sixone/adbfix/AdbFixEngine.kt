package biz.sixone.adbfix

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/** 可注入的进程执行器；真实实现见 [ProcessCommandRunner]。 */
fun interface CommandRunner {
    /** 限时运行 argv；超时须强杀进程并返回 exitCode=-1、timedOut=true。异常由调用方按单条失败处理。 */
    fun run(argv: List<String>, timeoutMs: Long): ExecOutcome
}

/** 一次外部命令的结果（stderr 已合并）。 */
data class ExecOutcome(
    val exitCode: Int,
    val output: String,
    val timedOut: Boolean = false,
)

/** ProcessBuilder 实现：后台线程排空输出，避免大输出塞满管道导致父子进程互等。 */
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
                // 进程被强杀时读端可能抛异常。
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
            return ExecOutcome(-1, if (output.isEmpty()) note else "$note out=$output", timedOut = true)
        }
        return ExecOutcome(process.exitValue(), output)
    }
}

/** 配置流程：写入 [AdbFix.PROPERTIES] → 重启 adbd → 自检。平台交互均可注入，便于 JVM 单测。 */
class AdbFixEngine(
    private val runner: CommandRunner,
    private val log: (String) -> Unit = {},
    private val nanoTime: () -> Long = System::nanoTime,
    private val sleep: (Long) -> Unit = ::defaultSleep,
    private val config: Config = Config(),
    private val onProgress: (ApplyProgress) -> Unit = {},
) {
    /** 超时参数；默认值最坏总耗时约 9 秒，在开机广播 goAsync 的 10 秒限制内。 */
    data class Config(
        val commandTimeoutMs: Long = 2_000L,   // 单条 setprop 上限
        val commandBudgetMs: Long = 4_000L,    // 全部命令总预算，超出后跳过剩余项
        val verifyWindowMs: Long = 3_500L,     // 自检窗口（含初始延迟）
        val verifyInitialDelayMs: Long = 800L, // 等旧 adbd 退出，避免读到假监听
        val verifyIntervalMs: Long = 400L,
        val verifyCmdTimeoutMs: Long = 800L,
        val propReadTimeoutMs: Long = 500L,
    )

    /** 阻塞执行一次完整配置；带锁，多入口并发触发时串行。 */
    @Synchronized
    fun apply(): AdbFix.Result {
        val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        log("=== apply $timestamp ===")
        val deadlineNanos = nanoTime() + toNanos(config.commandBudgetMs)
        val results = AdbFix.PROPERTIES.mapIndexed { index, property ->
            onProgress(ApplyProgress.PropertyStarted(index, property))
            val propertyResult = runSetprop(property, deadlineNanos)
            onProgress(ApplyProgress.PropertyFinished(index, propertyResult))
            propertyResult
        }
        onProgress(ApplyProgress.VerificationStarted)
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
            return AdbFix.PropertyResult(property, -1, note, AdbFix.PropertyStatus.Skipped)
        }
        val timeoutMs = minOf(config.commandTimeoutMs, remainingMs)
        return try {
            val outcome = runner.run(AdbFix.command(property), timeoutMs)
            val suffix = if (outcome.output.isEmpty()) "" else " out=${outcome.output}"
            log("cmd ${property.name}=${property.value} rc=${outcome.exitCode}$suffix")
            val status = when {
                outcome.timedOut -> AdbFix.PropertyStatus.Timeout
                outcome.exitCode == 0 -> AdbFix.PropertyStatus.Success
                else -> AdbFix.PropertyStatus.Failed
            }
            AdbFix.PropertyResult(property, outcome.exitCode, outcome.output, status)
        } catch (t: Throwable) {
            log("cmd ${property.name} error: $t")
            AdbFix.PropertyResult(property, -1, t.toString(), AdbFix.PropertyStatus.Failed)
        }
    }

    /** 在 verifyWindowMs 内轮询 `ss -ltn` 直到 5555 监听，再回读关键属性；失败只标记不抛出。 */
    private fun runVerification(): AdbFix.Verification {
        val startNanos = nanoTime()
        val deadlineNanos = startNanos + toNanos(config.verifyWindowMs)
        onProgress(ApplyProgress.PortCheckStarted)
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
            val waitMs = minOf(config.verifyIntervalMs, toMillis(deadlineNanos - nanoTime()))
            if (waitMs <= 0) break
            sleep(waitMs)
        }
        onProgress(ApplyProgress.PortChecked(listening, attempts))

        val checks = AdbFix.VERIFIED_PROPERTIES.map { property ->
            onProgress(ApplyProgress.ReadbackStarted(property))
            val check = AdbFix.PropCheck(property, readProp(property.name))
            onProgress(ApplyProgress.ReadbackFinished(check))
            check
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
