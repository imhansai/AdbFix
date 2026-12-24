package biz.sixone.adbfix

import java.io.File
import java.io.FileOutputStream

/**
 * 按大小滚动的日志文件：当前文件将超 [maxBytes] 时转存为 `.1`，更早的后移，超出 [archives] 的最旧归档自动删除。
 * 默认上限 64 KB × (1 当前 + 1 归档) ≈ 128 KB；单条日志超过 maxBytes 时仍完整写入一次。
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

    /** 追加一行；写入将超限时先滚动。 */
    @Synchronized
    fun append(line: String) {
        val bytes = (line + "\n").toByteArray(Charsets.UTF_8)
        if (file.length() > 0 && file.length() + bytes.size > maxBytes) {
            rotate()
        }
        FileOutputStream(file, true).use { it.write(bytes) }
    }

    /** 当前文件及归档（当前、.1、.2…）。 */
    fun files(): List<File> = listOf(file) + (1..archives).map { archive(it) }

    private fun archive(index: Int): File = File(file.parentFile, "${file.name}.$index")

    private fun rotate() {
        if (archives == 0) {
            file.delete()
            return
        }
        archive(archives).delete()
        for (index in archives - 1 downTo 1) {
            val from = archive(index)
            if (from.exists()) from.renameTo(archive(index + 1))
        }
        if (file.exists() && !file.renameTo(archive(1))) {
            // 改名失败时丢弃旧内容，保证当前文件不无限增长。
            file.delete()
        }
    }

    companion object {
        const val DEFAULT_MAX_BYTES = 64L * 1024
        const val DEFAULT_ARCHIVES = 1
    }
}
