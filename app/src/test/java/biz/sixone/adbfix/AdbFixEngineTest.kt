package biz.sixone.adbfix

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

private const val LISTEN_5555 = "LISTEN 0 128 *:5555 *:*"
private const val NOT_LISTENING = "LISTEN 0 128 *:5037 *:*"
private val EXPECTED_PROPS = AdbFix.CONFIG_PROPERTIES.associate { it.name to it.value }

/** 用假时钟（nowMs）和假执行器驱动 [AdbFixEngine]，不依赖真实进程与真实等待。 */
private class Harness(
    ssOutput: (attempt: Int) -> ExecOutcome = { ExecOutcome(0, LISTEN_5555) },
    getprop: (name: String) -> ExecOutcome = { name -> ExecOutcome(0, EXPECTED_PROPS.getValue(name)) },
    setprop: (property: AdbFix.Property, timeoutMs: Long) -> ExecOutcome = { _, _ -> ExecOutcome(0, "") },
    config: AdbFixEngine.Config = AdbFixEngine.Config(),
) {
    var nowMs = 0L
    val invocations = mutableListOf<Pair<List<String>, Long>>()
    val setpropCalls = mutableListOf<Pair<String, Long>>()
    val sleeps = mutableListOf<Long>()
    val logs = mutableListOf<String>()
    val progress = mutableListOf<ApplyProgress>()
    private var ssAttempts = 0

    val engine = AdbFixEngine(
        runner = { argv, timeoutMs ->
            invocations += argv to timeoutMs
            when (argv.first()) {
                AdbFixEngine.SS -> {
                    ssAttempts++
                    ssOutput(ssAttempts)
                }

                AdbFixEngine.GETPROP -> getprop(argv[1])

                else -> {
                    val property = AdbFix.PROPERTIES.first { argv == AdbFix.command(it) }
                    setpropCalls += property.name to timeoutMs
                    setprop(property, timeoutMs)
                }
            }
        },
        log = { line -> logs += line },
        nanoTime = { TimeUnit.MILLISECONDS.toNanos(nowMs) },
        sleep = { ms ->
            sleeps += ms
            nowMs += ms
        },
        config = config,
        onProgress = { event -> progress += event },
    )

    fun setpropInvocations() = invocations.filter { it.first.first() == AdbFixEngine.SETPROP }

    fun ssInvocations() = invocations.filter { it.first.first() == AdbFixEngine.SS }
}

class AdbFixEngineTest {

    @Test
    fun `happy path writes all properties in order then verifies`() {
        val h = Harness()
        val result = h.engine.apply()

        assertEquals(AdbFix.PROPERTIES.map { AdbFix.command(it) }, h.setpropInvocations().map { it.first })
        assertTrue(h.setpropInvocations().all { it.second == 2_000L })
        assertEquals(AdbFix.PROPERTIES.size + 3, h.invocations.size)
        val verifyIndex = AdbFix.PROPERTIES.size
        assertEquals(listOf(AdbFixEngine.SS, "-ltn"), h.invocations[verifyIndex].first)
        assertEquals(listOf(AdbFixEngine.GETPROP, "persist.adb.local_init"), h.invocations[verifyIndex + 1].first)
        assertEquals(listOf(AdbFixEngine.GETPROP, "service.adb.listen_addrs"), h.invocations[verifyIndex + 2].first)

        assertTrue(result.commandsSucceeded)
        assertTrue(result.restarted)
        assertTrue(result.succeeded)
        assertEquals(AdbFix.CONFIG_PROPERTIES.size, result.results.size)
        assertTrue(result.results.all { it.status == AdbFix.PropertyStatus.Success })
        assertEquals(AdbFix.RESTART_ACTION, result.restart?.property)
        assertEquals(AdbFix.PropertyStatus.Success, result.restart?.status)
        val verification = result.verification!!
        assertTrue(verification.listening)
        assertEquals(1, verification.attempts)
        assertEquals(800L, verification.elapsedMs)
        assertEquals(listOf(800L), h.sleeps)
        assertTrue(verification.checks.all { it.passed })
        assertTrue(h.logs.first().startsWith("=== apply "))
        assertTrue(h.logs.last().startsWith("=== done commands=true restart=true listening=true verify=true"))
    }

