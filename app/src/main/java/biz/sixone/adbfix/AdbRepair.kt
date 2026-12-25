package biz.sixone.adbfix

/** 修复计划：按实时检查结果筛选属性不一致的配置项；只返回配置属性，重启与否由执行门禁决定。 */
object AdbRepair {
    /** 属性不一致的配置项索引（对应 [AdbFix.CONFIG_PROPERTIES]）。 */
    fun abnormalIndices(state: AdbFix.LiveState): List<Int> =
        AdbFix.CONFIG_PROPERTIES.indices.filter { index ->
            val check = state.checks.getOrNull(index)
            check == null || !check.passed
        }

    fun propertiesToRetry(state: AdbFix.LiveState): List<AdbFix.Property> {
        if (state.passed) return emptyList()
        return abnormalIndices(state).map { AdbFix.CONFIG_PROPERTIES[it] }
    }
}
