package biz.sixone.adbfix

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class RollingLogFileTest {
    @get:Rule
    val temp = TemporaryFolder()

    /** 生成一行 ASCII 日志，UTF-8 字节数（含末尾换行）恰好为 [totalBytes]。 */
    private fun line(tag: String, totalBytes: Int): String {
        require(tag.length <= totalBytes - 1) { "tag too long" }
        return tag + "x".repeat(totalBytes - 1 - tag.length)
    }

    @Test
    fun `rotates current file into archive before it would exceed max bytes`() {
        val file = File(temp.root, "adbfix.log")
        val archive = File(temp.root, "adbfix.log.1")
        val log = RollingLogFile(file, maxBytes = 100, archives = 1)

        log.append(line("L1", 40))
        log.append(line("L2", 40))
        assertFalse(archive.exists())
        assertEquals(80L, file.length())

        log.append(line("L3", 40))
        assertTrue(archive.exists())
        assertEquals(40L, file.length())
        assertTrue(file.readText().startsWith("L3"))
        assertTrue(archive.readText().startsWith("L1"))
        assertTrue(archive.readText().contains("L2"))
        assertEquals(listOf(file, archive), log.files())
    }

    @Test
    fun `keeps only configured number of archives and deletes oldest`() {
        val file = File(temp.root, "adbfix.log")
        val log = RollingLogFile(file, maxBytes = 100, archives = 1)

        // 5 行 × 40 字节 = 200 字节，滚动两次；最旧的 L1/L2 随旧归档一起被删除。
        (1..5).forEach { log.append(line("L$it", 40)) }

        val archive = File(temp.root, "adbfix.log.1")
        assertTrue(file.readText().contains("L5"))
        assertTrue(archive.readText().contains("L3"))
        assertTrue(archive.readText().contains("L4"))
        assertFalse(archive.readText().contains("L1"))
        assertFalse(archive.readText().contains("L2"))
        assertFalse(File(temp.root, "adbfix.log.2").exists())
        assertEquals(2, file.parentFile!!.listFiles()!!.size)
    }

    @Test
    fun `total disk usage stays bounded across many appends`() {
        val file = File(temp.root, "adbfix.log")
        val maxBytes = 200L
        val archives = 2
        val log = RollingLogFile(file, maxBytes, archives)

        val totalLines = 500
        (1..totalLines).forEach { log.append(line("L$it", 50)) }

        val files = log.files()
        assertEquals(3, files.count { it.exists() })
        assertTrue(files.all { it.length() <= maxBytes })
        assertTrue(files.sumOf { it.length() } <= maxBytes * (archives + 1))
        assertTrue(file.readText().contains("L$totalLines"))
    }

    @Test
    fun `new instance reuses existing file on disk`() {
        val file = File(temp.root, "adbfix.log")
        RollingLogFile(file, maxBytes = 100, archives = 1).append(line("L1", 60))

        val second = RollingLogFile(file, maxBytes = 100, archives = 1)
        second.append(line("L2", 60))

        val archive = File(temp.root, "adbfix.log.1")
        assertTrue(archive.readText().contains("L1"))
        assertTrue(file.readText().contains("L2"))
    }

    @Test
    fun `single line larger than limit is written once and archived on next append`() {
        val file = File(temp.root, "adbfix.log")
        val log = RollingLogFile(file, maxBytes = 100, archives = 1)
        val big = "B".repeat(500)

        log.append(big)
        assertEquals(501L, file.length())

        log.append(line("after", 10))
        val archive = File(temp.root, "adbfix.log.1")
        assertTrue(archive.readText().contains(big))
        assertEquals(10L, file.length())
        assertEquals(511L, log.files().sumOf { it.length() })
    }

    @Test
    fun `zero archives truncates instead of archiving`() {
        val file = File(temp.root, "adbfix.log")
        val log = RollingLogFile(file, maxBytes = 100, archives = 0)

        (1..5).forEach { log.append(line("L$it", 40)) }

        assertEquals(40L, file.length())
        assertTrue(file.readText().contains("L5"))
        assertFalse(file.readText().contains("L4"))
        assertFalse(File(temp.root, "adbfix.log.1").exists())
    }
}