    @Test
    fun `progress events report each property restart and verification step in order`() {
        val h = Harness()
        h.engine.apply()

        val propertyEvents = AdbFix.CONFIG_PROPERTIES.size * 2
        assertEquals(propertyEvents + 9, h.progress.size)
        AdbFix.CONFIG_PROPERTIES.forEachIndexed { index, property ->
            val started = h.progress[index * 2] as ApplyProgress.PropertyStarted
            assertEquals(index, started.index)
            assertEquals(property, started.property)
            val finished = h.progress[index * 2 + 1] as ApplyProgress.PropertyFinished
            assertEquals(index, finished.index)
            assertEquals(property, finished.result.property)
            assertEquals(AdbFix.PropertyStatus.Success, finished.result.status)
        }
        val tail = h.progress.drop(propertyEvents)
        assertEquals(ApplyProgress.RestartStarted, tail[0])
        val restartFinished = tail[1] as ApplyProgress.RestartFinished
        assertEquals(AdbFix.RESTART_ACTION, restartFinished.result.property)
        assertEquals(AdbFix.PropertyStatus.Success, restartFinished.result.status)
        assertEquals(ApplyProgress.VerificationStarted, tail[2])
        assertEquals(ApplyProgress.PortCheckStarted, tail[3])
        assertEquals(ApplyProgress.PortChecked(listening = true, attempts = 1), tail[4])
        AdbFix.VERIFIED_PROPERTIES.forEachIndexed { index, property ->
            val started = tail[5 + index * 2] as ApplyProgress.ReadbackStarted
            assertEquals(property, started.property)
            val finished = tail[6 + index * 2] as ApplyProgress.ReadbackFinished
            assertEquals(property, finished.check.property)
            assertTrue(finished.check.passed)
        }
    }

    @Test
    fun `runner timeout for one property does not stop the rest but skips restart and verification`() {
        val h = Harness(setprop = { property, _ ->
            if (property.name == "persist.vendor.usb.config") {
                ExecOutcome(-1, "timeout after 2000ms", timedOut = true)
            } else {
                ExecOutcome(0, "")
            }
        })
        val result = h.engine.apply()

        assertEquals(AdbFix.CONFIG_PROPERTIES.size, result.results.size)
        assertEquals(AdbFix.CONFIG_PROPERTIES.size, h.setpropCalls.size)
        assertFalse(h.setpropCalls.any { it.first == AdbFix.RESTART_PROPERTY })
        assertFalse(result.commandsSucceeded)
        assertFalse(result.restarted)
        assertFalse(result.succeeded)
        assertNull(result.restart)
        val failed = result.results.first { it.property.name == "persist.vendor.usb.config" }
        assertEquals(-1, failed.exitCode)
        assertEquals(AdbFix.PropertyStatus.Timeout, failed.status)
        assertTrue(failed.output.contains("timeout"))
        assertTrue(result.results.filter { it.property.name != "persist.vendor.usb.config" }.all { it.succeeded })
        assertNull(result.verification)
        assertTrue(h.ssInvocations().isEmpty())
        assertTrue(h.logs.last().contains("restart=skipped verify=skipped"))
    }

