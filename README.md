# AdbFix（adb修复）— ADB 5555 持久化 + Root 说明（星越L 25款 / 银河OS / ECARX 8155）

> 适用：2025 款星越L（`KX11_A2`，`<设备序列号>`，Android 11 / SDK 30，`ecarx-userdebug 11`）。
> 本文是 ADB / 5555 / root 的唯一说明文档；2026-12-16 实车验证。

## 作用
开机自动让车机 `adbd` 监听 `5555`（ADB over TCP），并恢复 USB ADB 所需状态，免去每次开机手动：

1. 打开 SystemMonitor → 点 **ADB ON**
2. 打开工程模式 → 打开 **ADB 模式**
3. 拔插 USB 线

## 原理（实车验证）
- `SystemMonitor → ADB ON` 实际只写 `persist.service.adb.button.visible=ON`，用于在工程模式显示 ADB 开关。
- 工程模式“ADB 模式”实际只写 `persist.vendor.bosch.usb2.mode=peripheral`，切换 USB2 为从设备模式；需要重新枚举 USB，所以以前要拔插线。
- 车机 `adbd` 的 TCP 监听由两个关键点控制：
  - `persist.adb.local_init=local_init_enable`（注意是**魔法字符串**，不是 `1/true`）
  - `service.adb.listen_addrs=tcp:5555`（运行期属性，重启后丢失）
- 只写 `persist.adb.tcp.port=5555`、`persist.adb.tcpip=5555`，或执行 `adb tcpip 5555`，在 25 款上**都不足以**让 5555 监听；必须同时满足上面两点并重启 `adbd`。
- 重启后 `service.adb.listen_addrs` 丢失，所以 5555 不会自动监听；本应用在 `BOOT_COMPLETED` 时：
  1. 写入 `persist.*` 属性（`local_init`、`tcp.port`、USB2 peripheral、ADB 按钮可见、SV 调试属性等）
  2. 写入 `service.adb.listen_addrs=tcp:5555`、`service.adb.tcp.port=5555`
  3. 执行 `setprop ctl.restart adbd`
- 车机 `ro.debuggable=1`、SELinux 当前为 **Permissive**，普通应用可直接 `setprop` 和 `ctl.restart adbd`，所以本方案**不需要 root、不修改系统分区、不依赖 Magisk**。

## 技术栈与工程结构
- **语言**：Kotlin 2.2.10（AGP 9 内置 Kotlin 支持）
- **UI**：Jetpack Compose（BOM 2026.12.00）+ Material 3 Expressive（官方基线色板），单 Activity + ViewModel + StateFlow；官方大屏 Supporting pane + Main pane 双栏布局：左侧端口状态（右侧紧邻「立即执行」）与环境诊断，右侧单列配置清单；顶部栏含上次执行时间与外观设置入口（对话框选择跟随系统 / 浅色 / 深色，SharedPreferences 持久化），横屏沉浸、`safeDrawing` 安全区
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
│       │   │   ├── AdbFix.kt          # 门面：常量、数据模型、ApplyProgress 进度事件、命令清单、日志
│       │   │   ├── AdbFixEngine.kt    # 核心流程：12 条 setprop、超时预算、验证；CommandRunner 可注入
│       │   │   ├── RollingLogFile.kt  # 有上限的日志滚动：64 KB 当前文件 + 1 份归档，自动清理最旧
│       │   │   ├── EnvironmentProbe.kt # 环境诊断：getenforce、ro.debuggable、ro.build.type、Android 版本
│       │   │   ├── BootReceiver.kt    # 开机 / 覆盖安装 / 手动广播触发（仅接受这三个 action）
│       │   │   ├── MainActivity.kt    # 单 Activity 入口
│       │   │   └── ui/                # MainScreen / MainViewModel / Theme
│       │   └── res/                   # 字符串、主题（含深色）、自适应图标、品牌徽标
│       └── test/                      # JVM 单元测试（引擎各分支、真实进程执行器、环境探测、日志滚动）
├── gradle/libs.versions.toml          # 依赖版本目录
├── build.gradle.kts / settings.gradle.kts / gradle.properties
└── gradlew / gradle/wrapper/
```

- 应用内命令清单在 `AdbFix.PROPERTIES`，顺序与下方手动命令一致（`ctl.restart adbd` 必须在最后）。
- 超时与验证：单条 `setprop` 超时 2 秒，命令阶段总预算 4 秒（超预算的命令记为 `rc=-1` 并跳过）；随后在 3.5 秒窗口内轮询 `ss -ltn` 检查 5555 是否监听，并回读 `persist.adb.local_init`、`service.adb.listen_addrs`。界面把端口监听结果作为左侧状态结论，两条关键属性的回读结果直接标在右侧配置清单对应行上，总耗时最坏约 9 秒，仍在开机广播 `goAsync` 的 10 秒限制内。
- 日志：logcat 标签 `AdbFix`；文件 `/data/data/biz.sixone.adbfix/files/adbfix.log`（单文件上限 64 KB，写满后转存为同目录 `adbfix.log.1`，只保留 1 份归档，最旧的自动删除，磁盘总占用不超过约 128 KB）。

## 手动命令（不用应用时 / 排查用）
当前有 USB ADB 或 5555 ADB 时，用 root 执行：

```sh
adb root    # 临时 root；也可用 su 0 执行同样的 setprop
adb shell 'settings put global adb_enabled 1'
adb shell 'setprop persist.adb.local_init local_init_enable'
adb shell 'setprop persist.adb.tcp.port 5555'
adb shell 'setprop persist.adb.tcpip 5555'
adb shell 'setprop persist.service.adb.button.visible ON'
adb shell 'setprop persist.vendor.bosch.usb2.mode peripheral'
adb shell 'setprop persist.sv.debug.adb_enable 1'
adb shell 'setprop persist.sv.enable_adb_install 1'
adb shell 'setprop persist.sys.usb.config diag,adb'
adb shell 'setprop persist.vendor.usb.config diag,adb'
adb shell 'setprop service.adb.listen_addrs tcp:5555'
adb shell 'setprop service.adb.tcp.port 5555'
adb shell 'setprop ctl.restart adbd'
# 等 4~6 秒
adb shell 'ss -ltn | grep :5555'
```

要点：

- 用 `setprop ctl.restart adbd`，**不要 `stop adbd`**：从 `adb shell` 停止 adbd 会直接断开 USB，且不一定自动恢复。
- `persist.adb.local_init` 只能是 `local_init_enable`；写成 `true`/`1`/`false` 都不生效。
- `service.adb.listen_addrs` 不跨重启；应用的作用就是在每次开机时重放它和 `ctl.restart`。
- `adb root` 后 `adbd` 以 root 启动的 `*:5037` 是本地 ADB **host server**（不是 transport）；不要拿 5037 当 5555 用。
- `persist.adb.tls_server.enable` 保持原生默认 `1`（应用不写入，排查时可 `getprop` 确认）；`persist.adb.tcpip` 是应用管家配套属性，保留即可。
- `settings put global adb_enabled 1` 用于确保系统 ADB 总开关开启，应用不写入（车机默认已开启）。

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

# 可选：不重启直接手动触发一次配置（等同开机广播）
adb shell am broadcast -a biz.sixone.adbfix.action.APPLY
```

