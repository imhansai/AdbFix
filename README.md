# AdbFix（adb修复）— ADB 5555 持久化 + Root 说明（星越L 25款 / 银河OS / ECARX 8155）

> 适用：2025 款星越L（`KX11_A2`，`<设备序列号>`，Android 11 / SDK 30，`ecarx-userdebug 11`）。
> 本文是 ADB / 5555 / root 的唯一说明文档；2026-12-16 实车验证，2026-12-25 与 2026-12-29 两次精简验证。

## 作用
开机自动让车机 `adbd` 监听 `5555`（ADB over TCP）：

- 应用在 `BOOT_COMPLETED` 时只写两项配置并重启 `adbd`：`persist.adb.local_init=local_init_enable`、`service.adb.listen_addrs=tcp:5555`。
- **不改动 USB 模式**（不写 `persist.vendor.bosch.usb2.mode` 等），车机按系统默认机制使用 USB host（例如接 U 盘）；作为交换，USB ADB 是否出现由车机 USB 角色决定，ADB 通过 Wi-Fi 的 `<车机IP>:5555` 连接。

## 原理（实车验证）
- 车机 `adbd` 的 TCP 监听由两个关键点控制：
  - `persist.adb.local_init=local_init_enable`（注意是**魔法字符串**，不是 `1/true`）
  - `service.adb.listen_addrs=tcp:5555`（运行期属性，重启后丢失）
- 只写 `persist.adb.tcp.port=5555`、`persist.adb.tcpip=5555`，或执行 `adb tcpip 5555`，在 25 款上**都不足以**让 5555 监听；必须同时满足上面两点并重启 `adbd`。2026-12-25 精简验证确认 `persist.adb.tcp.port`、`persist.adb.tcpip`、`service.adb.tcp.port`、`persist.sv.debug.adb_enable`、`persist.sv.enable_adb_install` 均可移除。
- vendor `adbd` 启动时只读取 `service.adb.listen_addrs` 与 `persist.adb.local_init`：`listen_addrs` 为空且 `local_init=local_init_enable` 时自动监听 `*:7777`；`local_init` 未开启时不会启动任何 TCP 监听。
- 2026-12-29 实车精简验证：清空其余 4 项属性（`persist.service.adb.button.visible`、`persist.vendor.bosch.usb2.mode`、`persist.sys.usb.config`、`persist.vendor.usb.config`）后重启，AdbFix 开机只写上述两项，5555 自动监听成功并通过 Wi-Fi 连接验证；系统随后会把 `persist.vendor.bosch.usb2.mode` 设为 `host`、`persist.service.adb.button.visible` 设为 `OFF`（USB 控制器 `mode=host`、`usb2power=0`），因此应用不再保证 USB ADB。需要 USB ADB 或固定 `peripheral` 时，可另行手动设置 USB 相关属性（应用不写入，会占用 USB host 角色）。
- 背景：`SystemMonitor → ADB ON` 实际只写 `persist.service.adb.button.visible=ON`，用于在工程模式显示 ADB 开关；工程模式“ADB 模式”实际只写 `persist.vendor.bosch.usb2.mode=peripheral`。这两项与应用负责的 5555 监听相互独立，应用已不再写入。
- 重启后 `service.adb.listen_addrs` 丢失，所以 5555 不会自动监听；本应用在 `BOOT_COMPLETED` 时：
  1. 写入 `persist.adb.local_init=local_init_enable`
  2. 写入 `service.adb.listen_addrs=tcp:5555`
  3. 执行 `setprop ctl.restart adbd`
- 车机 `ro.debuggable=1`、SELinux 当前为 **Permissive**，普通应用可直接 `setprop` 和 `ctl.restart adbd`，所以本方案**不需要 root、不修改系统分区、不依赖 Magisk**。