    @Test
    fun `failed config command stops before restart and verification`() {
        val h = Harness(setprop = { property, _ ->
            if (property.name == "persist.vendor.usb.config") {
                ExecOutcome(1, "Failed to set property")
            } else {
                ExecOutcome(0, "")
            }
        })
        val result = h.engine.apply()

        assertNull(result.restart)
        assertNull(result.verification)
        assertFalse(result.succeeded)
        assertTrue(h.ssInvocations().isEmpty())
        assertFalse(h.progress.any { it is ApplyProgress.RestartStarted || it is ApplyProgress.RestartFinished })
        assertEquals(AdbFix.CONFIG_PROPERTIES.size * 2, h.progress.size)
        assertTrue(h.progress.none { it is ApplyProgress.VerificationStarted })
    }

    @Test
    fun `non-zero exit code is classified as failed`() {
        val h = Harness(setprop = { property, _ ->
            if (property.name == "persist.sys.usb.config") {
                ExecOutcome(1, "Failed to set property")
            } else {
                ExecOutcome(0, "")
            }
        })
        val result = h.engine.apply()

        val failed = result.results.first { !it.succeeded }
        assertEquals(1, failed.exitCode)
        assertEquals(AdbFix.PropertyStatus.Failed, failed.status)
        assertTrue(result.results.filter { it.succeeded }.all { it.status == AdbFix.PropertyStatus.Success })
    }

    @Test
    fun `restart failure skips verification and reports restart result`() {
        val h = Harness(setprop = { property, _ ->
            if (property.name == "ctl.restart") throw IllegalStateException("boom") else ExecOutcome(0, "")
        })
        val result = h.engine.apply()

        assertTrue(result.commandsSucceeded)
        val restart = result.restart!!
        assertEquals("ctl.restart", restart.property.name)
        assertEquals(-1, restart.exitCode)
        assertEquals(AdbFix.PropertyStatus.Failed, restart.status)
        assertTrue(restart.output.contains("boom"))
        assertFalse(result.restarted)
        assertFalse(result.succeeded)
        assertNull(result.verification)
        assertTrue(h.ssInvocations().isEmpty())
        assertTrue(h.logs.any { it.contains("ctl.restart error") && it.contains("boom") })
        assertTrue(h.logs.last().contains("restart=false verify=skipped"))
    }

    @Test
    fun `commands past the total budget are skipped and later timeouts are clamped`() {
        lateinit var h: Harness
        h = Harness(setprop = { _, _ ->
            h.nowMs += 2_500L
            ExecOutcome(0, "")
        })
        val result = h.engine.apply()

        // 配置预算 3500 - 重启预留 800 = 2700；第 1 条按单条上限 2000，耗时 2500 后第 2 条仅剩 200，之后全部跳过。
        assertEquals(listOf(2_000L, 200L), h.setpropCalls.map { it.second })
        assertEquals(2, h.setpropCalls.size)
        val skipped = result.results.drop(2)
        assertEquals(AdbFix.CONFIG_PROPERTIES.size - 2, skipped.size)
        skipped.forEach {
            assertEquals(-1, it.exitCode)
            assertEquals(AdbFix.PropertyStatus.Skipped, it.status)
            assertEquals("skipped: total timeout 3500ms exceeded", it.output)
        }
        assertFalse(result.commandsSucceeded)
        assertNull(result.restart)
        assertTrue(result.verification == null)
        assertTrue(h.ssInvocations().isEmpty())
        assertTrue(h.logs.any { it.contains("skipped: total timeout 3500ms exceeded") })
    }

    @Test
    fun `config budget leaves reserved time for restart`() {
        lateinit var h: Harness
        h = Harness(setprop = { _, _ ->
            h.nowMs += 440L
            ExecOutcome(0, "")
        })
        val result = h.engine.apply()

        assertTrue(result.commandsSucceeded)
        assertTrue(result.restarted)
        val configCalls = h.setpropCalls.dropLast(1)
        assertEquals(AdbFix.CONFIG_PROPERTIES.map { it.name }, configCalls.map { it.first })
        assertEquals(500L, configCalls.last().second)
        assertEquals(AdbFix.RESTART_PROPERTY to 860L, h.setpropCalls.last())
    }