- Release 构建：`./gradlew assembleRelease` 会开启 R8 混淆与资源压缩，产物为未签名 APK，需自行用 `apksigner` 签名后再安装；日常自用直接装入 Debug 包即可。
- `local.properties`（指定本机 SDK 路径）与签名文件不入库，已在 `.gitignore` 中排除。

## 验证
- 开机约 1 分钟后：`adb devices -l` 应同时出现 USB 序列号设备和 `车机IP:5555`；`adb connect <车机IP>:5555` 可用。
- 车机上：`ss -ltn | grep :5555` 应看到 `*:5555`；SmartCabin 状态页显示 **端口开放**。
- `ss -tnp | grep :5555` 应能看到 MapService（`hud_runtime_v2`）已连接 `127.0.0.1:5555`。
- 应用界面（仅面向 25 款星越L 车机固定横屏 1920×720，方案 B：Material 3 官方大屏双栏；横屏沉浸、常亮，顶部用 `WindowInsets.safeDrawing` 并至少预留 48dp 安全区，避免被车机状态栏/挖孔遮挡）：顶部栏左侧为品牌徽标与「adb修复」，右侧为「上次执行 HH:mm:ss」与外观设置图标按钮（点击弹出 M3 对话框单选 `跟随系统` / `浅色` / `深色`，实时生效并持久化到 SharedPreferences `adbfix_prefs`）。左侧面板（surfaceContainerLow）：大字端口状态（`已监听` 主色 / `部分生效` tertiary / `未监听` error / `正在配置` 主色紫 / `正在验证` 青绿色）并在其右侧并排放置「立即执行」按钮（执行中显示进度并禁用），下方一句说明；分隔线之后为「环境诊断」标题、状态胶囊（`正常` / `不满足前提` / `部分未知` / `检测中`）以及 `SELinux 模式`、`ro.debuggable`、`ro.build.type`、`Android 版本` 四行列表，不满足前提或 SELinux 读取受限时在底部附说明。右侧面板（surfaceContainerLowest + outlineVariant 描边）：标题行「配置项」+ 说明 + `N / 12 成功`，下方为 12 条属性的单列清单（从上到下即执行顺序，不显示数字序号），每行依次为圆形状态图标（`ctl.restart` 用 secondaryContainer 区分）、等宽属性名、`= 写入值`、两条关键属性（`persist.adb.local_init`、`service.adb.listen_addrs`）的回读校验（`回读一致` / `回读不一致（实际值）`）与写入结果（`成功` `失败` `超时` `已跳过`）。执行过程逐条推进：`AdbFixEngine` 通过 `ApplyProgress` 回调每条属性开始/结束以及验证阶段的各步（端口探测开始/结束、逐条回读开始/结束），界面按顺序把当前项显示为旋转进度 + `执行中`（其余未执行的为 `等待`，每条「执行中」至少展示 150ms 以便看清），已完成的项立即显示结果；全部写完后大字切换为 `正在验证`（青绿色，与主色的 `正在配置` 区分），按三步显示进度：`正在验证 1/3：端口 5555 是否监听…`（两条关键属性行显示 `待验证`）→ `正在验证 2/3：回读 persist.adb.local_init…` → `正在验证 3/3：回读 service.adb.listen_addrs…`，轮到回读的行显示青绿色旋转进度 + `验证中`，完成后变成 `回读一致` / `回读不一致（实际值）`，全部验证完成再给出最终结论。原始返回码 `rc=` 与命令输出只写入日志供排查。打开界面即执行一次，可点“立即执行”重跑；开机触发的结果同样写入日志文件 `/data/data/biz.sixone.adbfix/files/adbfix.log`（可 `adb shell su 0 cat ...` 查看）；logcat 标签 `AdbFix`。

