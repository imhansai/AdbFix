# AdbFix（adb修复）

让 2025 款星越L（`KX11_A2`）开机自动监听 ADB `5555` 端口。

- 适用系统：Android 11 / SDK 30（`ecarx-userdebug 11`）
- 前提条件：`ro.debuggable=1`、SELinux `Permissive`
- 实测环境：2025 款星越L（ECARX 8155 / 银河OS）
- 应用包名：`biz.sixone.adbfix`

## 功能

- 开机自动配置，让 `adbd` 监听 5555 端口
- 打开应用或回到前台时自动检查端口和配置
- 异常时可「尝试修复」，只写入异常项并回读验证
- 环境诊断：SELinux、`ro.debuggable`、`ro.build.type`、Android 版本
- 外观设置：跟随系统 / 浅色 / 深色
- 只写两项 ADB 属性，不改 USB 模式，不影响车机 USB host（如接 U 盘）

## 工作原理

车机 `adbd` 的 TCP 监听只依赖两项属性：

| 属性 | 值 | 特点 |
| --- | --- | --- |
| `persist.adb.local_init` | `local_init_enable` | 持久属性；必须是这个完整字符串，写成 `1`/`true` 无效 |
| `service.adb.listen_addrs` | `tcp:5555` | 运行期属性；重启后会被清空 |

应用在系统广播 `BOOT_COMPLETED` 时依次执行：

1. 写入 `persist.adb.local_init=local_init_enable`
2. 写入 `service.adb.listen_addrs=tcp:5555`
3. 执行 `setprop ctl.restart adbd`

补充说明：

- 只写 `persist.adb.tcp.port` 或执行 `adb tcpip 5555`，在 25 款上都不足以开启 5555。
- `persist.adb.local_init=local_init_enable` 且 `listen_addrs` 为空时，adbd 会监听 `*:7777`；未开启 `local_init` 时不会启动任何 TCP 监听。
- 应用不修改 `persist.vendor.bosch.usb2.mode` 等 USB 属性。车机系统可能把 USB 切到 host 模式，此时 USB ADB 不可用，但 Wi-Fi 的 5555 仍可使用（见「常见问题」）。

## 使用

1. 安装 Debug APK 后，先打开应用一次（Android 11 需启动一次才能收到开机广播）。
2. 重启车机，等待约 1 分钟，或直接打开应用查看状态。
3. 电脑连接车机同一网络后执行：

```sh
adb connect <车机IP>:5555
adb devices
```

应用界面说明：

- **左侧**：端口主状态与「尝试修复」按钮、环境诊断、外观设置。
- **右侧**：两项配置卡片（本地初始化 / 监听地址），下方是「配置写入 → 重启 adbd → 验证回读」流程条。

## 手动命令

已有 USB ADB 或 5555 ADB 时，可直接手动执行：

```sh
adb shell 'settings put global adb_enabled 1'
adb shell 'setprop persist.adb.local_init local_init_enable'
adb shell 'setprop service.adb.listen_addrs tcp:5555'
adb shell 'setprop ctl.restart adbd'
# 等 4~6 秒后确认端口
adb shell 'ss -ltn | grep :5555'
```

注意事项：

- 用 `ctl.restart adbd`，不要用 `stop adbd`（可能导致 USB 断开且无法自动恢复）。
- `persist.adb.tcp.port`、`persist.adb.tcpip`、`service.adb.tcp.port`、`persist.sv.*` 均非必需，遗留旧值不影响使用。
- 若需要 USB ADB 或固定 `peripheral`，可另行手动设置（应用不写入，会占用 USB host 角色）：

```sh
adb shell 'setprop persist.service.adb.button.visible ON'
adb shell 'setprop persist.vendor.bosch.usb2.mode peripheral'
adb shell 'setprop persist.sys.usb.config diag,adb'
adb shell 'setprop persist.vendor.usb.config diag,adb'
```

## 构建与安装

需要 JDK 17+、Android SDK（compileSdk / targetSdk 37）。

