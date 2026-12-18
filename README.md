# 消息收件箱 · 跨端个人 AI 信息中枢（Android + 同步服务 + Windows 桌面挂件）

基于官方合法通知监听与开放 API 打造的跨端个人 AI 信息助手，由三部分组成：

1. **Android 端（`app/` + `core/`，`v0.5.0-hub`，versionCode 11）**：通过 Android 官方 `NotificationListenerService` 整理微信、企业微信、QQ（含 TIM、QQ HD）、钉钉、Discord、GitHub、QQ 邮箱和 Gmail 消息，自动筛选重要信息、提取待办事项、按时推送截止提醒、生成每日信息简报，并提供 **4 步新手配置向导**、断网自动重试、通知栏快捷操作、配置备份/导入与多端账号同步。包名 `com.aiinbox.assistant`，最低 Android 8.0（API 26），目标 API 35。
2. **账号与多端同步服务（`sync-server/`，Node.js 24 零外部依赖）**：基于 Node.js 24 原生 `node:sqlite` + `scrypt` 密码哈希 + HS256 JWT + 单调 `serverSeq` 增量同步（LWW 冲突解决），支持局域网 Wi-Fi 零成本自托管或公网 HTTPS 反代部署，并内置官方 GitHub / 钉钉 / Discord / 飞书 / Slack Webhook 接收端点。
3. **Windows 原生桌面挂件（`pc-widget/`，.NET 8 WPF 零外部依赖）**：轻量级悬浮胶囊挂件（支持拖动磁吸停靠、系统托盘、始终置顶），单击展开与安卓端视觉一致的扁平四栏面板（`简报 / 重要 / 待办 / 设置`，6 套主题色 + 浅/深色），通过账号与手机双向同步消息与待办，并支持 **GitHub 官方 Notifications API**、**Discord 官方 Bot API（严禁自用 Token）** 及 **钉钉 / 飞书 / Slack / 通用 Webhook** 接入，所有凭据均采用 Windows DPAPI 加密落盘。

## 核心特性

- **4 步新手配置向导（Android）**：首次安装自动弹出（也可随时在「管理 → 新手配置向导」重新打开），一步步完成核心权限授权、来源选择与身份预设自动生词、私聊保护/群聊滤噪确认、可选 AI 密钥配置及后台保活自检清单。
- **简报（首页）**：每日自动或手动生成结构化信息简报，按「今日紧急事项 / 尚未完成的待办 / 即将截止 / 考试与课程 / 值得关注的机会 / 其他重要与参考（含 P1/P2）/ 今日处理统计」展示，支持历史简报按日切换、一键复制纯文本以及点击条目直达原始消息。AI 可用时在本地结构化底稿上润色摘要与标题，严格禁止编造事项或截止时间；AI 关闭或超限时无缝使用本地规则生成。
- **消息与智能防打扰**：采用留白舒展的 AI 对话式侧边目录布局，支持**私聊免屏蔽保护**（微信/企业微信/QQ/钉钉/Discord 私聊默认保护）、**生活场景化群聊注水屏蔽**（4 大注水场景 + 4 组生活词包 + 自定义屏蔽词 + 重要关键词/`@所有人` 豁免 + 单群「仅看关键词」），并在 AI 分析时自动附带最多 3 条同会话 5 分钟内过滤后前文以准确理解上下文。
- **待办与可靠提醒**：支持从 P0/P1 或需行动消息自动提取待办（12 小时同会话智能去重与截止时间更新），支持增强中文口语截止时间解析（如 `本周五 18:00`、`下周一前`、`今晚八点半`、`明早十点`，严格拒绝模糊日期），通知栏自带「标记完成 / 延迟 1 小时 / 加入待办」快捷操作，以及 `AnalysisRecoveryWorker` 断网自动重连与孤儿消息恢复。
- **账号与跨端同步（Android ↔ Sync Server ↔ Windows 桌面挂件）**：
  - 管理目录覆盖 25 个三级文件夹路由节点，新增「管理 → 账号与电脑同步」。
  - Android 同步 JWT 由独立 Android Keystore AES-256-GCM 密钥库（`SyncTokenVault`，`sync_secrets.xml` 排除备份）加密保存；PC 挂件使用 Windows DPAPI 加密。
  - 默认仅同步重要消息与待办（`IMPORTANT_AND_TODOS`），支持切换同步全部消息及可选规则同步；**API 密钥与本地隐私备份永不外泄**，并支持零密钥 JSON 规则配置导出/导入。

