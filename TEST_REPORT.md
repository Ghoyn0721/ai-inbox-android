# 测试报告

> **当前状态（2026-12-18，0.5.0-hub · versionCode 11）** 三端全量自动化构建与测试均已在宿主机通过：**Android 91/91 单元测试通过**（Room `v3 → v4` 显式迁移 + KSP `4.json`、`0` Kotlin 警告）、**Sync Server 14/14 集成测试通过**（Node.js 24 原生 `node:sqlite`）、**Windows PC 桌面挂件 11/11 测试通过**（.NET 8 Release `0` 错误 `0` 警告，含真实服务端联调与 Windows DPAPI 落盘密文校验）。真机 Wi-Fi 实机跨端同步、真实 GitHub/Discord/钉钉账号接入与多显示器拖动留待真机实测。

## Phase 5 三端全量构建与测试（0.5.0-hub，versionCode 11）

### 1. Android 端（`v0.5.0-hub`，versionCode 11）

执行命令：

```text
gradle.bat --no-daemon --offline --init-script <temp-aliyun-init.gradle> :core:contract:test :core:ai:test :core:database:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug --stacktrace
```

构建结果：`BUILD SUCCESSFUL in 2m 8s`（`74 actionable tasks: 38 executed, 36 up-to-date`），退出码 `0`，**Kotlin 编译警告为 0**。

| 测试类 | 结果 |
|---|---|
| `com.aiinbox.core.contract.ParserTest` | 20/20 通过 |
| `com.aiinbox.core.contract.MessageFilterEngineTest` | 14/14 通过 |
| `com.aiinbox.core.contract.Phase3PoliciesTest` | 9/9 通过 |
| `com.aiinbox.core.contract.MessageDeduplicatorTest` | 4/4 通过 |
| `com.aiinbox.core.contract.StatusKeywordPresetsTest` | 3/3 通过 |
| `com.aiinbox.core.ai.OpenAiCompatibleAnalyzerTest` | 16/16 通过 |
| `com.aiinbox.core.ai.HubSyncClientTest` | 5/5 通过 |
| `com.aiinbox.core.ai.SettingsBackupCodecTest` | 3/3 通过 |
| `com.aiinbox.assistant.AlertPolicyTest` | 5/5 通过 |
| `com.aiinbox.assistant.FolderNavTest` | 5/5 通过 |
| `com.aiinbox.assistant.DiagnosticExporterTest` | 4/4 通过 |
| `com.aiinbox.assistant.UiThemePresetTest` | 3/3 通过 |

共 **91/91 通过**，失败 0，错误 0，跳过 0。

| 0.5.0-hub Android 产物与安全审计 | 结果 |
|---|---|
| Debug APK | `app/build/outputs/apk/debug/app-debug.apk`（10,877,819 字节 / 约 10.37 MB） |
| APK SHA-256 | `2cfe45e2dc28b22a520583792e574c2117f991d7718528c49d9c12443f8154b2` |
| Room Schema | `4.json`（`version = 4`，`identityHash = 267a7bd674eaffb382d7e1acf10938a2`，9 张表，显式 `MIGRATION_3_4`） |
| 密钥与备份隔离 | `allowBackup="false"`，`ai_secrets.xml` 与 `sync_secrets.xml` 均在 `backup_rules.xml` 与 `data_extraction_rules.xml` 中显式排除 |
| 广播安全 | `NotificationActionReceiver` 为 `exported="false"` |
| 网络安全 | 公网同步端点强制 HTTPS（禁用重定向），仅本地回环与 RFC1918 局域网允许 HTTP；AI API 保持全量强制 HTTPS |

### 2. 账号与多端同步服务（`sync-server/`）

执行命令：`node --test sync-server/test/sync.test.mjs`（Node.js `v24.18.0`，零外部依赖）

- 结果：**14/14 通过**（耗时 `1.43s`，退出码 `0`），覆盖健康检查、账号注册/登录/吊销、JWT 30 天过期边界、Phone ↔ PC 双向同步与 LWW 冲突解决、单调 `serverSeq` 混合分页、跨账号隔离、仪表盘统计、并发写入、事务回滚、凭证泄漏拦截、IP 限流，以及 GitHub / 钉钉 / Discord / 飞书 / Slack Webhook 接收与自动待办生成。

