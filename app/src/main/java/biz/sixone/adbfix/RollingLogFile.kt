package biz.sixone.adbfix

import java.io.File
import java.io.FileOutputStream

/**
 * 按大小滚动的日志文件。
 *
 * 当前文件 [file] 写满 [maxBytes] 时转存为 `file.1`，更早的依次后移，
 * 超过 [archives] 份的最旧归档自动删除。磁盘占用有硬上限：
 * 当前文件 + archives 份归档，每份不超过 maxBytes（单条日志本身超过 maxBytes 时以该条为准）。
 * 默认 64 KB × (1 + 1) ≈ 128 KB。
 */
class RollingLogFile(
    val file: File,
    private val maxBytes: Long = DEFAULT_MAX_BYTES,
    private val archives: Int = DEFAULT_ARCHIVES,
) {
    init {
        require(maxBytes > 0) { "maxBytes must be positive" }
        require(archives >= 0) { "archives must not be negative" }
    }

    /** 追加一行日志；写入后若超限则先滚动。写入/滚动异常的传播由调用方决定如何处理。 */
    @Synchronized
    fun append(line: String) {
        val bytes = (line + "\n").toByteArray(Charsets.UTF_8)
        if (file.length() > 0 && file.length() + bytes.size > maxBytes) {
            rotate()
        }
        FileOutputStream(file, true).use { it.write(bytes) }
    }

    /** 当前文件及全部归档，顺序为“当前文件、.1、.2…”。 */
    fun files(): List<File> = listOf(file) + (1..archives).map { archive(it) }

    private fun archive(index: Int): File = File(file.parentFile, "${file.name}.$index")

    private fun rotate() {
        if (archives == 0) {
            file.delete()
            return
        }
        // 先删最旧的归档，再把其余归档依次后移，最后把当前文件转存为 .1。
        archive(archives).delete()
        for (index in archives - 1 downTo 1) {
            val from = archive(index)
            if (from.exists()) from.renameTo(archive(index + 1))
        }
        if (file.exists() && !file.renameTo(archive(1))) {
            // 改名为归档失败时宁可丢弃旧内容，也不让当前文件无限增长。
            file.delete()
        }
    }

    companion object {
        const val DEFAULT_MAX_BYTES = 64L * 1024
        const val DEFAULT_ARCHIVES = 1
    }
}
