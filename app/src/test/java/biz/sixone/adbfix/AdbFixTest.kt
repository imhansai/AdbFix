package biz.sixone.adbfix

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdbFixTest {
    @Test
    fun `property list keeps key magic values and restarts adbd last`() {
        assertEquals(
            listOf(
                "persist.adb.local_init",
                "persist.service.adb.button.visible",
                "persist.vendor.bosch.usb2.mode",
                "persist.sys.usb.config",
                "persist.vendor.usb.config",
                "service.adb.listen_addrs",
            ),
            AdbFix.CONFIG_PROPERTIES.map { it.name },
        )
        assertEquals(7, AdbFix.PROPERTIES.size)
        assertEquals(6, AdbFix.CONFIG_PROPERTIES.size)
        assertEquals(
            AdbFix.Property("persist.adb.local_init", "local_init_enable"),
            AdbFix.PROPERTIES.first(),
        )
        assertEquals(
            AdbFix.Property("service.adb.listen_addrs", "tcp:5555"),
            AdbFix.PROPERTIES.first { it.name == "service.adb.listen_addrs" },
        )
        assertEquals(
            AdbFix.Property("ctl.restart", "adbd"),
            AdbFix.PROPERTIES.last(),
        )
        assertEquals(AdbFix.PROPERTIES.last(), AdbFix.RESTART_ACTION)
        assertEquals(7, AdbFix.PROPERTIES.map { it.name }.distinct().size)
        assertFalse("ctl.restart" in AdbFix.CONFIG_PROPERTIES.map { it.name })
    }

    @Test
    fun `command builds setprop argv`() {
        assertEquals(
            listOf("/system/bin/setprop", "persist.adb.local_init", "local_init_enable"),
            AdbFix.command(AdbFix.PROPERTIES.first()),
        )
    }

    @Test
    fun `verified properties are configurable properties with same values`() {
        AdbFix.VERIFIED_PROPERTIES.forEach { check ->
            assertTrue(check.name, check in AdbFix.CONFIG_PROPERTIES)
        }
    }

    @Test
    fun `isPortListening matches common ss -ltn address forms`() {
        listOf(
            "State Recv-Q Send-Q Local Address:Port Peer Address:Port\nLISTEN 0 128 *:5555 *:*",
            "LISTEN 0 128 0.0.0.0:5555 0.0.0.0:*",
            "LISTEN 0 128 [::]:5555 [::]:*",
            "LISTEN 0 4 127.0.0.1:5555 0.0.0.0:*",
            "tcp LISTEN 0 4096 *:5555 *:*",
        ).forEach { assertTrue(it, AdbFix.isPortListening(it)) }
    }

    @Test
    fun `isPortListening rejects other ports and empty output`() {
        listOf(
            "",
            "LISTEN 0 128 *:55550 *:*",
            "LISTEN 0 128 *:15555 *:*",
            "LISTEN 0 128 *:5037 *:*",
            "LISTEN 0 128 *:5556 *:*",
            "LISTEN 0 128 *:55555 *:*",
        ).forEach { assertFalse(it, AdbFix.isPortListening(it)) }
    }

    @Test
    fun `verification requires listener and matching properties`() {
        val goodChecks = AdbFix.VERIFIED_PROPERTIES.map { AdbFix.PropCheck(it, it.value) }
        assertTrue(AdbFix.Verification(listening = true, attempts = 1, elapsedMs = 100, checks = goodChecks).passed)

        val notListening = AdbFix.Verification(listening = false, attempts = 7, elapsedMs = 3500, checks = goodChecks)
        assertFalse(notListening.passed)

        val mismatched = AdbFix.Verification(
            listening = true,
            attempts = 1,
            elapsedMs = 100,
            checks = AdbFix.VERIFIED_PROPERTIES.map {
                AdbFix.PropCheck(it, if (it.name == "persist.adb.local_init") "true" else it.value)
            },
        )
        assertFalse(mismatched.passed)
        assertFalse(mismatched.checks.first().passed)
        assertTrue(mismatched.checks.last().passed)

        assertFalse(AdbFix.PropCheck(AdbFix.VERIFIED_PROPERTIES.first(), "").passed)
    }

    @Test
    fun `property result success follows classified status`() {
        val property = AdbFix.CONFIG_PROPERTIES.first()
        assertTrue(AdbFix.PropertyResult(property, 0, status = AdbFix.PropertyStatus.Success).succeeded)
        assertFalse(AdbFix.PropertyResult(property, -1, status = AdbFix.PropertyStatus.Timeout).succeeded)
        assertFalse(AdbFix.PropertyResult(property, 0, status = AdbFix.PropertyStatus.Skipped).succeeded)
    }

    @Test
    fun `result succeeded requires commands restart and verification all passing`() {
        val allOk = AdbFix.CONFIG_PROPERTIES.map {
            AdbFix.PropertyResult(it, exitCode = 0, status = AdbFix.PropertyStatus.Success)
        }
        val restartOk = AdbFix.PropertyResult(AdbFix.RESTART_ACTION, exitCode = 0, status = AdbFix.PropertyStatus.Success)
        val restartFailed = AdbFix.PropertyResult(
            AdbFix.RESTART_ACTION,
            exitCode = 1,
            status = AdbFix.PropertyStatus.Failed,
        )
        val good = AdbFix.Verification(
            listening = true,
            attempts = 1,
            elapsedMs = 100,
            checks = AdbFix.VERIFIED_PROPERTIES.map { AdbFix.PropCheck(it, it.value) },
        )

        assertTrue(AdbFix.Result("t", allOk, good, restartOk).succeeded)

        val verifyFailed = AdbFix.Result("t", allOk, good.copy(listening = false), restartOk)
        assertTrue(verifyFailed.commandsSucceeded)
        assertTrue(verifyFailed.restarted)
        assertFalse(verifyFailed.succeeded)

        val unverified = AdbFix.Result("t", allOk, verification = null, restart = restartOk)
        assertTrue(unverified.commandsSucceeded)
        assertTrue(unverified.restarted)
        assertFalse(unverified.succeeded)

        val restartFailedResult = AdbFix.Result("t", allOk, good, restartFailed)
        assertTrue(restartFailedResult.commandsSucceeded)
        assertFalse(restartFailedResult.restarted)
        assertFalse(restartFailedResult.succeeded)

        val noRestart = AdbFix.Result("t", allOk, good)
        assertFalse(noRestart.restarted)
        assertFalse(noRestart.succeeded)

        val cmdFailed = AdbFix.Result(
            timestamp = "t",
            results = allOk.dropLast(1) + AdbFix.PropertyResult(
                AdbFix.CONFIG_PROPERTIES.last(),
                exitCode = -1,
                status = AdbFix.PropertyStatus.Failed,
            ),
            verification = good,
            restart = restartOk,
        )
        assertFalse(cmdFailed.commandsSucceeded)
        assertFalse(cmdFailed.succeeded)
    }

    @Test
    fun `live state passed requires listener and every config property matching`() {
        val good = AdbFix.CONFIG_PROPERTIES.map { AdbFix.PropCheck(it, it.value) }
        assertTrue(AdbFix.LiveState("t", good, listening = true).passed)
        assertFalse(AdbFix.LiveState("t", good, listening = false).passed)
        assertFalse(AdbFix.LiveState("t", good.dropLast(1), listening = true).passed)

        val mismatched = good.toMutableList().also {
            it[0] = AdbFix.PropCheck(AdbFix.CONFIG_PROPERTIES[0], "true")
        }
        assertFalse(AdbFix.LiveState("t", mismatched, listening = true).passed)
        assertFalse(AdbFix.failedState("t").passed)
    }
}