## 手机与电脑 3 分钟联调上手

1. **启动同步服务（电脑端）**：
   ```powershell
   cd sync-server
   npm start
   ```
   服务默认监听 `8787` 端口（无需 `npm install`，需 Node.js `>= 22.13` / 推荐 Node 24），启动后终端会直接打印本机局域网地址（例如 `http://192.168.1.10:8787`）。
2. **启动 Windows 桌面挂件**：
   - 直接解压 Release 中的 `ai-inbox-pc-widget-v0.5.0-win-x64.zip` 并运行 `AiInbox.Widget.App.exe`（需 Windows .NET 8 Desktop Runtime），或源码运行 `dotnet run --project pc-widget/AiInbox.Widget.App -c Release`。
   - 点击桌面悬浮挂件展开面板 → 切到「设置」→ 服务器地址保持 `http://127.0.0.1:8787`，注册并登录你的账号；按需配置 GitHub PAT、Discord 官方 Bot Token 或生成钉钉/飞书 Webhook 令牌。
3. **手机端连接同一账号**：
   - 安装 `ai-inbox-v0.5.0-hub-debug.apk`，按新手引导开启通知使用权。
   - 打开「管理 → 账号与电脑同步」→ 填入电脑终端打印的局域网地址（如 `http://192.168.1.10:8787`，公网部署请使用 HTTPS 反代）→ 使用同一账号登录 → 点击「立即双向同步」。
   - 手机收到的微信/企业微信/QQ 重要通知会实时出现在电脑悬浮挂件中，电脑上的 GitHub/Discord/钉钉提醒与待办勾选状态也会双向同步回手机！

**AI 默认关闭。** 外发授权默认采用方案 B（`ALL_EXCEPT_BLACKLIST`）。保存密钥并启用 AI 后，除黑名单和不可用正文外，新采集消息的来源类型、正文（含邮件主题与可见摘要）、聊天类型、命中关键词及最近用户纠错偏好可发送到所选服务，自测消息也适用。简报 AI 润色同样遵守外发策略，原消息已删除的自动待办仅保留本地，不外发给 AI。建议先在「管理 → 外发与黑白名单」检查范围，可切换为 `WHITELIST_ONLY`。黑名单优先，仅阻止分析，不删除本地消息。系统未投递的消息无法采集，不读取聊天数据库。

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

启动后进入「管理 → 运行状态与诊断」授予通知使用权，在「管理 → 采集来源」开启「捕获自测通知」，再回到「运行状态与诊断」发送自测。上述五类来源默认开启，自测默认关闭。**升级前若已开启 AI，各来源沿用原有外发策略。** 如需限制，请在升级前先停用 AI，升级后检查外发规则。Room 通过显式 v1 → v2 → v3 迁移保留原表并新增 `todos`、`daily_briefings`、`user_corrections`，启动后按保留期限清理过期消息。应用私有数据库未附加数据库加密。默认报告含短哈希和结构信息，仍须检查分享对象。完整导出需要二次确认。

## 文档

- [架构与阶段规划](ARCHITECTURE.md)
- [开发日志和环境](DEVELOPMENT_LOG.md)
- [测试状态和真机清单](TEST_REPORT.md)
- [安装、授权和排障](docs/DEVICE_SETUP_GUIDE.md)
- [账号同步服务指南](sync-server/README.md)
- [Windows 桌面挂件指南](pc-widget/README.md)

## 开源许可证

本项目基于 [MIT License](LICENSE) 开源。