```sh
# 构建 Debug APK
./gradlew assembleDebug

# 安装并首次启动
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n biz.sixone.adbfix/.MainActivity

# 运行单元测试
./gradlew testDebugUnitTest

# 可选：不重启直接触发一次配置
adb shell am broadcast -n biz.sixone.adbfix/.BootReceiver -a biz.sixone.adbfix.action.APPLY
```

- Debug APK 产物：`app/build/outputs/apk/debug/app-debug.apk`
- Release 构建 `./gradlew assembleRelease` 默认未签名，需自行用 `apksigner` 签名。
- 旧包 `com.smartcabin.adbfix` 与当前包名、签名不同，需先卸载再安装。

## 实车验证

- **2026-12-29**：清空其他属性后重启，应用只写上述两项即可自动恢复 5555，`adb connect <车机IP>:5555` 验证成功；系统侧保持 USB host 模式（`usb2.mode=host`），USB ADB 不作为保证项。
- **2026-12-25**：确认两项配置为最小集合，其余属性可移除。
- 开机约 1 分钟后 `ss -ltn | grep :5555` 应看到 `*:5555`；应用显示「已监听」和 `2 / 2 正常`。

## 安全与边界

- 普通应用实现，不需要 root、Magisk，也不修改系统分区。
- 应用权限仅 `RECEIVE_BOOT_COMPLETED`；`BootReceiver` 额外由 `android.permission.DUMP` 保护，普通第三方应用无法触发自定义广播。
- 5555 监听所有网卡（`*:5555`），请仅在可信网络使用，不要暴露到公网；不用时可撤销 ADB 授权。
- `adb root` 为临时 root，重启车机后失效；系统自带 `su` 可用，但本应用不依赖它。
- SELinux 变为 `Enforcing` 后，应用可能无法写入属性或重启 adbd。

## 常见问题

**如何查看日志？**

- logcat 标签：`AdbFix`
- 应用日志文件：`/data/data/biz.sixone.adbfix/files/adbfix.log`（单文件 64 KB，保留 1 份归档）

**开机后 5555 没有监听？**

检查 `getprop persist.adb.local_init` 是否为 `local_init_enable`、`getprop service.adb.listen_addrs` 是否为 `tcp:5555`；确认应用已启动过且未被强行停止。

**开机后 USB ADB 没有？**

应用不修改 USB 模式，车机可能自动切到 host。使用 Wi-Fi `adb connect <车机IP>:5555`；确需 USB ADB 时按上方「手动命令」补充设置 USB 相关属性。

**执行 `adb tcpip 5555` 仍不生效？**

正常。25 款需要 `persist.adb.local_init=local_init_enable` 加 `service.adb.listen_addrs=tcp:5555`，并重启 adbd。

**`adb root` 后看到 5037 端口？**

那是本地 ADB host server，不是 5555 transport。

**OTA 或恢复出厂后失效？**

系统可能清除应用或属性：重新安装 → 启动一次 → 重启验证。

## 卸载与回退

```sh
# 卸载应用
adb uninstall biz.sixone.adbfix

# 清理 5555 相关属性并重启 adbd
adb shell 'setprop persist.adb.local_init ""'
adb shell 'setprop service.adb.listen_addrs ""'
adb shell 'setprop ctl.restart adbd'
```

- 卸载不会自动清除 `persist.*` 属性，需要按上面命令手动清理。
- 应用不修改 USB 模式、工程模式 ADB 开关显隐及 USB 配置属性。
- 如需撤销临时 root，执行 `adb unroot` 后重启车机。

## 工程结构

- Kotlin 2.2.10、AGP 9.5.3、Gradle 9.9.4、Jetpack Compose + Material 3 Expressive
- `app/src/main/java/biz/sixone/adbfix/`
  - `AdbFix.kt` / `AdbFixEngine.kt` / `AdbRepair.kt`：配置、检查与修复流程
  - `BootReceiver.kt` / `MainActivity.kt` / `EnvironmentProbe.kt`：开机触发、入口与环境诊断
  - `data/`：仓库与设置持久化
  - `ui/`：界面与主题

## 许可

本项目采用 [MIT License](LICENSE)。