### 3. Windows 原生桌面挂件（`pc-widget/`）

执行命令：

```text
dotnet build pc-widget/AiInbox.Widget.sln -c Release --nologo
dotnet run --project pc-widget/AiInbox.Widget.Tests -c Release --no-build -- --live
dotnet publish pc-widget/AiInbox.Widget.App/AiInbox.Widget.App.csproj -c Release -o build/pc-widget-win-x64 --nologo
```

- 构建结果：**0 错误、0 警告**（耗时 `1.42s`）。
- 测试结果：**11/11 通过**（含真实 Node.js `sync-server` + 模拟安卓对端联调、HTTPS/LAN 策略、GitHub/Discord/Webhook 适配器、6 套浅/深主题、Windows DPAPI 密文落盘校验与离线队列隔离）。
- 便携产物：`build/ai-inbox-pc-widget-v0.5.0-win-x64.zip`（180,801 字节 / `0.17 MB`，SHA-256 `7c5466988b9cef5f47534bc8c5a4be27f732d340c531906ba6ee448789d2d230`）。

---

## Phase 4 主机构建与测试（0.4.0-phase4，versionCode 10，历史基线）

- 构建结果：`BUILD SUCCESSFUL in 1m 57s`（0 Kotlin 警告），**86/86 单元测试通过**，Room 保持 v3（`3.json` 零变更）。
- Debug APK：`10,762,606` 字节（约 10.26 MB），SHA-256 `acce4efcceffa7e4ad81a92a5cb5572b08541dbaebb3c03447e5a521b76cb4fd`。

---

## Phase 3.1 主机构建与测试（0.3.1-phase3，versionCode 9，历史基线）

执行命令：

```text
gradle.bat --no-daemon --offline --init-script <temp-aliyun-init.gradle> :core:contract:test :core:ai:test :core:database:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug --stacktrace
```

构建结果：`BUILD SUCCESSFUL in 2m 51s`（`74 actionable tasks: 31 executed, 43 up-to-date`），退出码 `0`，**Kotlin 编译警告为 0**。

| 测试类或任务 | 结果 |
|---|---|
| `com.aiinbox.core.contract.ParserTest` | 18/18 通过 |
| `com.aiinbox.core.contract.MessageFilterEngineTest` | 13/13 通过 |
| `com.aiinbox.core.contract.Phase3PoliciesTest` | 7/7 通过 |
| `com.aiinbox.core.contract.MessageDeduplicatorTest` | 4/4 通过 |
| `com.aiinbox.core.contract.StatusKeywordPresetsTest` | 3/3 通过 |
| `com.aiinbox.core.ai.OpenAiCompatibleAnalyzerTest` | 15/15 通过 |
| `com.aiinbox.assistant.AlertPolicyTest` | 5/5 通过 |
| `com.aiinbox.assistant.FolderNavTest` | 5/5 通过 |
| `com.aiinbox.assistant.DiagnosticExporterTest` | 4/4 通过 |
| `com.aiinbox.assistant.UiThemePresetTest` | 3/3 通过 |
| `:core:database:testDebugUnitTest` | NO-SOURCE |

共 **77/77 通过**，失败 0，错误 0，跳过 0。

| 0.3.1 产物与审计 | 结果 |
|---|---|
| 路径 | `app/build/outputs/apk/debug/app-debug.apk` |
| 大小 | 10,680,654 字节（约 10.19 MB） |
| SHA-256 | `7b573d84e76e8a9cf3599029192e43d79fbf307f2cd9e228332bf5386540823b` |
| Room Schema | 保持 `v3`（`3.json` 未变更，零迁移风险） |
| `aapt2 dump badging` | `com.aiinbox.assistant` · `versionCode=9` · `versionName=0.3.1-phase3` · `targetSdk=35` |
| `aapt2 dump permissions` | 与 `0.3.0-phase3` 完全一致（零新增权限） |
| 静态隐私与安全扫描 | 0 命中 |

---

## Phase 3 主机构建与测试（0.3.0-phase3，versionCode 8，历史基线）

执行命令：

```text
gradle.bat --no-daemon --offline --init-script <temp-aliyun-init.gradle> :core:contract:test :core:ai:test :core:database:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug --stacktrace
```