## 技术栈与工程结构
- **语言**：Kotlin 2.2.10（AGP 9 内置 Kotlin 支持）
- **UI**：Jetpack Compose（BOM 2026.12.00）+ Material 3 Expressive（品牌紫主色、青绿验证色、琥珀提醒色，表面沿用官方基线色），单 Activity + 普通 `ViewModel`（工厂注入）+ StateFlow + Repository
  - 内容区宽度 ≥1600dp（含 1920×720 车机）时采用非对称双栏（左侧状态主面板 / 右侧配置与流程面板）；窄屏自动切为可滚动的单栏
  - 横屏沉浸，顶部用 `WindowInsets.safeDrawing` 并至少预留 48dp 安全区
  - 外观设置：环境诊断下方直接展示跟随系统 / 浅色 / 深色三项选择，DataStore Preferences 持久化（`adbfix_settings`）
  - 界面拆分为 `MainScreen`（自适应布局与顶栏）、`StatusPane`、`ConfigPane`、`LaunchScreen`（启动加载页）
  - 启动加载页：冷启动窗口只铺品牌紫底色（`Theme.AdbFix.Launch`），首帧起由 Compose `LaunchScreen` 展示唯一的「adb修复」加载画面（徽标、应用名、检查说明与进度条），实时检查完成后进入主界面，全程无黑屏/空白且不出现重复启动画面
- **数据**：`data/AdbFixRepository` 封装实时检查、修复与环境探测；`data/AppSettingsRepository` 封装 DataStore 外观设置；`data/BackgroundRunState` 协调同进程开机任务与界面检查。应用不保存执行记录，界面状态始终来自当前实时检查
- **构建**：Gradle 9.9.4（Wrapper）+ Android Gradle Plugin 9.5.3，Kotlin DSL + Version Catalog
- **SDK**：compileSdk / targetSdk 37（minorApiLevel 2），minSdk 30
- **项目名 / 包名**：`AdbFix` / `biz.sixone.adbfix`

```text
.
├── app/
│   ├── build.gradle.kts
│   └── src/
│       ├── main/
│       │   ├── AndroidManifest.xml
│       │   ├── java/biz/sixone/adbfix/
│       │   │   ├── AdbFix.kt          # 门面：常量、数据模型、ApplyProgress 进度事件、命令清单、日志、实时检查/修复入口
│       │   │   ├── AdbRepair.kt       # 修复计划：按实时状态筛选属性异常项（重启由执行门禁决定）
│       │   │   ├── AdbFixEngine.kt    # 核心流程：全量/子集 setprop、超时预算、自检与实时检查；CommandRunner 可注入
│       │   │   ├── AppearanceMode.kt  # 外观模式枚举与持久化 key
│       │   │   ├── RollingLogFile.kt  # 有上限的日志滚动：64 KB 当前文件 + 1 份归档，自动清理最旧
│       │   │   ├── EnvironmentProbe.kt # 环境诊断：getenforce、ro.debuggable、ro.build.type、Android 版本
│       │   │   ├── BootReceiver.kt    # 开机 / 覆盖安装 / 手动广播触发，goAsync + 托管协程作用域
│       │   │   ├── MainActivity.kt    # 单 Activity 入口
│       │   │   ├── data/              # AdbFixRepository / AppSettingsRepository（DataStore）/ BackgroundRunState
│       │   │   └── ui/                # MainScreen / StatusPane / ConfigPane / MainViewModel / Theme
│       │   └── res/                   # 字符串、主题（含深色）、自适应图标、品牌徽标
│       └── test/                      # JVM 单元测试（引擎、修复计划、执行器、环境探测、日志滚动、MainViewModel 状态与外观）
├── gradle/libs.versions.toml          # 依赖版本目录
├── build.gradle.kts / settings.gradle.kts / gradle.properties
└── gradlew / gradle/wrapper/
```

