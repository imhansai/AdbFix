package biz.sixone.adbfix

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EnvironmentProbeTest {

    private class FakeRunner(
        private val handler: (List<String>) -> ExecOutcome,
    ) : CommandRunner {
        val calls = mutableListOf<Pair<List<String>, Long>>()

        override fun run(argv: List<String>, timeoutMs: Long): ExecOutcome {
            calls += argv to timeoutMs
            return handler(argv)
        }
    }

    private val healthy = mapOf(
        listOf(EnvironmentProbe.GETENFORCE) to "Permissive\n",
        listOf(AdbFixEngine.GETPROP, "ro.debuggable") to "1\n",
        listOf(AdbFixEngine.GETPROP, "ro.build.type") to "userdebug\n",
        listOf(AdbFixEngine.GETPROP, "ro.build.version.release") to "11\n",
    )

    @Test
    fun `probe reads selinux and build properties with expected commands`() {
        val runner = FakeRunner { argv -> ExecOutcome(0, healthy.getValue(argv)) }
        val info = EnvironmentProbe(runner).probe()

        assertEquals("Permissive", info.selinuxMode)
        assertEquals("1", info.debugBuild)
        assertEquals("userdebug", info.buildType)
        assertEquals("11", info.androidRelease)
        assertEquals(
            listOf(
                listOf(EnvironmentProbe.GETENFORCE),
                listOf(AdbFixEngine.GETPROP, "ro.debuggable"),
                listOf(AdbFixEngine.GETPROP, "ro.build.type"),
                listOf(AdbFixEngine.GETPROP, "ro.build.version.release"),
            ),
            runner.calls.map { it.first },
        )
        assertTrue(runner.calls.all { it.second == 1_000L })
        assertEquals(true, info.isPermissive)
        assertEquals(true, info.isDebuggable)
    }

    @Test
    fun `isPermissive and isDebuggable are tri-state`() {
        val enforcing = EnvironmentInfo("Enforcing", "0", "user", "14")
        assertEquals(false, enforcing.isPermissive)
        assertEquals(false, enforcing.isDebuggable)

        val unknown = EnvironmentInfo("", "", "", "")
        assertNull(unknown.isPermissive)
        assertNull(unknown.isDebuggable)

        val odd = EnvironmentInfo("Disabled", "yes", "", "")
        assertNull(odd.isPermissive)
        assertNull(odd.isDebuggable)
    }

    @Test
    fun `failed or throwing commands only blank their own fields`() {
        val runner = FakeRunner { argv ->
            when (argv) {
                listOf(EnvironmentProbe.GETENFORCE) -> ExecOutcome(1, "Enforcing") // 非零退出按失败处理
                listOf(AdbFixEngine.GETPROP, "ro.debuggable") -> throw IllegalStateException("boom")
                else -> ExecOutcome(0, healthy.getValue(argv))
            }
        }
        val info = EnvironmentProbe(runner).probe()

        assertEquals("", info.selinuxMode)
        assertEquals("", info.debugBuild)
        assertEquals("userdebug", info.buildType)
        assertEquals("11", info.androidRelease)
        assertNull(info.isPermissive)
        assertNull(info.isDebuggable)
        assertFalse(info.isPermissive == false || info.isDebuggable == false)
    }

    @Test
    fun `takes first non-empty trimmed line of multi-line output`() {
        val runner = FakeRunner { argv ->
            if (argv == listOf(EnvironmentProbe.GETENFORCE)) {
                ExecOutcome(0, "\n  Permissive  \nextra line")
            } else {
                ExecOutcome(0, "  value  \n")
            }
        }
        val info = EnvironmentProbe(runner).probe()

        // 取首个非空行并去掉首尾空白；其余行忽略。
        assertEquals("Permissive", info.selinuxMode)
        assertEquals(true, info.isPermissive)
        assertEquals("value", info.debugBuild)
        assertEquals("value", info.buildType)
    }

    @Test
    fun `readAdbEnabled parses settings output and tolerates unknown values`() {
        var output = "1\n"
        val expected = listOf(EnvironmentProbe.SETTINGS, "get", "global", "adb_enabled")
        val runner = FakeRunner { argv ->
            assertEquals(expected, argv)
            ExecOutcome(0, output)
        }
        val probe = EnvironmentProbe(runner)

        assertEquals(true, probe.readAdbEnabled())
        output = "0\n"
        assertEquals(false, probe.readAdbEnabled())
        output = "null\n"
        assertNull(probe.readAdbEnabled())
        output = ""
        assertNull(probe.readAdbEnabled())
        assertEquals(4, runner.calls.size)
        assertTrue(runner.calls.all { it.second == 1_000L })
    }
}
