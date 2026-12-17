# 消息收件箱 · Phase 2 MVP

通过 Android 系统通知整理微信、企业微信、QQ（含 TIM、QQ HD）、QQ 邮箱和 Gmail 消息。包名 `com.aiinbox.assistant`，版本 `0.2.3-phase2`（versionCode 5），最低 Android 8.0（API 26），编译和目标 API 35。

- **消息**展示监听状态、接收与分析进度、今日分布和可点选的来源条。默认聚焦 P0/P1，其余消息可展开。搜索或指定优先级时取消折叠。可组合来源与优先级筛选，按来源显示实时计数，支持时间倒序或按 P0–P3 分组，搜索会话、发送者、正文和摘要。详情支持重新分析、快速添加规则和删除。
- **规则**控制采集来源、AI 外发权限、黑白名单和重要关键词。可用预设或自填状态生成分类建议，勾选后追加或替换。AI 关闭、缺少密钥或生成失败时使用本地模板。
- **设置**管理模型、密钥、费用限制、P0/P1 弹窗、音效和本地数据。默认保留消息 30 天，可选 7 天、90 天或永久。
- **状态**提供授权、重连、通知栏同步、自测、诊断导出、AI 用量和事件日志。

**AI 默认关闭。** 外发授权默认采用方案 B（`ALL_EXCEPT_BLACKLIST`）。保存密钥并启用 AI 后，除黑名单和不可用正文外，新采集消息的来源类型、正文（含邮件主题与可见摘要）、聊天类型及命中关键词可发送到所选服务，自测消息也适用。建议先在「规则」检查范围，可切换为 `WHITELIST_ONLY`。黑名单优先，仅阻止分析，不删除本地消息。系统未投递的消息无法采集，不读取聊天数据库。

状态保存在本机。默认开启「同步给 AI 作为判断背景」，分析请求可附带最多 300 字的已保存状态。关闭此项可停用该背景。主动生成关键词时，已启用且配置完整的 AI 会单独接收所填状态，不含收件箱消息。该请求不计入消息分析额度，可能计费。请勿填写敏感信息。

「设置」选择 DeepSeek、通义千问、OpenAI 或自定义兼容服务，核对 HTTPS 地址、模型与单价，填写 API Key 并保存。密钥用 Android Keystore 管理的 AES-256-GCM 密钥加密，绑定到保存的地址。可先测试连接，再启用 AI 并保存。测试仅发送简短探测请求，可能计费。P0、P1 高重要性通知需授权，点按打开对应消息。启用 AI 后仅成功分析或缓存命中触发自动提醒。「设置」可申请通知权限、分别选择系统铃声或静音、试听、测试弹窗并打开对应渠道。换铃声会重建该渠道，切换震动会重建两个渠道。模型结果可能有误，请核对原文。

默认每天最多 100 次分析请求，费用阈值为 0.50 USD。输入和输出默认估算单价为每百万 tokens 1 和 2 USD，需按服务商报价调整。按已返回的用量检查下一次调用，单次可能超额，缺失用量会低估费用。关闭、超限或出错时默认使用本地规则，最高 P1，不提取截止时间。

## 快速构建与安装

在项目根目录打开 PowerShell。先准备用户目录下的 JDK 17、Gradle 8.11.1、Android SDK（platform-tools、platforms;android-35、build-tools;35.0.0），具体路径见 [环境脚本](scripts/env.ps1)。首次构建需要能访问 Gradle 分发站、插件仓库、Google Maven 和 Maven Central。

```powershell
. .\scripts\env.ps1
.\scripts\build-debug.ps1
adb devices
adb install -r .\app\build\outputs\apk\debug\app-debug.apk
```

脚本仅在缺失时写入被忽略的 `local.properties`，缺少 Wrapper 时先用本机 Gradle 生成官方 8.11.1 Wrapper，随后请求契约、AI、应用 JVM 测试和 Debug 打包。可传入 `-ProxyHost` 与 `-ProxyPort`，省略时读取当前会话的 `HTTPS_PROXY`。不要提交本机配置。安装前应先确认构建退出码为 0。

若当前 PowerShell 禁止脚本执行，请先审阅脚本。确认可信且组织策略允许时，可用 `powershell.exe -NoProfile -ExecutionPolicy Bypass -File .\scripts\build-debug.ps1` 仅在子进程中构建。子进程不会更新当前窗口的 PATH，可使用 `& "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" devices` 检查设备。

启动后进入「状态」授予通知使用权，在「规则」开启「捕获自测通知」，再回到「状态」发送自测。上述五类来源默认开启，自测默认关闭。**升级前若已开启 AI，各来源沿用原有外发策略。** 如需限制，请在升级前先停用 AI，升级后检查「规则」。Room 通过显式 v1 → v2 迁移保留原表，启动后按保留期限清理。应用私有数据库未附加数据库加密。默认报告含短哈希和结构信息，仍须检查分享对象。完整导出需要二次确认。

## 文档

- [架构与阶段规划](ARCHITECTURE.md)
- [开发日志和环境](DEVELOPMENT_LOG.md)
- [测试状态和真机清单](TEST_REPORT.md)
- [安装、授权和排障](docs/DEVICE_SETUP_GUIDE.md)

## 开源许可证

本项目基于 [MIT License](LICENSE) 开源。