    @Test
    fun `verification keeps polling ss until port 5555 listens`() {
        val h = Harness(ssOutput = { attempt ->
            if (attempt >= 3) ExecOutcome(0, LISTEN_5555) else ExecOutcome(0, NOT_LISTENING)
        })
        val result = h.engine.apply()

        val verification = result.verification!!
        assertTrue(verification.listening)
        assertEquals(3, verification.attempts)
        assertEquals(3, h.ssInvocations().size)
        assertEquals(listOf(800L, 400L, 400L), h.sleeps)
        assertEquals(1_600L, verification.elapsedMs)
        assertTrue(result.succeeded)
    }

    @Test
    fun `verification fails when port never listens within the window`() {
        val h = Harness(ssOutput = { ExecOutcome(0, NOT_LISTENING) })
        val result = h.engine.apply()

        val verification = result.verification!!
        assertFalse(verification.listening)
        assertEquals(7, verification.attempts)
        assertEquals(3_500L, verification.elapsedMs)
        assertEquals(800L, h.ssInvocations().first().second)
        assertEquals(300L, h.ssInvocations().last().second) // 末次探测被窗口剩余时间压低
        assertTrue(verification.checks.isEmpty())
        assertTrue(h.invocations.none { it.first.first() == AdbFixEngine.GETPROP })
        assertTrue(result.commandsSucceeded)
        assertFalse(result.succeeded)
    }

    @Test
    fun `verification reports property mismatch while listener is up`() {
        val h = Harness(getprop = { name ->
            when (name) {
                "persist.adb.local_init" -> ExecOutcome(0, "true\n")
                else -> ExecOutcome(0, "tcp:5555\n")
            }
        })
        val result = h.engine.apply()

        val verification = result.verification!!
        assertTrue(verification.listening)
        assertFalse(verification.passed)
        assertFalse(result.succeeded)
        val localInit = verification.checks.first { it.property.name == "persist.adb.local_init" }
        assertEquals("true", localInit.actual)
        assertFalse(localInit.passed)
        assertTrue(verification.checks.first { it.property.name == "service.adb.listen_addrs" }.passed)
        assertTrue(h.logs.any { it.contains("persist.adb.local_init=true MISMATCH") })
    }

    @Test
    fun `getprop failure or exception yields empty actual and mismatch`() {
        val h = Harness(getprop = { name ->
            if (name == "persist.adb.local_init") {
                ExecOutcome(1, "error")
            } else {
                throw IllegalStateException("getprop boom")
            }
        })
        val result = h.engine.apply()

        val verification = result.verification!!
        assertTrue(verification.listening)
        assertFalse(verification.passed)
        verification.checks.forEach {
            assertEquals("", it.actual)
            assertFalse(it.passed)
        }
        assertTrue(h.logs.any { it.contains("getprop service.adb.listen_addrs failed") })
    }

    @Test
    fun `ss non-zero exit is treated as not listening even if output mentions 5555`() {
        val h = Harness(ssOutput = { ExecOutcome(1, LISTEN_5555) })
        val result = h.engine.apply()

        val verification = result.verification!!
        assertFalse(verification.listening)
        assertFalse(verification.passed)
        assertTrue(verification.attempts > 0)
    }

    @Test
    fun `ss exception during verification is caught and logged`() {
        val h = Harness(ssOutput = { throw IllegalStateException("no ss binary") })
        val result = h.engine.apply()

        assertFalse(result.verification!!.listening)
        assertTrue(h.logs.any { it.contains("verify ss failed") && it.contains("no ss binary") })
    }