构建结果：`BUILD SUCCESSFUL in 1m 25s`（`74 actionable tasks: 20 executed, 54 up-to-date`，首次联网拉取 WorkManager 与全量执行耗时 `2m 48s`），退出码 `0`，**Kotlin 编译警告为 0**。

| 测试类或任务 | 结果 |
|---|---|
| `com.aiinbox.core.contract.ParserTest` | 18/18 通过 |
| `com.aiinbox.core.contract.Phase3PoliciesTest` | 7/7 通过 |
| `com.aiinbox.core.contract.MessageFilterEngineTest` | 6/6 通过 |
| `com.aiinbox.core.contract.MessageDeduplicatorTest` | 4/4 通过 |
| `com.aiinbox.core.contract.StatusKeywordPresetsTest` | 3/3 通过 |
| `com.aiinbox.core.ai.OpenAiCompatibleAnalyzerTest` | 15/15 通过 |
| `com.aiinbox.assistant.AlertPolicyTest` | 5/5 通过 |
| `com.aiinbox.assistant.FolderNavTest` | 5/5 通过 |
| `com.aiinbox.assistant.DiagnosticExporterTest` | 4/4 通过 |
| `com.aiinbox.assistant.UiThemePresetTest` | 3/3 通过 |
| `:core:database:testDebugUnitTest` | NO-SOURCE |

共 **70/70 通过**，失败 0，错误 0，跳过 0。

| 0.3.0 产物与审计 | 结果 |
|---|---|
| 路径 | `app/build/outputs/apk/debug/app-debug.apk` |
| 大小 | 10,978,284 字节（约 10.47 MB） |
| SHA-256 | `717fec6515963f0f689cf3521082647b6501c81487389c5513fb20f43d80c612` |
| Room Schema | `3.json`（`identityHash = 2850b7687e4cda5ac3be63a45555b602`），与 `MIGRATION_2_3` 逐列逐索引一致 |
| `aapt2 dump badging` | `com.aiinbox.assistant` · `versionCode=8` · `versionName=0.3.0-phase3` · `targetSdk=35` |
| `aapt2 dump permissions` | `INTERNET`、`ACCESS_NETWORK_STATE`、`RECEIVE_BOOT_COMPLETED`、`POST_NOTIFICATIONS`、`VIBRATE`、WorkManager 合并的 `WAKE_LOCK` / `FOREGROUND_SERVICE` 及 AndroidX `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` |
| 静态隐私与安全扫描 | 0 命中（无明文密钥/正文日志、无 `fallbackToDestructiveMigration`、保持 `allowBackup="false"`） |

### Phase 3 待执行的真机验收项

- 从 `v0.2.5-phase2` 覆盖安装 `v0.3.0-phase3`，确认历史消息、规则、密钥与主题设置完整保留（Room v2 → v3 无崩溃）。
- 收到含明确截止时间的重要消息后，确认自动创建待办、待办列表状态流转（完成/延迟/编辑）与跳转原消息正常。
- 测试「立即生成今日简报」与定时简报通知点击直达「简报」页、待办提醒通知点击直达对应待办。
- 在「消息详情」修改优先级后，确认「纠错记录与偏好」新增记录且首页/消息列表实时刷新。
- 开启勿扰时段后，验证 P1/简报静音并记录 `ALERT_SUPPRESSED_DND`，且 P0 穿透开关按预期生效。

---

## Phase 2.5 主机构建与测试（0.2.5-phase2，versionCode 7，历史基线）

执行命令：

```text
gradle.bat --no-daemon --offline --init-script <temp-aliyun-init.gradle> :core:contract:test :core:ai:test :core:database:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug --stacktrace
```

构建结果：`BUILD SUCCESSFUL in 6m 5s`（`74 actionable tasks: 18 executed, 56 up-to-date`），退出码 `0`，**Kotlin 编译警告为 0**。

