package biz.sixone.adbfix

/** 车机环境诊断信息（本方案能否生效的前提）；探测失败的项为空串。 */
data class EnvironmentInfo(
    val selinuxMode: String,
    val debugBuild: String,
    val buildType: String,
    val androidRelease: String,
) {
    /** SELinux 是否 Permissive；未知为 null。 */
    val isPermissive: Boolean?
        get() = when (selinuxMode) {
            "Permissive" -> true
            "Enforcing" -> false
            else -> null
        }

    /** ro.debuggable 是否为 1；未知为 null。 */
    val isDebuggable: Boolean?
        get() = when (debugBuild) {
            "1" -> true
            "0" -> false
            else -> null
        }
}

/** 读取 getenforce、ro.debuggable、ro.build.type、Android 版本；单条失败或异常只把该项置空。 */
class EnvironmentProbe(
    private val runner: CommandRunner,
    private val timeoutMs: Long = 1_000L,
) {
    fun probe(): EnvironmentInfo = EnvironmentInfo(
        selinuxMode = query(listOf(GETENFORCE)),
        debugBuild = query(listOf(AdbFixEngine.GETPROP, "ro.debuggable")),
        buildType = query(listOf(AdbFixEngine.GETPROP, "ro.build.type")),
        androidRelease = query(listOf(AdbFixEngine.GETPROP, "ro.build.version.release")),
    )

    private fun query(argv: List<String>): String = try {
        val outcome = runner.run(argv, timeoutMs)
        if (outcome.exitCode == 0) {
            outcome.output.lineSequence()
                .map { it.trim() }
                .firstOrNull { it.isNotEmpty() }
                .orEmpty()
        } else {
            ""
        }
    } catch (_: Throwable) {
        ""
    }

    companion object {
        const val GETENFORCE = "/system/bin/getenforce"
    }
}
