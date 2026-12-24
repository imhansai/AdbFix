package biz.sixone.adbfix

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

private const val LISTEN_5555 = "LISTEN 0 128 *:5555 *:*"
private const val NOT_LISTENING = "LISTEN 0 128 *:5037 *:*"
private val EXPECTED_PROPS = AdbFix.VERIFIED_PROPERTIES.associate { it.name to it.value }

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
        assertEquals(listOf(AdbFixEngine.SS, "-ltn"), h.invocations[12].first)
        assertEquals(listOf(AdbFixEngine.GETPROP, "persist.adb.local_init"), h.invocations[13].first)
        assertEquals(listOf(AdbFixEngine.GETPROP, "service.adb.listen_addrs"), h.invocations[14].first)

        assertTrue(result.commandsSucceeded)
        assertTrue(result.succeeded)
        assertTrue(result.results.all { it.status == AdbFix.PropertyStatus.Success })
        assertTrue(result.verification.listening)
        assertEquals(1, result.verification.attempts)
        assertEquals(800L, result.verification.elapsedMs)
        assertEquals(listOf(800L), h.sleeps)
        assertTrue(result.verification.checks.all { it.passed })
        assertTrue(h.logs.first().startsWith("=== apply "))
        assertTrue(h.logs.last().startsWith("=== done commands=true listening=true verify=true"))
    }

    @Test
    fun `progress events report each property and verification step in order`() {
        val h = Harness()
        h.engine.apply()

        val propertyEvents = AdbFix.PROPERTIES.size * 2
        assertEquals(propertyEvents + 7, h.progress.size)
        AdbFix.PROPERTIES.forEachIndexed { index, property ->
            val started = h.progress[index * 2] as ApplyProgress.PropertyStarted
            assertEquals(index, started.index)
            assertEquals(property, started.property)
            val finished = h.progress[index * 2 + 1] as ApplyProgress.PropertyFinished
            assertEquals(index, finished.index)
            assertEquals(property, finished.result.property)
            assertEquals(AdbFix.PropertyStatus.Success, finished.result.status)
        }
        val tail = h.progress.drop(propertyEvents)
        assertEquals(ApplyProgress.VerificationStarted, tail[0])
        assertEquals(ApplyProgress.PortCheckStarted, tail[1])
        assertEquals(ApplyProgress.PortChecked(listening = true, attempts = 1), tail[2])
        AdbFix.VERIFIED_PROPERTIES.forEachIndexed { index, property ->
            val started = tail[3 + index * 2] as ApplyProgress.ReadbackStarted
            assertEquals(property, started.property)
            val finished = tail[4 + index * 2] as ApplyProgress.ReadbackFinished
            assertEquals(property, finished.check.property)
            assertTrue(finished.check.passed)
        }
    }

    @Test
    fun `runner timeout for one property does not stop the rest`() {
        val h = Harness(setprop = { property, _ ->
            if (property.name == "persist.adb.tcpip") {
                ExecOutcome(-1, "timeout after 2000ms", timedOut = true)
            } else {
                ExecOutcome(0, "")
            }
        })
        val result = h.engine.apply()

        assertEquals(12, result.results.size)
        assertEquals(12, h.setpropCalls.size)
        assertFalse(result.commandsSucceeded)
        assertFalse(result.succeeded)
        val failed = result.results.first { it.property.name == "persist.adb.tcpip" }
        assertEquals(-1, failed.exitCode)
        assertEquals(AdbFix.PropertyStatus.Timeout, failed.status)
        assertTrue(failed.output.contains("timeout"))
        assertTrue(result.results.filter { it.property.name != "persist.adb.tcpip" }.all { it.succeeded })
        // 自检通过也不能抵消命令失败。
        assertTrue(result.verification.passed)
    }

    @Test
    fun `non-zero exit code is classified as failed`() {
        val h = Harness(setprop = { property, _ ->
            if (property.name == "persist.adb.tcp.port") {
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
    fun `exception from runner is reported per command and logged`() {
        val h = Harness(setprop = { property, _ ->
            if (property.name == "ctl.restart") throw IllegalStateException("boom") else ExecOutcome(0, "")
        })
        val result = h.engine.apply()

        val failed = result.results.last()
        assertEquals("ctl.restart", failed.property.name)
        assertEquals(-1, failed.exitCode)
        assertEquals(AdbFix.PropertyStatus.Failed, failed.status)
        assertTrue(failed.output.contains("boom"))
        assertFalse(result.commandsSucceeded)
        assertTrue(h.logs.any { it.contains("ctl.restart error") && it.contains("boom") })
    }

    @Test
    fun `commands past the total budget are skipped and later timeouts are clamped`() {
        lateinit var h: Harness
        h = Harness(setprop = { _, _ ->
            h.nowMs += 2_500L
            ExecOutcome(0, "")
        })
        val result = h.engine.apply()

        // 第 1 条剩余预算 4000 → 按单条上限 2000；第 2 条只剩 1500 → 被压到 1500；之后预算耗尽全部跳过。
        assertEquals(listOf(2_000L, 1_500L), h.setpropCalls.map { it.second })
        assertEquals(2, h.setpropCalls.size)
        val skipped = result.results.drop(2)
        assertEquals(10, skipped.size)
        skipped.forEach {
            assertEquals(-1, it.exitCode)
            assertEquals(AdbFix.PropertyStatus.Skipped, it.status)
            assertEquals("skipped: total timeout 4000ms exceeded", it.output)
        }
        assertFalse(result.commandsSucceeded)
        assertTrue(h.logs.any { it.contains("skipped: total timeout 4000ms exceeded") })
    }

    @Test
    fun `verification keeps polling ss until port 5555 listens`() {
        val h = Harness(ssOutput = { attempt ->
            if (attempt >= 3) ExecOutcome(0, LISTEN_5555) else ExecOutcome(0, NOT_LISTENING)
        })
        val result = h.engine.apply()

        assertTrue(result.verification.listening)
        assertEquals(3, result.verification.attempts)
        assertEquals(3, h.ssInvocations().size)
        assertEquals(listOf(800L, 400L, 400L), h.sleeps)
        assertEquals(1_600L, result.verification.elapsedMs)
        assertTrue(result.succeeded)
    }

    @Test
    fun `verification fails when port never listens within the window`() {
        val h = Harness(ssOutput = { ExecOutcome(0, NOT_LISTENING) })
        val result = h.engine.apply()

        assertFalse(result.verification.listening)
        assertEquals(7, result.verification.attempts)
        assertEquals(3_500L, result.verification.elapsedMs)
        assertEquals(800L, h.ssInvocations().first().second)
        assertEquals(300L, h.ssInvocations().last().second) // 末次探测被窗口剩余时间压低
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

        assertTrue(result.verification.listening)
        assertFalse(result.verification.passed)
        assertFalse(result.succeeded)
        val localInit = result.verification.checks.first { it.property.name == "persist.adb.local_init" }
        assertEquals("true", localInit.actual)
        assertFalse(localInit.passed)
        assertTrue(result.verification.checks.first { it.property.name == "service.adb.listen_addrs" }.passed)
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

        assertTrue(result.verification.listening)
        assertFalse(result.verification.passed)
        result.verification.checks.forEach {
            assertEquals("", it.actual)
            assertFalse(it.passed)
        }
        assertTrue(h.logs.any { it.contains("getprop service.adb.listen_addrs failed") })
    }

    @Test
    fun `ss non-zero exit is treated as not listening even if output mentions 5555`() {
        val h = Harness(ssOutput = { ExecOutcome(1, LISTEN_5555) })
        val result = h.engine.apply()

        assertFalse(result.verification.listening)
        assertFalse(result.verification.passed)
        assertTrue(result.verification.attempts > 0)
    }

    @Test
    fun `ss exception during verification is caught and logged`() {
        val h = Harness(ssOutput = { throw IllegalStateException("no ss binary") })
        val result = h.engine.apply()

        assertFalse(result.verification.listening)
        assertTrue(h.logs.any { it.contains("verify ss failed") && it.contains("no ss binary") })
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
        assertTrue("elapsed=${elapsedMs}ms", elapsedMs < 3_000L)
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
