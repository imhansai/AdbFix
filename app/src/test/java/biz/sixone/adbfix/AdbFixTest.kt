package biz.sixone.adbfix

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdbFixTest {
    @Test
    fun `property list keeps key magic values and restarts adbd last`() {
        assertEquals(12, AdbFix.PROPERTIES.size)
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
        assertEquals(12, AdbFix.PROPERTIES.map { it.name }.distinct().size)
    }

    @Test
    fun `command builds setprop argv`() {
        assertEquals(
            listOf("/system/bin/setprop", "persist.adb.local_init", "local_init_enable"),
            AdbFix.command(AdbFix.PROPERTIES.first()),
        )
    }

    @Test
    fun `property status maps exit code and output to user-facing categories`() {
        val prop = AdbFix.PROPERTIES.first()
        assertEquals(AdbFix.PropertyStatus.Success, AdbFix.PropertyResult(prop, exitCode = 0).status)
        assertEquals(AdbFix.PropertyStatus.Failed, AdbFix.PropertyResult(prop, 1, "Failed to set property").status)
        assertEquals(AdbFix.PropertyStatus.Failed, AdbFix.PropertyResult(prop, -1).status)
        assertEquals(
            AdbFix.PropertyStatus.Timeout,
            AdbFix.PropertyResult(prop, -1, "timeout after 2000ms").status,
        )
        assertEquals(
            AdbFix.PropertyStatus.Timeout,
            AdbFix.PropertyResult(prop, -1, "timeout after 1500ms out=partial").status,
        )
        assertEquals(
            AdbFix.PropertyStatus.Skipped,
            AdbFix.PropertyResult(prop, -1, "skipped: total timeout 4000ms exceeded").status,
        )
        assertEquals(
            AdbFix.PropertyStatus.Failed,
            AdbFix.PropertyResult(prop, -1, "java.lang.IllegalStateException: boom").status,
        )
    }

    @Test
    fun `verified properties are part of property list with same values`() {
        AdbFix.VERIFIED_PROPERTIES.forEach { check ->
            assertTrue(check.name, check in AdbFix.PROPERTIES)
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
    fun `result succeeded requires commands and verification both passing`() {
        val allOk = AdbFix.PROPERTIES.map { AdbFix.PropertyResult(it, exitCode = 0) }
        val good = AdbFix.Verification(
            listening = true,
            attempts = 1,
            elapsedMs = 100,
            checks = AdbFix.VERIFIED_PROPERTIES.map { AdbFix.PropCheck(it, it.value) },
        )

        assertTrue(AdbFix.Result("t", allOk, good).succeeded)

        val verifyFailed = AdbFix.Result("t", allOk, good.copy(listening = false))
        assertTrue(verifyFailed.commandsSucceeded)
        assertFalse(verifyFailed.succeeded)

        val cmdFailed = AdbFix.Result(
            timestamp = "t",
            results = allOk.dropLast(1) + AdbFix.PropertyResult(AdbFix.PROPERTIES.last(), exitCode = -1),
            verification = good,
        )
        assertFalse(cmdFailed.commandsSucceeded)
        assertFalse(cmdFailed.succeeded)
    }
}