- 应用内命令清单在 `AdbFix.PROPERTIES`，顺序与下方手动命令一致（`ctl.restart adbd` 必须在最后）；实时检查与修复只把 2 个可回读属性作为 `CONFIG_PROPERTIES`，`ctl.restart` 作为独立的重启阶段。
- 三阶段门禁与超时：先按顺序写入配置属性（单条 `setprop` 超时 2 秒，配置与重启命令总预算 3.5 秒，其中至少预留 800ms 给重启，超预算记为 `rc=-1` 并跳过）。配置阶段会尝试全部配置项（修复时为全部异常项），结束后只要任一项失败/超时/跳过，就**不重启 adbd、不进入验证**；全部配置成功才执行 `ctl.restart adbd`，重启失败/跳过同样不验证；配置与重启都成功后才在 3.5 秒窗口内轮询 `ss -ltn` 检查 5555 并回读属性。开机路径在端口监听时只回读 2 个关键属性，端口未监听时跳过回读；超时强杀后的收尾等待计入预算，最坏约 9 秒，在开机广播 `goAsync` 的 10 秒限制内；配置失败路径最坏约 4 秒。修复路径端口未监听仍回读全部 2 项属性，最坏约 12 秒，不受 `goAsync` 限制。
- 实时检查与修复：打开界面或回到前台时调用 `AdbFix.inspect`，单次探测 5555 并回读全部 2 个配置属性，直接以当前实际值作为界面状态，不保存历史执行记录；回到前台时同时并行刷新环境诊断（探测失败保留上次有效结果）。点「尝试修复」时只写入属性不一致的项；仅当这些配置全部成功才重启 adbd，重启成功后一次回读全部 2 项属性作为最终状态（不再重复执行第二次实时检查）；配置或重启失败立即返回，不重启、不回读；若修复完成但端口仍未监听，则按需读取 `settings get global adb_enabled` 并在界面给出一次性提示（不持久化）。开机广播执行完整 2 项配置并遵循同样的重启与验证门禁，但不写持久化记录。`AdbFix.apply`、`inspect`、`repair` 均使用 `AdbFix` 单例的 `@Synchronized` 锁，开机/广播任务与界面操作在进程内串行执行。
- 日志：logcat 标签 `AdbFix`；文件 `/data/data/biz.sixone.adbfix/files/adbfix.log`（单文件上限 64 KB，写满后转存为同目录 `adbfix.log.1`，只保留 1 份归档，最旧的自动删除，磁盘总占用不超过约 128 KB）。

## 手动命令（不用应用时 / 排查用）
当前有 USB ADB 或 5555 ADB 时，用 root 执行：

```sh
adb root    # 临时 root；也可用 su 0 执行同样的 setprop
adb shell 'settings put global adb_enabled 1'
adb shell 'setprop persist.adb.local_init local_init_enable'
adb shell 'setprop service.adb.listen_addrs tcp:5555'
adb shell 'setprop ctl.restart adbd'
# 等 4~6 秒
adb shell 'ss -ltn | grep :5555'
```

要点：

- 用 `setprop ctl.restart adbd`，**不要 `stop adbd`**：从 `adb shell` 停止 adbd 会直接断开 USB，且不一定自动恢复。
- `persist.adb.local_init` 只能是 `local_init_enable`；写成 `true`/`1`/`false` 都不生效。
- `service.adb.listen_addrs` 不跨重启；应用的作用就是在每次开机时重放它和 `ctl.restart`。
- `adb root` 后 `adbd` 以 root 启动的 `*:5037` 是本地 ADB **host server**（不是 transport）；不要拿 5037 当 5555 用。
- `persist.adb.tcp.port`、`persist.adb.tcpip`、`persist.sv.*`、`service.adb.tcp.port` 经 2026-12-25 实车验证均可移除，应用不再写入；遗留旧值不影响使用。`persist.adb.tls_server.enable` 保持系统原值（应用不写入）。
- `settings put global adb_enabled 1` 用于确保系统 ADB 总开关开启，应用不写入（车机默认已开启）。
- 若需要开机后 USB ADB 或固定 `peripheral`，可另行手动设置（应用不写入，会占用 USB host 角色）：`persist.service.adb.button.visible=ON`、`persist.vendor.bosch.usb2.mode=peripheral`、`persist.sys.usb.config=diag,adb`、`persist.vendor.usb.config=diag,adb`。