## Root / su 与安全边界（实车结论）
- **`adb root` 是临时 root**：成功后会重启 adbd 为 root，但**重启车机即失效**，且不会生成 `su`。
- **系统自带 stock `su` 可用**：`/system/xbin/su`（`4750 root:shell`）。
  - 用法：`su 0 id`，或交互式 `printf 'id\nexit\n' | su`。
  - **厂商 `su` 不支持 `su -c`**（会报 `invalid uid/gid '-c'`），不要用 `su -c` 判断或调用。
  - 普通应用不在 `shell` 组，无法直接执行 `su`（实测应用执行 `su` 报 `Permission denied`）；所以本应用不依赖 su。
  - MapService 的 `shell:su` 有 stock `su` 这个提权基础；小地图是否出图还取决于原厂地图进程、ADB 授权等，需按实际日志确认。
- **5555 持久化不需要持久 root**：本方案用普通应用 + Permissive SELinux 完成；不要刷 Magisk、9008、改分区或 `disable-verity`；本机 `adb remount` 也跳过 `/system`、`/vendor` 并失败，不要强行 remount。
- **调试构建风险**：`userdebug/test-keys`，SELinux **Permissive**；系统有 root `su`，还有一个仅 vt3 可达的 root telnetd；5555 当前监听所有网卡（`*:5555`，含车机 Wi-Fi 的 `<车机IP>:5555`）。不要接不可信网络、不要把 5555 暴露到公网；用完可撤销 ADB 授权。
- 应用自身权限仅 `RECEIVE_BOOT_COMPLETED`，`allowBackup=false`、`debuggable=false`；`BootReceiver` 额外监听自定义广播 `biz.sixone.adbfix.action.APPLY`（仅供 adb 手动触发，重复执行无副作用）。

## 常见问题
- **状态页仍显示“未连接”**：先看 `ss -ltn | grep :5555`；没有 5555 就检查 `getprop persist.adb.local_init` 是否 `local_init_enable`、`getprop service.adb.listen_addrs` 是否 `tcp:5555`；再看应用是否已安装且首次启动过（`pm list packages | grep adbfix`）。若应用被强行停止/未启动，BootReceiver 不会跑；打开一次应用或 `adb shell am start -n biz.sixone.adbfix/.MainActivity`。
- **开机后 USB ADB 没有**：开机瞬间 USB ADB 会先出现，随后因应用重启 adbd 短暂断开约 20~40 秒，之后自动恢复；**不要拔插线**，等约 1 分钟。若仍没有，确认应用已首次启动、`getprop persist.vendor.bosch.usb2.mode` 为 `peripheral`、`getprop persist.service.adb.button.visible` 为 `ON`；必要时按“作用”里的手动步骤重开一次。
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
adb shell 'setprop persist.adb.tcp.port -1'
adb shell 'setprop persist.adb.tcpip -1'
adb shell 'setprop service.adb.listen_addrs ""'
adb shell 'setprop service.adb.tcp.port -1'
adb shell 'setprop ctl.restart adbd'
```
- 重启后确认 5555 不再监听；`adb unroot` + 重启可撤销临时 root。
- 若还要关掉 USB ADB 手动开关：把 `persist.service.adb.button.visible` 设为 `OFF`、`persist.vendor.bosch.usb2.mode` 设为 `host`（一般不需要，保留即可继续手动开 ADB）。
- 应用是普通应用，卸载不会动系统分区。

## 文件
- `app/`：应用模块（`AdbFix.kt` / `BootReceiver.kt` / `MainActivity.kt` / `ui/` / `res/` / `test/`）
- `gradle/libs.versions.toml`：依赖版本目录
- `gradlew`：Gradle Wrapper，构建入口
- `README.md`：本文档
