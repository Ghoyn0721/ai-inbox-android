# Phase 1 测试报告

> **第二轮复验状态（2026-12-17）** 首轮审查修复后的主机离线缓存全量 Gradle 构建已通过，19/19 项 JVM 单元测试通过，零 Kotlin 编译警告，静态隐私扫描与 APK 权限复验通过。真机边界测试（19 项）因当前无已连接安卓设备，仍待真机验证。

## 第二轮主机构建（当前交付版本）

使用 Temurin JDK 17.0.21.1+2、Gradle 8.11.1、Android SDK 35 与同一临时阿里云 Maven 初始化脚本（离线命中首轮本地缓存，未修改仓库官方源配置）执行：

```text
gradle.bat --no-daemon --offline --init-script <temp-aliyun-init.gradle> :core:contract:test :core:database:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug --stacktrace
```

构建输出为 `BUILD SUCCESSFUL in 45s`，`70 actionable tasks: 16 executed, 54 up-to-date`，退出码 `0`，**Kotlin 编译警告为 0**（原 `MainActivity.kt` 的 `Icons.Filled.List` 弃用警告已消除）。

| 测试类或任务 | 结果 | 耗时 |
|---|---|---|
| `com.aiinbox.core.contract.ParserTest` | 13/13 通过 | 0.033 s |
| `com.aiinbox.core.contract.MessageDeduplicatorTest` | 4/4 通过 | 0.067 s |
| `com.aiinbox.assistant.DiagnosticExporterTest` | 2/2 通过 | 0.058 s |
| `:core:database:testDebugUnitTest` | NO-SOURCE，无测试源 | — |

共 **19/19 通过**，失败 0，错误 0，跳过 0。KSP 编译期已生成 `core/database/schemas/com.aiinbox.core.database.AppDatabase/1.json`，尚未在真机或模拟器上执行 Room 读写/并发插桩测试。

| 当前产物 | 结果 |
|---|---|
| 路径 | `app/build/outputs/apk/debug/app-debug.apk` |
| 大小 | 9,119,347 字节（约 8.70 MB） |
| SHA-256 | `7469e139244b10881295a456adff7de6c501b902fcb836d26492c39e7cdb5c54` |
| `aapt2 dump permissions` | 仅 `android.permission.RECEIVE_BOOT_COMPLETED`、`android.permission.POST_NOTIFICATIONS` 和 AndroidX 的 `com.aiinbox.assistant.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` |
| 权限与隐私扫描 | 未发现 `INTERNET` 或 `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`；全量 `*.kt` / `*.xml`（排除 `build/`）扫描 `INTERNET`、`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`、`android.util.Log` 及 `Log.[diwev](` 命中 **0 条** |

## 第一轮主机构建（修复前基线）

主机回传的沙箱外构建环境为 Temurin JDK 17.0.21.1、Gradle 8.11.1 和 Android SDK 35。临时阿里云 Maven 初始化脚本仅用于此次主机构建，命令中的尖括号代表脚本实际路径。

```text
gradle.bat --no-daemon --init-script <temp-aliyun-init.gradle> :core:contract:test :core:database:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug --stacktrace
```

构建输出为 `BUILD SUCCESSFUL in 5m 58s`，`70 actionable tasks: 70 executed`，退出码 0。唯一 Kotlin 警告位于 `MainActivity.kt:68:106`，提示 `Icons.Filled.List` 已弃用，建议改用 `Icons.AutoMirrored.Filled.List`。

| 测试类或任务 | 结果 | 耗时 |
|---|---|---|
| `com.aiinbox.core.contract.ParserTest` | 12/12 通过 | 0.03 s |
| `com.aiinbox.core.contract.MessageDeduplicatorTest` | 4/4 通过 | 0.069 s |
| `com.aiinbox.assistant.DiagnosticExporterTest` | 2/2 通过 | 0.05 s |
| `:core:database:testDebugUnitTest` | NO-SOURCE，无测试源 | — |