## 构建与安装
> 旧版手工签名包 `com.smartcabin.adbfix` 与新包 `biz.sixone.adbfix` 包名、签名均不同，无法覆盖安装；先 `adb uninstall com.smartcabin.adbfix`。

```bash
# 构建 Debug APK（macOS + Android SDK platform android-37.2 / build-tools 37 + JDK 17+）
./gradlew assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk

# 安装并首次启动（Android 11 需启动一次后 BootReceiver 才会收到 BOOT_COMPLETED）
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n biz.sixone.adbfix/.MainActivity

# 单元测试
./gradlew testDebugUnitTest

# 可选：不重启直接手动触发一次配置（等同开机广播，显式指定接收器）
adb shell am broadcast -n biz.sixone.adbfix/.BootReceiver -a biz.sixone.adbfix.action.APPLY
```

- Release 构建：`./gradlew assembleRelease` 会开启 R8 混淆与资源压缩，产物为未签名 APK，需自行用 `apksigner` 签名后再安装；日常自用直接装入 Debug 包即可。
- `local.properties`（指定本机 SDK 路径）与签名文件不入库，已在 `.gitignore` 中排除。

## 验证
> **2026-12-29 实车精简验证**：配置项精简为 2 项（`persist.adb.local_init`、`service.adb.listen_addrs=tcp:5555`）。清空其余 4 项属性后重启，应用只写这两项并自动恢复 5555；通过 Wi-Fi `adb connect <车机IP>:5555` 验证成功。系统侧会保持 USB host 模式（`usb2.mode=host`、ADB 按钮 OFF），应用不再切换 USB 模式，USB ADB 不作为保证项。
- 开机约 1 分钟后：车机上 `ss -ltn | grep :5555` 应看到 `*:5555`；Mac 上 `adb connect <车机IP>:5555` 可用，`adb devices -l` 出现 `车机IP:5555`。USB 设备是否出现取决于车机当前 USB 角色（应用不修改）。
- 应用界面**端口状态**显示 **已监听**，配置项胶囊显示 `2 / 2 正常`。
- `ss -tnp | grep :5555` 应能看到 MapService（`hud_runtime_v2`）已连接 `127.0.0.1:5555`。
- 应用界面（横屏沉浸、常亮，顶部 `safeDrawing` 并至少预留 48dp 安全区）：
  - **布局**：内容区宽度 ≥1600dp 为双栏（左侧状态主面板 560dp / 右侧配置与流程面板）；窄屏为可滚动单栏，配置清单在高度不足时可滚动
  - **顶栏**：品牌徽标与「adb修复」
  - **左侧状态主面板**：顶部为随状态切换色调的 Material 3 主状态块（`正在检查`、`已监听`、`正在重启` 使用主色容器；`部分生效`、`正在修复` 使用琥珀容器；`正在验证` 使用青绿容器；`未监听`、`配置失败`、`重启失败` 使用错误容器），内含大字状态、说明、单个 `尝试修复` 按钮（健康或执行中隐藏并保留固定槽位）以及忙碌时的底部细进度条；标题字号、主状态块高度和按钮槽位固定，状态切换时不跳动。修复完成但 5555 仍未监听时，说明改为「已重启 adbd，但 5555 仍未监听」；若 `adb_enabled=0`，说明同时提示 ADB 总开关关闭，并在环境诊断标题旁显示可点击的警告图标查看详情。主状态块下方是「环境诊断」标题、状态胶囊（`正常` / `不满足前提` / `部分未知` / `检测中`）和 2×2 环境瓦片网格（`SELinux 模式`、`ro.debuggable`、`ro.build.type`、`Android 版本`）；异常或无法读取时在瓦片数值后显示警告图标，点击弹窗查看详情；环境诊断在每次回到前台时刷新。面板底部直接展示「外观」三项 `跟随系统` / `浅色` / `深色`，点击即时切换并持久化到 DataStore `adbfix_settings`
  - **右侧配置与流程面板**：标题「配置项」+ 说明 + `N / 2 正常` 胶囊；下方为三阶段流程条 `配置写入 → 重启 adbd → 验证回读`，按当前进度显示等待、执行中、完成、失败或跳过（配置失败时重启与验证显示已跳过，重启失败时验证显示已跳过）。流程条下方 2 条可回读属性沿纵向状态轨道单列排列（无数字序号、无 `ctl.restart` 行），每行左侧状态节点后紧邻显示等宽属性名与 `= 期望值`，右侧显示回读结果（`回读一致` / `回读不一致（实际值）` / `回读不一致（空）`）与状态（`正常` / `异常`）；检查期间显示 `检查中`，修复重试行按进度显示 `等待` / `执行中` / `已写入` / `失败` / `超时` / `已跳过`；端口监听由左侧大字单独体现
  - **逐条修复与验证**：修复通过 `ApplyProgress` 逐条回放配置项写入进度（每步至少展示 150ms）；全部配置成功后进入 `正在重启`，再进入 `正在验证`：先轮询 5555 端口（至少展示 400ms），再逐项回读全部 2 个配置属性（每项至少展示 150ms），这次回读结果直接作为最终界面状态；配置项失败时直接显示 `配置失败` 和本次失败行（不重启、不回读），重启失败时显示 `重启失败` 并跳过验证；三阶段流程条同步反映当前阶段与跳过状态
  - **进入与前台复查**：冷启动先显示品牌启动加载页，实时检查完成后进入主界面；等待同进程开机任务结束后实时检查；每次回到前台（`ON_RESUME`）并行刷新环境诊断并静默复查，发现 adbd 停止、端口掉线或属性异常时更新为当前异常状态并显示 `尝试修复`。界面不再读取或保存历史执行记录；首次安装打开后同样以实时检查结果为准，有异常由用户点 `尝试修复`
  - **尝试修复**：按实时检查结果只重写值不一致的配置属性；全部成功后才执行 `ctl.restart adbd`，重启成功后回读全部 2 项属性；仅端口未监听（2 项属性均正常）时直接重启并回读；配置或重启失败立即结束并保留本次结果供重试。无异常时不提供修复入口
  - **日志**：原始 `rc=`、命令输出与 `inspect` 检查结果只写日志；日志文件 `/data/data/biz.sixone.adbfix/files/adbfix.log`，logcat 标签 `AdbFix`