    @Test
    fun `inspect checks port once and reads every config property without waiting`() {
        val h = Harness()
        val state = h.engine.inspect()

        assertTrue(state.passed)
        assertTrue(state.listening)
        assertEquals(1, state.attempts)
        assertEquals(0L, state.elapsedMs)
        assertTrue(h.sleeps.isEmpty())
        assertEquals(AdbFix.CONFIG_PROPERTIES.size + 1, h.invocations.size)
        assertEquals(listOf(AdbFixEngine.SS, "-ltn"), h.invocations.first().first)
        assertEquals(
            AdbFix.CONFIG_PROPERTIES.map { listOf(AdbFixEngine.GETPROP, it.name) },
            h.invocations.drop(1).map { it.first },
        )
        assertTrue(h.logs.first().startsWith("=== inspect "))
        assertTrue(h.logs.last().contains("inspect listening=true passed=true"))
    }

    @Test
    fun `inspect reports port down and mismatched property actual value`() {
        val h = Harness(
            ssOutput = { ExecOutcome(0, NOT_LISTENING) },
            getprop = { name ->
                when (name) {
                    "persist.adb.local_init" -> ExecOutcome(0, "true\n")
                    else -> ExecOutcome(0, EXPECTED_PROPS.getValue(name))
                }
            },
        )
        val state = h.engine.inspect()

        assertFalse(state.listening)
        assertFalse(state.passed)
        val localInit = state.checks.first { it.property.name == "persist.adb.local_init" }
        assertEquals("true", localInit.actual)
        assertFalse(localInit.passed)
        assertTrue(state.checks.filter { it.property.name != "persist.adb.local_init" }.all { it.passed })
        assertTrue(h.logs.any { it.contains("persist.adb.local_init=true MISMATCH") })
    }

    @Test
    fun `repair skips restart and readback when a config command fails`() {
        val h = Harness(setprop = { property, _ ->
            if (property.name == "persist.vendor.bosch.usb2.mode") {
                ExecOutcome(1, "Failed to set property")
            } else {
                ExecOutcome(0, "")
            }
        })
        val outcome = h.engine.repair(
            listOf(AdbFix.CONFIG_PROPERTIES[2], AdbFix.CONFIG_PROPERTIES[3]),
        )

        val failed = outcome as AdbFix.RepairOutcome.Failed
        assertEquals(2, failed.results.size)
        assertFalse(failed.results[0].succeeded)
        assertTrue(failed.results[1].succeeded)
        assertNull(failed.restart)
        assertFalse(h.setpropCalls.any { it.first == AdbFix.RESTART_PROPERTY })
        assertTrue(h.ssInvocations().isEmpty())
        assertEquals(2, h.invocations.size)
        assertTrue(
            h.progress.none {
                it is ApplyProgress.RestartStarted ||
                    it is ApplyProgress.VerificationStarted ||
                    it is ApplyProgress.ReadbackStarted
            },
        )
        assertTrue(h.logs.last().contains("repair done commands=false restart=skipped verify=skipped"))
    }

    @Test
    fun `repair restarts then reads back every config property when config succeeds`() {
        val h = Harness()
        val outcome = h.engine.repair(listOf(AdbFix.CONFIG_PROPERTIES[0]))

        val completed = outcome as AdbFix.RepairOutcome.Completed
        assertTrue(completed.state.passed)
        assertEquals(AdbFix.CONFIG_PROPERTIES.size, completed.state.checks.size)
        assertTrue(completed.state.checks.all { it.passed })
        assertEquals(
            listOf("persist.adb.local_init", AdbFix.RESTART_PROPERTY),
            h.setpropCalls.map { it.first },
        )
        assertEquals(2 + 1 + AdbFix.CONFIG_PROPERTIES.size, h.invocations.size)
        assertEquals(listOf(AdbFixEngine.SS, "-ltn"), h.invocations[2].first)
        assertEquals(
            AdbFix.CONFIG_PROPERTIES.map { listOf(AdbFixEngine.GETPROP, it.name) },
            h.invocations.drop(3).map { it.first },
        )
        assertEquals(listOf(800L), h.sleeps)
        assertEquals(
            AdbFix.CONFIG_PROPERTIES,
            h.progress.filterIsInstance<ApplyProgress.ReadbackStarted>().map { it.property },
        )
        assertEquals(1, h.progress.count { it == ApplyProgress.RestartStarted })
        assertTrue(h.logs.first().startsWith("=== repair "))
        assertTrue(h.logs.last().contains("repair done commands=true restart=true listening=true passed=true"))
    }

