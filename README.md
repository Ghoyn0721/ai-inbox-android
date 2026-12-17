# 消息收件箱 · Phase 1

用于验证 Android 系统通知能否可靠提供微信和企业微信的消息字段。包名 `com.aiinbox.assistant`，版本 `0.1.0-phase1`，最低 Android 8.0（API 26），编译和目标 API 35。

- **消息**提供来源或异常筛选、会话/发送者/正文搜索、通知原文与诊断详情。
- **状态**检查授权和连接、切换来源、请求重连、同步仍在通知栏的通知，支持本地自测、导出及清空。
- **日志**显示入库数、合并次数、不完整数和最近监听事件。

本阶段没有 AI 推理、联网权限、后台上传、聊天数据库读取、历史补采、自动回复、待办、简报或规则引擎。系统不投递通知时无法采集。群名、发送者或内容可能缺失。

## 快速构建与安装

在项目根目录打开 PowerShell。先准备用户目录下的 JDK 17、Gradle 8.11.1、Android SDK（platform-tools、platforms;android-35、build-tools;35.0.0），具体路径见 [环境脚本](scripts/env.ps1)。首次构建需要能访问 Gradle 分发站、插件仓库、Google Maven 和 Maven Central。

```powershell
. .\scripts\env.ps1
.\scripts\build-debug.ps1
adb devices
adb install -r .\app\build\outputs\apk\debug\app-debug.apk
```

脚本仅在缺失时写入被忽略的 `local.properties`，缺少 Wrapper 时先用本机 Gradle 生成官方 8.11.1 Wrapper，随后按顺序请求契约测试、应用 JVM 测试和 Debug 打包。可传入 `-ProxyHost` 与 `-ProxyPort`，省略时读取当前会话的 `HTTPS_PROXY`。不要提交本机配置。安装前应先确认构建退出码为 0。

若当前 PowerShell 禁止脚本执行，请先审阅脚本。确认可信且组织策略允许时，可用 `powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\build-debug.ps1` 仅在子进程中构建。子进程不会更新当前窗口的 PATH，可使用 `& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" devices` 检查设备。

启动后进入「状态」授予通知使用权，等待连接，开启「捕获自测通知」再发送自测。默认只捕获微信和企业微信。数据保存在应用私有 Room 数据库，未附加数据库加密。默认报告含短哈希和结构信息，仍须检查分享对象。完整导出需要二次确认。

## 文档

- [架构与阶段规划](ARCHITECTURE.md)
- [开发日志和环境](DEVELOPMENT_LOG.md)
- [测试状态和真机清单](TEST_REPORT.md)
- [安装、授权和排障](docs/DEVICE_SETUP_GUIDE.md)

## 开源许可证

本项目基于 [MIT License](LICENSE) 开源。