## Root / su 与安全边界（实车结论）
- **`adb root` 是临时 root**：成功后会重启 adbd 为 root，但**重启车机即失效**，且不会生成 `su`。
- **系统自带 stock `su` 可用**：`/system/xbin/su`（`4750 root:shell`）。
  - 用法：`su 0 id`，或交互式 `printf 'id\nexit\n' | su`。
  - **厂商 `su` 不支持 `su -c`**（会报 `invalid uid/gid '-c'`），不要用 `su -c` 判断或调用。
  - 普通应用不在 `shell` 组，无法直接执行 `su`（实测应用执行 `su` 报 `Permission denied`）；所以本应用不依赖 su。
  - MapService 的 `shell:su` 有 stock `su` 这个提权基础；小地图是否出图还取决于原厂地图进程、ADB 授权等，需按实际日志确认。
- **5555 持久化不需要持久 root**：本方案用普通应用 + Permissive SELinux 完成；不要刷 Magisk、9008、改分区或 `disable-verity`；本机 `adb remount` 也跳过 `/system`、`/vendor` 并失败，不要强行 remount。
- **调试构建风险**：`userdebug/test-keys`，SELinux **Permissive**；系统有 root `su`，还有一个仅 vt3 可达的 root telnetd；5555 当前监听所有网卡（`*:5555`，含车机 Wi-Fi 的 `<车机IP>:5555`）。不要接不可信网络、不要把 5555 暴露到公网；用完可撤销 ADB 授权。
- 应用自身权限仅 `RECEIVE_BOOT_COMPLETED`，`allowBackup=false`、`debuggable=false`；`BootReceiver` 额外监听自定义广播 `biz.sixone.adbfix.action.APPLY`，并声明 `android.permission.DUMP` 保护，普通第三方应用无法触发，仅系统广播与持有 DUMP 权限的 adb shell 可送达（不接收外部参数、重复执行无副作用）。