    @Test
    fun `repair with only port down runs restart and readback without config writes`() {
        val h = Harness()
        val outcome = h.engine.repair(emptyList()) as AdbFix.RepairOutcome.Completed

        assertTrue(outcome.state.passed)
        assertEquals(listOf(AdbFix.RESTART_PROPERTY), h.setpropCalls.map { it.first })
        assertEquals(
            AdbFix.CONFIG_PROPERTIES.size,
            h.invocations.count { it.first.first() == AdbFixEngine.GETPROP },
        )
    }

    @Test
    fun `repair skips verification when restart fails`() {
        val h = Harness(setprop = { property, _ ->
            if (property.name == "ctl.restart") {
                ExecOutcome(1, "restart denied")
            } else {
                ExecOutcome(0, "")
            }
        })
        val outcome = h.engine.repair(listOf(AdbFix.CONFIG_PROPERTIES[0]))

        val failed = outcome as AdbFix.RepairOutcome.Failed
        assertTrue(failed.results.single().succeeded)
        assertEquals(AdbFix.PropertyStatus.Failed, failed.restart?.status)
        assertTrue(h.ssInvocations().isEmpty())
        assertTrue(h.invocations.none { it.first.first() == AdbFixEngine.GETPROP })
        assertTrue(h.logs.last().contains("repair done commands=true restart=false verify=skipped"))
    }

    @Test
    fun `repair completes with readback state when port never listens after restart`() {
        val h = Harness(ssOutput = { ExecOutcome(0, NOT_LISTENING) })
        val outcome = h.engine.repair(emptyList()) as AdbFix.RepairOutcome.Completed

        assertFalse(outcome.state.listening)
        assertFalse(outcome.state.passed)
        assertEquals(AdbFix.CONFIG_PROPERTIES.size, outcome.state.checks.size)
        assertTrue(outcome.state.checks.all { it.passed })
        assertEquals(7, outcome.state.attempts)
    }

    @Test
    fun `process runner returns exit code and captured output`() {
        val outcome = ProcessCommandRunner().run(listOf("/bin/echo", "hello"), 5_000L)
        assertEquals(0, outcome.exitCode)
        assertEquals("hello", outcome.output)
        assertFalse(outcome.timedOut)
    }

    @Test
    fun `process runner merges stderr and reports non-zero exit`() {
        val outcome = ProcessCommandRunner().run(listOf("/bin/sh", "-c", "echo oops >&2; exit 3"), 5_000L)
        assertEquals(3, outcome.exitCode)
        assertEquals("oops", outcome.output)
        assertFalse(outcome.timedOut)
    }

    @Test
    fun `process runner kills command that exceeds timeout`() {
        val start = System.nanoTime()
        val outcome = ProcessCommandRunner().run(listOf("/bin/sleep", "5"), 100L)
        val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)

        assertEquals(-1, outcome.exitCode)
        assertTrue(outcome.timedOut)
        assertTrue(outcome.output.contains("timeout after 100ms"))
        // 超时后收尾最多 200ms，整体应远低于 1 秒，留足开机广播时间预算。
        assertTrue("elapsed=${elapsedMs}ms", elapsedMs < 1_000L)
    }

    @Test
    fun `process runner drains large output without blocking`() {
        // 200 KB 超过管道缓冲（约 64 KB）；若先 waitFor 再读输出会卡到超时。
        val outcome = ProcessCommandRunner().run(
            listOf("/bin/sh", "-c", "yes x | head -c 200000"),
            5_000L,
        )
        assertEquals(0, outcome.exitCode)
        assertTrue(outcome.output.length > 100_000)
    }
}