| 测试类或任务 | 结果 |
|---|---|
| `com.aiinbox.core.contract.ParserTest` | 18/18 通过 |
| `com.aiinbox.core.contract.MessageDeduplicatorTest` | 4/4 通过 |
| `com.aiinbox.core.contract.MessageFilterEngineTest` | 6/6 通过 |
| `com.aiinbox.core.contract.StatusKeywordPresetsTest` | 3/3 通过 |
| `com.aiinbox.core.ai.OpenAiCompatibleAnalyzerTest` | 11/11 通过 |
| `com.aiinbox.assistant.DiagnosticExporterTest` | 4/4 通过 |
| `com.aiinbox.assistant.AlertPolicyTest` | 3/3 通过 |
| `com.aiinbox.assistant.UiThemePresetTest` | 3/3 通过 |
| `com.aiinbox.assistant.FolderNavTest` | 4/4 通过 |
| `:core:database:testDebugUnitTest` | NO-SOURCE |

共 **56/56 通过**，失败 0，错误 0，跳过 0。

| 0.2.5 产物与审计 | 结果 |
|---|---|
| 路径 | `app/build/outputs/apk/debug/app-debug.apk` |
| 大小 | 10,153,834 字节（约 9.68 MB） |
| SHA-256 | `354d84259fd68823334d5adf9dd4fced09fef271be37a80552d1d4afbe83d94d` |
| `aapt2 dump badging` | `com.aiinbox.assistant` · `versionCode=7` · `versionName=0.2.5-phase2` · `targetSdk=35` |
| `aapt2 dump permissions` | `INTERNET`、`ACCESS_NETWORK_STATE`、`RECEIVE_BOOT_COMPLETED`、`POST_NOTIFICATIONS`、`VIBRATE` 及 AndroidX `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`（零新增权限） |

---

## Phase 2.4 主机构建与测试（0.2.4-phase2，versionCode 6，历史基线）

执行命令：

```text
gradle.bat --no-daemon --offline --init-script <temp-aliyun-init.gradle> :core:contract:test :core:ai:test :core:database:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug --stacktrace
```

构建结果：`BUILD SUCCESSFUL in 1m 46s`（`74 actionable tasks: 16 executed, 58 up-to-date`），退出码 `0`，**Kotlin 编译警告为 0**。

| 测试类或任务 | 结果 |
|---|---|
| `com.aiinbox.core.contract.ParserTest` | 18/18 通过 |
| `com.aiinbox.core.contract.MessageDeduplicatorTest` | 4/4 通过 |
| `com.aiinbox.core.contract.MessageFilterEngineTest` | 6/6 通过 |
| `com.aiinbox.core.contract.StatusKeywordPresetsTest` | 3/3 通过 |
| `com.aiinbox.core.ai.OpenAiCompatibleAnalyzerTest` | 11/11 通过 |
| `com.aiinbox.assistant.DiagnosticExporterTest` | 4/4 通过 |
| `com.aiinbox.assistant.AlertPolicyTest` | 3/3 通过 |
| `com.aiinbox.assistant.UiThemePresetTest` | 3/3 通过 |
| `:core:database:testDebugUnitTest` | NO-SOURCE |

共 **52/52 通过**，失败 0，错误 0，跳过 0。

| 0.2.4 产物与审计 | 结果 |
|---|---|
| 路径 | `app/build/outputs/apk/debug/app-debug.apk` |
| 大小 | 10,121,066 字节（约 9.65 MB） |
| SHA-256 | `02eca3d3f6c1483177023f08753ab79b7cf0b6e39130f5fee59201a5d26bbd0d` |
| `aapt2 dump badging` | `com.aiinbox.assistant` · `versionCode=6` · `versionName=0.2.4-phase2` · `targetSdk=35` |
| `aapt2 dump permissions` | `INTERNET`、`ACCESS_NETWORK_STATE`、`RECEIVE_BOOT_COMPLETED`、`POST_NOTIFICATIONS`、`VIBRATE` 及 AndroidX `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`（零新增权限） |

---

## Phase 2.3 主机构建与测试（0.2.3-phase2，versionCode 5，历史基线）

执行命令：

```text
gradle.bat --no-daemon --offline --init-script <temp-aliyun-init.gradle> :core:contract:test :core:ai:test :core:database:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug --stacktrace
```

构建结果：`BUILD SUCCESSFUL in 1m 43s`（`74 actionable tasks: 32 executed, 42 up-to-date`），退出码 `0`，**Kotlin 编译警告为 0**。

