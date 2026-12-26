package biz.sixone.adbfix

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdbRepairTest {
    @Test
    fun `all success has no anomalies`() {
        val state = stateWith()

        assertTrue(state.passed)
        assertTrue(AdbRepair.abnormalIndices(state).isEmpty())
        assertTrue(AdbRepair.propertiesToRetry(state).isEmpty())
    }

    @Test
    fun `mismatched properties are selected in original order without restart`() {
        val state = stateWith(
            mismatches = mapOf(1 to "OFF", 3 to "", 5 to "tcp:5554"),
            listening = false,
        )

        assertEquals(listOf(1, 3, 5), AdbRepair.abnormalIndices(state))
        assertEquals(
            listOf(
                AdbFix.CONFIG_PROPERTIES[1],
                AdbFix.CONFIG_PROPERTIES[3],
                AdbFix.CONFIG_PROPERTIES[5],
            ),
            AdbRepair.propertiesToRetry(state),
        )
    }

    @Test
    fun `port not listening with matching properties has no config properties to retry`() {
        val state = stateWith(listening = false)

        assertFalse(state.passed)
        assertTrue(AdbRepair.abnormalIndices(state).isEmpty())
        assertTrue(AdbRepair.propertiesToRetry(state).isEmpty())
    }

    @Test
    fun `missing checks are treated as abnormal`() {
        val state = AdbFix.LiveState(
            timestamp = "t",
            checks = AdbFix.CONFIG_PROPERTIES.dropLast(1).map { AdbFix.PropCheck(it, it.value) },
            listening = true,
        )

        assertEquals(listOf(AdbFix.CONFIG_PROPERTIES.lastIndex), AdbRepair.abnormalIndices(state))
        assertEquals(
            listOf(AdbFix.CONFIG_PROPERTIES.last()),
            AdbRepair.propertiesToRetry(state),
        )
    }

    private fun stateWith(
        mismatches: Map<Int, String> = emptyMap(),
        listening: Boolean = true,
    ): AdbFix.LiveState = AdbFix.LiveState(
        timestamp = "2026-12-24 06:00:00",
        checks = AdbFix.CONFIG_PROPERTIES.mapIndexed { index, property ->
            AdbFix.PropCheck(property, mismatches[index] ?: property.value)
        },
        listening = listening,
    )
}
