package biz.sixone.adbfix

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
        val buffer = StringBuffer()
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
            process.waitFor(KILL_WAIT_MS, TimeUnit.MILLISECONDS)
        }
        drain.join(DRAIN_JOIN_MS)

        val output = buffer.toString().trim()
        if (!finished) {
            val note = "timeout after ${timeoutMs}ms"
            return ExecOutcome(-1, if (output.isEmpty()) note else "$note out=$output", timedOut = true)
        }
        return ExecOutcome(process.exitValue(), output)
    }

    private companion object {
        /** 超时强杀后的收尾等待，计入最坏耗时预算。 */
        const val KILL_WAIT_MS = 100L
        const val DRAIN_JOIN_MS = 100L
    }
}

/** 配置流程：写入配置属性 → 重启 adbd → 自检。平台交互均可注入，便于 JVM 单测。 */
class AdbFixEngine(
    private val runner: CommandRunner,
    private val log: (String) -> Unit = {},
    private val nanoTime: () -> Long = System::nanoTime,
    private val sleep: (Long) -> Unit = ::defaultSleep,
    private val config: Config = Config(),
    private val onProgress: (ApplyProgress) -> Unit = {},
) {
    /** 超时参数；默认值下开机路径（回读 2 项）最坏约 9 秒，在开机广播 goAsync 的 10 秒限制内。 */
    data class Config(
        val commandTimeoutMs: Long = 2_000L,   // 单条 setprop 上限
        val commandBudgetMs: Long = 3_500L,    // 配置与重启命令总预算，超出后跳过剩余项
        val restartReserveMs: Long = 800L,     // 总预算中预留给重启 adbd 的最少时间
        val verifyWindowMs: Long = 3_500L,     // 自检窗口（含初始延迟）
        val verifyInitialDelayMs: Long = 800L, // 等旧 adbd 退出，避免读到假监听
        val verifyIntervalMs: Long = 400L,
        val verifyCmdTimeoutMs: Long = 800L,
        val propReadTimeoutMs: Long = 500L,
    ) {
        init {
            require(restartReserveMs >= 0L) { "restartReserveMs must not be negative" }
            require(commandBudgetMs > restartReserveMs) { "commandBudgetMs must exceed restartReserveMs" }
        }
    }

    /** 阻塞执行完整配置（11 项配置属性 → 重启 adbd → 验证）；带锁，多入口并发触发时串行。 */
    @Synchronized
    fun apply(): AdbFix.Result {
        val timestamp = AdbFix.formatTimestamp()
        log("=== apply $timestamp properties=${AdbFix.CONFIG_PROPERTIES.size} ===")
        val deadlineNanos = nanoTime() + toNanos(config.commandBudgetMs)
        val configDeadlineNanos = deadlineNanos - toNanos(config.restartReserveMs)
        val results = AdbFix.CONFIG_PROPERTIES.map { runConfigProperty(it, configDeadlineNanos) }
        if (!results.all { it.succeeded }) {
            log("=== done commands=false restart=skipped verify=skipped ===")
            return AdbFix.Result(timestamp, results, verification = null, restart = null)
        }
        val restart = runRestart(deadlineNanos)
        if (!restart.succeeded) {
            log("=== done commands=true restart=false verify=skipped ===")
            return AdbFix.Result(timestamp, results, verification = null, restart = restart)
        }
        onProgress(ApplyProgress.VerificationStarted)
        val verification = runVerification(AdbFix.VERIFIED_PROPERTIES, readbackOnPortDown = false)
        log(
            "=== done commands=true restart=true listening=${verification.listening} " +
                "verify=${verification.passed} ===",
        )
        return AdbFix.Result(timestamp, results, verification, restart)
    }

    /** 修复指定配置属性：配置全部成功 → 重启 adbd → 回读全部配置属性；前置阶段失败即返回。 */
    @Synchronized
    fun repair(properties: List<AdbFix.Property>): AdbFix.RepairOutcome {
        require(properties.all { it in AdbFix.CONFIG_PROPERTIES }) { "unknown config property" }
        val timestamp = AdbFix.formatTimestamp()
        log("=== repair $timestamp properties=${properties.size} ===")
        val deadlineNanos = nanoTime() + toNanos(config.commandBudgetMs)
        val configDeadlineNanos = deadlineNanos - toNanos(config.restartReserveMs)
        val results = properties.map { runConfigProperty(it, configDeadlineNanos) }
        if (!results.all { it.succeeded }) {
            log("=== repair done commands=false restart=skipped verify=skipped ===")
            return AdbFix.RepairOutcome.Failed(results, restart = null)
        }
        val restart = runRestart(deadlineNanos)
        if (!restart.succeeded) {
            log("=== repair done commands=true restart=false verify=skipped ===")
            return AdbFix.RepairOutcome.Failed(results, restart = restart)
        }
        onProgress(ApplyProgress.VerificationStarted)
        val verification = runVerification(AdbFix.CONFIG_PROPERTIES)
        val state = AdbFix.LiveState(
            timestamp = timestamp,
            checks = verification.checks,
            listening = verification.listening,
            attempts = verification.attempts,
            elapsedMs = verification.elapsedMs,
        )
        log(
            "=== repair done commands=true restart=true listening=${state.listening} " +
                "passed=${state.passed} ===",
        )
        return AdbFix.RepairOutcome.Completed(state)
    }

    /** 单次实时检查：探测 5555 端口并回读全部配置属性；不等待 adbd 重启。 */
    @Synchronized
    fun inspect(): AdbFix.LiveState {
        val timestamp = AdbFix.formatTimestamp()
        val startNanos = nanoTime()
        log("=== inspect $timestamp ===")
        val outcome = try {
            runner.run(listOf(SS, "-ltn"), config.verifyCmdTimeoutMs)
        } catch (t: Throwable) {
            log("inspect ss failed: $t")
            ExecOutcome(-1, t.toString())
        }
        val listening = outcome.exitCode == 0 && AdbFix.isPortListening(outcome.output)
        val checks = AdbFix.CONFIG_PROPERTIES.map { property ->
            AdbFix.PropCheck(property, readProp(property.name))
        }
        val elapsedMs = toMillis(nanoTime() - startNanos)
        val state = AdbFix.LiveState(
            timestamp = timestamp,
            checks = checks,
            listening = listening,
            attempts = 1,
            elapsedMs = elapsedMs,
        )
        log(
            "inspect listening=$listening passed=${state.passed} elapsed=${elapsedMs}ms " +
                "checks=${checks.joinToString { "${it.property.name}=${it.actual.ifEmpty { "(empty)" }}${if (it.passed) " ok" else " MISMATCH"}" }}",
        )
        return state
    }

    private fun runConfigProperty(property: AdbFix.Property, deadlineNanos: Long): AdbFix.PropertyResult {
        val index = AdbFix.CONFIG_PROPERTIES.indexOf(property)
        require(index >= 0) { "unknown config property ${property.name}" }
        onProgress(ApplyProgress.PropertyStarted(index, property))
        val result = runSetprop(property, deadlineNanos)
        onProgress(ApplyProgress.PropertyFinished(index, result))
        return result
    }

    private fun runRestart(deadlineNanos: Long): AdbFix.PropertyResult {
        onProgress(ApplyProgress.RestartStarted)
        val result = runSetprop(AdbFix.RESTART_ACTION, deadlineNanos)
        onProgress(ApplyProgress.RestartFinished(result))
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

    /** 在 verifyWindowMs 内轮询 5555 监听后回读 [properties]；[readbackOnPortDown] 为 false 时端口未监听即跳过回读。 */
    private fun runVerification(
        properties: List<AdbFix.Property>,
        readbackOnPortDown: Boolean = true,
    ): AdbFix.Verification {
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

        val checks = if (!listening && !readbackOnPortDown) {
            emptyList()
        } else {
            properties.map { property ->
                onProgress(ApplyProgress.ReadbackStarted(property))
                val check = AdbFix.PropCheck(property, readProp(property.name))
                onProgress(ApplyProgress.ReadbackFinished(check))
                check
            }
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