| 测试类或任务 | 结果 | 耗时 |
|---|---|---|
| `com.aiinbox.core.contract.ParserTest` | 18/18 通过 | 0.054 s |
| `com.aiinbox.core.contract.MessageDeduplicatorTest` | 4/4 通过 | 0.122 s |
| `com.aiinbox.core.contract.MessageFilterEngineTest` | 6/6 通过 | 0.031 s |
| `com.aiinbox.core.contract.StatusKeywordPresetsTest` | 3/3 通过 | 0.009 s |
| `com.aiinbox.core.ai.OpenAiCompatibleAnalyzerTest` | 11/11 通过 | 2.702 s |
| `com.aiinbox.assistant.DiagnosticExporterTest` | 4/4 通过 | 0.024 s |
| `com.aiinbox.assistant.AlertPolicyTest` | 3/3 通过 | 0.054 s |
| `:core:database:testDebugUnitTest` | NO-SOURCE | — |

共 **49/49 通过**，失败 0，错误 0，跳过 0。

| 0.2.3 产物与审计 | 结果 |
|---|---|
| 路径 | `app/build/outputs/apk/debug/app-debug.apk` |
| 大小 | 10,071,914 字节（约 9.61 MB） |
| SHA-256 | `c67a44c2129c795a3e8585fcb82968fbc7d4f2f53bed23f764b512e1548d2ba8` |
| `aapt2 dump badging` | `com.aiinbox.assistant` · `versionCode=5` · `versionName=0.2.3-phase2` · `targetSdk=35` |
| `aapt2 dump permissions` | `INTERNET`、`ACCESS_NETWORK_STATE`、`RECEIVE_BOOT_COMPLETED`、`POST_NOTIFICATIONS`、`VIBRATE` 及 AndroidX `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`（零新增权限） |

---

## Phase 2.2 主机构建与测试（0.2.2-phase2，versionCode 4，历史基线）

执行命令：

```text
gradle.bat --no-daemon --offline --init-script <temp-aliyun-init.gradle> :core:contract:test :core:ai:test :core:database:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug --stacktrace
```

构建结果：`BUILD SUCCESSFUL in 2m 6s`（`74 actionable tasks: 33 executed, 41 up-to-date`），退出码 `0`，**Kotlin 编译警告为 0**。

| 测试类或任务 | 结果 | 耗时 |
|---|---|---|
| `com.aiinbox.core.contract.ParserTest` | 18/18 通过 | 0.039 s |
| `com.aiinbox.core.contract.MessageDeduplicatorTest` | 4/4 通过 | 0.098 s |
| `com.aiinbox.core.contract.MessageFilterEngineTest` | 6/6 通过 | 0.028 s |
| `com.aiinbox.core.ai.OpenAiCompatibleAnalyzerTest` | 7/7 通过 | 2.779 s |
| `com.aiinbox.assistant.DiagnosticExporterTest` | 4/4 通过 | 0.032 s |
| `com.aiinbox.assistant.AlertPolicyTest` | 2/2 通过 | 0.051 s |
| `:core:database:testDebugUnitTest` | NO-SOURCE | — |

共 **41/41 通过**，失败 0，错误 0，跳过 0。

| 0.2.2 产物与审计 | 结果 |
|---|---|
| 路径 | `app/build/outputs/apk/debug/app-debug.apk` |
| 大小 | 10,006,374 字节（约 9.54 MB） |
| SHA-256 | `2e0b02e2222b764c28ae0fa8bae3d7edfc416a3cddcd862d24a2c28dddf82ef0` |
| `aapt2 dump badging` | `com.aiinbox.assistant` · `versionCode=4` · `versionName=0.2.2-phase2` · `targetSdk=35` |
| `aapt2 dump permissions` | `INTERNET`、`ACCESS_NETWORK_STATE`、`RECEIVE_BOOT_COMPLETED`、`POST_NOTIFICATIONS`、`VIBRATE` 及 AndroidX `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` |

---

## Phase 2.0 主机构建与测试（0.2.0-phase2，versionCode 2，历史基线）

使用 Temurin JDK 17.0.21.1+2、Gradle 8.11.1、Android SDK 35 与主机临时初始化脚本（未修改仓库官方源配置）执行：

```text
gradle.bat --no-daemon --offline --init-script <temp-aliyun-init.gradle> :core:contract:test :core:ai:test :core:database:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug --stacktrace
```