共 18/18 通过，失败 0，错误 0，跳过 0。KSP 编译期已生成 `core/database/schemas/com.aiinbox.core.database.AppDatabase/1.json`，未验证设备上的数据库读写或并发行为。

| 首轮产物 | 结果 |
|---|---|
| 路径 | `app/build/outputs/apk/debug/app-debug.apk` |
| 大小 | 9,013,904 字节 |
| SHA-256 | `d5d46527f9f04cda5cbb535b3cf502277c83b9c3477ec53de1cdd39bac6caf04` |
| `aapt2 dump permissions` | 仅 `android.permission.RECEIVE_BOOT_COMPLETED`、`android.permission.POST_NOTIFICATIONS` 和 AndroidX 的 `com.aiinbox.assistant.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` |
| 权限排除项 | 未发现 `INTERNET` 或 `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` |

## 修复后离线契约检查

使用本地 Kotlin 2.0.20 的 `K2JVMCompiler` 与 JUnit 4.13.2 直接编译并运行 `:core:contract`，输出 `OK (17 tests)`，JUnit 耗时 0.102 秒，退出码 0。新增 URI 前缀测试，并补充显式私聊、未知标志群聊推断、群名回退断言。此检查未运行 Gradle、KSP、Android 应用测试或打包。

## 真机边界清单

主机 `adb devices -l` 未列出设备。下表为计划核对项。请使用虚构内容，记录机型、系统和来源应用版本、通知设置、系统可见通知与实际入库差异。

| 场景 | 操作与核对点 | 状态 |
|---|---|---|
| 本地自测 | 开启自测捕获并发送五次，核对四类内容、重复次数与系统合并行为 | 待真机验证 |
| 微信私聊 | 发送含时间和冒号的文本，核对原文与发送者 | 待真机验证 |
| 微信群聊 | 多人发送文本与链接，核对群名、发送者，检查 URI 是否完整 | 待真机验证 |
| 微信群聊免打扰 | 对照普通消息和 @ 消息的系统投递 | 待真机验证 |
| 微信消息折叠 | 连续触发 2 条、3 条更新，核对折叠数、部分可见备注及去重 | 待真机验证 |
| 微信隐藏通知正文 | 关闭详情，核对隐藏提示和空正文 | 待真机验证 |
| 微信连续消息 | 短时重复及 30 秒后重发，核对误合并与漏采 | 待真机验证 |
| 微信图片、文件、语音、表情通知 | 分别发送四类媒体，核对占位文本与状态，确认无二进制附件 | 待真机验证 |
| 企业微信私聊 | 对照标题、发送者和会话类型 | 待真机验证 |
| 企业微信群聊 | 多人发言，核对群名、发送者及缺失字段 | 待真机验证 |
| 企业微信群免打扰 | 比较普通消息与 @ 消息的实际通知 | 待真机验证 |
| 企业微信隐藏正文 | 关闭详情，检查提示原文与隐藏状态 | 待真机验证 |
| Android 13–16 受限设置解除 | 各版本侧载后按系统提示解除限制，授权、撤销并检查状态刷新 | 待真机验证 |
| Android 15/16 敏感通知脱敏 | 以模拟敏感文本核对系统实际遮蔽及解析状态，避免使用真实验证码 | 待真机验证 |
| ColorOS 锁屏 | 锁屏期间发送消息，解锁后对照延迟和遗漏 | 待真机验证 |
| ColorOS 一键清理 | 比较任务加锁前后清理、收信及重连情况 | 待真机验证 |
| ColorOS 手机重启恢复与 BOOT_REBIND | 保持授权，重启解锁后先发消息再打开应用，分别核对重绑事件和实际连接 | 待真机验证 |
| 脱敏报告导出 | 开启字段预览后导出，核对敏感字段遮蔽及 rawExtrasPreview 已移除 | 待真机验证 |
| 完整报告导出 | 验证取消和确认路径、可信接收方读取、原文与本地字段一致性 | 待真机验证 |