## 常见问题
- **状态页仍显示“未连接”**：先看 `ss -ltn | grep :5555`；没有 5555 就检查 `getprop persist.adb.local_init` 是否 `local_init_enable`、`getprop service.adb.listen_addrs` 是否 `tcp:5555`；再看应用是否已安装且首次启动过（`pm list packages | grep adbfix`）。若应用被强行停止/未启动，BootReceiver 不会跑；打开一次应用或 `adb shell am start -n biz.sixone.adbfix/.MainActivity`。
- **开机后 USB ADB 没有**：本应用只配置 5555 TCP ADB，不修改 USB 模式。实测系统开机联网后会把 `persist.vendor.bosch.usb2.mode` 设为 `host`（`persist.service.adb.button.visible=OFF`、`usb2power=0`），此时 USB ADB 不可用，请使用 Wi-Fi `adb connect <车机IP>:5555`；若确需 USB ADB，需另行手动设置 USB 模式与 USB 配置属性（见“原理”与手动命令说明）。
- **`adb root` 后看到 5037**：那是本地 host server，不是 ADB transport；5555 才是 MapService 用的，不要混淆。
- **`adb tcpip 5555` 后仍不监听**：正常；25 款需要 `local_init_enable` + `service.adb.listen_addrs=tcp:5555`。
- **SELinux 变成 Enforcing**：`setprop ctl.restart adbd` 可能被拒，本应用会失效；需改回 Permissive、或改用 root/系统级开机脚本，或回到手动开关方式。
- **OTA/恢复出厂**：属性可能重置，应用可能被清除；重新安装 → 启动一次 → 重启验证。
- **`adb devices` 里同时有 `车机IP:5555`**：是无线 ADB 连接，可 `adb disconnect <IP>:5555` 移除；不影响 USB ADB。
- **`adb tcpip` 后 USB 断开**：不要用 `stop adbd`；用 `ctl.restart adbd` 或重启车机。

## 回退 / 卸载
```sh
# 1) 停用开机自动配置
adb uninstall biz.sixone.adbfix

# 2) 清理 5555 相关属性（保留 USB ADB 的手动开关属性）
adb shell 'setprop persist.adb.local_init ""'
adb shell 'setprop service.adb.listen_addrs ""'
adb shell 'setprop ctl.restart adbd'
```
- 重启后确认 5555 不再监听；`adb unroot` + 重启可撤销临时 root。
- 应用不再写入 USB 模式、工程模式 ADB 开关显隐及 USB 配置属性；这些属性保持车机系统默认或手动设置值。
- 应用是普通应用，卸载不会动系统分区。

## 文件
- `app/`：应用模块（`AdbFix.kt` / `BootReceiver.kt` / `MainActivity.kt` / `ui/` / `res/` / `test/`）
- `gradle/libs.versions.toml`：依赖版本目录
- `gradlew`：Gradle Wrapper，构建入口
- `README.md`：本文档

## 许可

本项目采用 [MIT License](LICENSE)。
