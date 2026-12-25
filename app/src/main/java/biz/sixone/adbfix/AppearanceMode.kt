package biz.sixone.adbfix

/** 应用外观设置；[key] 用于持久化。 */
enum class AppearanceMode(val key: String) {
    FollowSystem("system"),
    Light("light"),
    Dark("dark");

    companion object {
        fun fromKey(key: String?): AppearanceMode =
            entries.firstOrNull { it.key == key } ?: FollowSystem
    }
}
