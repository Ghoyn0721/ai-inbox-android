# Phase 1 开发日志

## 2026-12-17

### 1. 环境调查与工具链

初始主机为 Windows 11（10.0.26300.0，AMD64），C 盘可用 292.98 GB，D 盘可用 103.29 GB。初查缺少 JDK、Gradle、Android SDK 和 ADB，未连接 Android 设备。本机已配置本地 HTTP 代理（端口已脱敏）。

主机安装任务因代理下载较慢，改用 TUNA、dl.google.com 和腾讯镜像等直连来源。在用户目录完成以下安装，未更改全局 Windows 环境变量。

| 位置 | 版本 |
|---|---|
| `%LOCALAPPDATA%\Java\temurin-17` | Temurin JDK 17.0.21.1+2 |
| `%LOCALAPPDATA%\Android\Sdk` | platform-tools，ADB 1.0.41 / 37.0.3-16887417，platforms;android-35 r02，build-tools;35.0.0 |
| `%LOCALAPPDATA%\Gradle\gradle-8.11.1` | Gradle 8.11.1 |

安装后主机执行 `adb devices -l`，设备列表为空。环境脚本仅影响当前会话，代理经参数或环境变量传入，忽略本地 SDK 路径文件。

### 2. 最小验证程序

按任务指定版本使用 AGP 8.7.3、Kotlin 2.0.21、Compose BOM 2024.12.01 和 Room 2.6.1。分离纯 JVM 消息契约、Room 数据库与 Android 应用。读取 extras 前先过滤来源，事务内完成去重和入库。仅保留可见字段，缺失内容显式标记。

应用无 `INTERNET` 权限，不向 Logcat 输出消息或个人信息，关闭备份并排除数据库与偏好。原始字段预览默认关闭，完整导出须二次确认。电池设置仅打开系统列表。

### 3. 首轮验证

沙箱内生成官方 Gradle 8.11.1 Wrapper 成功。Windows 沙箱中 JDK 的 `Path.toRealPath()` 抛出 `AccessDeniedException`，本地 Gradle 在编译版本目录访问器时失败，退出码 1。独立运行的首轮契约测试通过 16/16。

据主机回传结果，沙箱外采用本机 Gradle 和临时阿里云 Maven 初始化脚本构建成功，耗时 5 分 58 秒，70 项任务全部执行，退出码 0。JVM 测试通过 18/18，数据库测试任务为 `NO-SOURCE`。KSP 生成 `core/database/schemas/com.aiinbox.core.database.AppDatabase/1.json`。Debug APK 为 9,013,904 字节。唯一 Kotlin 警告为日志图标 API 已弃用。命令、哈希和权限见 [测试报告](TEST_REPORT.md)。

### 4. 首轮审查修复

- 显式私聊优先于会话标题推断，明确群聊缺少会话标题时回退到通知标题。过滤 URL 和 URI 前缀，增加回归断言。
- 忽略空通知回调，隔离 extras 单字段和消息条目读取异常。预览支持截断后的 `CharSequence`。
- 开机及应用更新广播使用 `goAsync()`，等待重绑或错误事件任务完成后结束广播。未启动任务时立即结束。日志页切换到 `Icons.AutoMirrored.Filled.List`。
- 修复后离线契约测试通过 17/17，退出码 0。

### 5. 第二轮独立复验（2026-12-17）

主机在沙箱外使用本机 Gradle 8.11.1 配合 `--no-daemon --offline --init-script <temp-aliyun-init.gradle>` 执行完整构建与单元测试，耗时 45 秒（`70 actionable tasks: 16 executed, 54 up-to-date`），退出码 `0`，Kotlin 编译警告降为 `0`。

- JVM 单元测试 **19/19 通过**（`ParserTest` 13、`MessageDeduplicatorTest` 4、`DiagnosticExporterTest` 2）；`:core:database:testDebugUnitTest` 为 `NO-SOURCE`。
- Debug APK 重新生成：`9,119,347` 字节，SHA-256 `7469e139244b10881295a456adff7de6c501b902fcb836d26492c39e7cdb5c54`。
- `aapt2 dump permissions` 与全量源码静态隐私扫描（0 命中）确认无 `INTERNET`、`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` 及 `Logcat` 调用。
- 因当前无已连接安卓设备，19 项真机边界测试（含微信/企业微信字段与 OPPO/ColorOS 后台保活）尚未执行，待接入设备后按 [测试报告](TEST_REPORT.md) 与 [真机安装与验证指南](docs/DEVICE_SETUP_GUIDE.md) 推进。