首轮在线解析全量构建耗时 `3m 38s`（`74 actionable tasks: 74 executed`），详情页格式微调后离线复编耗时 `43s`（`74 actionable tasks: 7 executed, 67 up-to-date`），退出码 `0`，**Kotlin 编译警告为 0**。

| 测试类或任务 | 结果 | 耗时 |
|---|---|---|
| `com.aiinbox.core.contract.ParserTest` | 13/13 通过 | 0.054 s |
| `com.aiinbox.core.contract.MessageDeduplicatorTest` | 4/4 通过 | 0.142 s |
| `com.aiinbox.core.contract.MessageFilterEngineTest` | 6/6 通过 | 0.038 s |
| `com.aiinbox.core.ai.OpenAiCompatibleAnalyzerTest` | 6/6 通过 | 2.943 s |
| `com.aiinbox.assistant.DiagnosticExporterTest` | 3/3 通过 | 0.071 s |
| `:core:database:testDebugUnitTest` | NO-SOURCE，无 Android 单元测试源 | — |

共 **32/32 通过**，失败 0，错误 0，跳过 0。KSP 已导出 `core/database/schemas/com.aiinbox.core.database.AppDatabase/2.json`（`identityHash = ad71e5c57edc280cde376d0170267790`），人工与脚本对照确认 `MIGRATION_1_2` 的建表语句、外键级联和 7 项索引名称与 `2.json` 一致。

| Phase 2 产物与审计 | 结果 |
|---|---|
| 路径 | `app/build/outputs/apk/debug/app-debug.apk` |
| 大小 | 10,153,781 字节（约 9.68 MB） |
| SHA-256 | `d531e8590bd7096c3e01922f2a88f2df9c7ff8e573c1fa3366063fdd7ca69fac` |
| `aapt2 dump badging` | `com.aiinbox.assistant` · `versionCode=2` · `versionName=0.2.0-phase2` · `targetSdk=35` |
| `aapt2 dump permissions` | `INTERNET`、`ACCESS_NETWORK_STATE`、`RECEIVE_BOOT_COMPLETED`、`POST_NOTIFICATIONS` 及 AndroidX `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` |
| 静态隐私与安全扫描 | 全仓库扫描 `android.util.Log`、`Log.*`、硬编码 `sk-*`、镜像仓库地址、`fallbackToDestructiveMigration`、`material-icons-extended` 命中 **0 条** |

### Phase 2 真机验证清单

| 场景 | 操作与核对点 | 状态 |
|---|---|---|
| Room v1 → v2 覆盖升级 | 在已装 Phase 1 APK 的手机上覆盖安装，核对历史消息与日志保留且无崩溃 | 待真机验证 |
| Android Keystore 密钥存储 | 在「设置」保存 API Key，重启应用后验证仍可解密；修改 Base URL 后确认提示重填密钥 | 待真机验证 |
| 真实模型 API 连接测试 | 配置 DeepSeek / 通义千问 / OpenAI 兼容服务点击「测试连接」，核对成功与错误分类反馈 | 待真机验证 |
| 方案 B 外发策略与黑白名单 | 默认 `ALL_EXCEPT_BLACKLIST` 下拉黑某会话确认不外发；切换 `WHITELIST_ONLY` 确认仅白名单外发 | 待真机验证 |
| 截止时间防编造与详情核对 | 发送无明确截止时间的通知，确认分析详情显示「未提及」；有明确时间时逐字展示 | 待真机验证 |
| P0 紧急推送与深链回跳 | 触发 P0 通知，验证前台/冷启动点击均直达消息详情；开启自测采集同步通知栏确认不回环入库 | 待真机验证 |
| 每日限额、缓存与本地回退 | 每日调用次数设为 0 触发本地规则回退；检查「状态」页今日/累计 Token 与费用统计及脱敏导出 | 待真机验证 |
| 保留期限清理与单条/全量删除 | 切换保留期限与删除单条消息，验证分析级联删除及清空数据后密钥清除 | 待真机验证 |

---

## Phase 1 主机构建记录（0.1.0-phase1，历史基线）

> Phase 1 阶段用户已完成真机安装并确认可正常接收通知消息；以下为 Phase 1 主机构建基线。

### Phase 1 第二轮主机构建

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
