# 开发日志

## 2026-12-18（Phase 5 跨端账号同步服务、Windows 桌面挂件与安卓同步客户端 · 0.5.0-hub，versionCode 11）

- **零外部依赖账号与多端同步服务（`sync-server/`）**：基于 Node.js 24 原生 `node:sqlite`、`node:http`、`node:crypto` 实现完整 `hub-sync-contract-v1` 协议，包含 `scrypt` 随机盐密码哈希、HS256 30 天可吊销 JWT、IP 滑动窗口登录限流、单调 `serverSeq` 分页增量拉取、按 `updatedAtMillis` 的 LWW 冲突解决、凭证防泄漏校验，以及官方 GitHub / 钉钉 / Discord / 飞书 / Slack Webhook 接收与自动待办提取。14/14 集成测试全过。
- **Windows 原生 .NET 8 WPF 桌面挂件（`pc-widget/`）**：零外部 NuGet 依赖，拆分为 `AiInbox.Widget.Core`、`AiInbox.Widget.App` 与 `AiInbox.Widget.Tests`；实现极简可拖动磁吸悬浮胶囊、Windows 系统托盘、展开式四栏扁平面板（与安卓端一致的 6 套扁平主题色 + 浅/深色）、Windows DPAPI 凭据加密、官方 GitHub Notifications API 轮询、官方 Discord Bot API 轮询（严禁用户自用 Token）及钉钉/飞书/Slack Webhook 接入与一键测试。Release 编译 0 错误 0 警告，11/11 测试全过（含真实 Node `sync-server` + 模拟安卓对端联调），便携压缩包仅 `0.17 MB`。
- **Android 账号同步客户端（`v0.5.0-hub`，versionCode 11）**：Room 经显式 `MIGRATION_3_4` 升级至 `version = 4`（导出 `4.json`，`identityHash = 267a7bd674eaffb382d7e1acf10938a2`，新增 `syncId`、`originPlatform`、`externalUrl`、`updatedAtMillis`）；新增独立 Android Keystore AES-256-GCM 令牌库 `SyncTokenVault`（`sync_secrets.xml` 已排除系统备份）、`HubSyncClient`（公网强制 HTTPS、局域网 RFC1918/localhost 允许 HTTP 且禁用重定向）、`SyncManager`、`SyncWorker` 与「管理 → 账号与电脑同步」（管理路由扩至 25 个），并补充飞书/Slack/Outlook/自定义跨端来源展示。
- **主机验证**：Android 离线全量 Gradle 构建 `BUILD SUCCESSFUL in 2m 8s`（**0 Kotlin 编译警告**，**91/91 单元测试通过**，Debug APK `10,877,819` 字节 / `10.37 MB`，SHA-256 `2cfe45e2dc28b22a520583792e574c2117f991d7718528c49d9c12443f8154b2`）；`sync-server` 14/14 通过；`pc-widget` 11/11 通过。真机 Wi-Fi 实测、真实第三方 GitHub/Discord/钉钉账号联调留待用户真机验证。

---

## 2026-12-18（Phase 4 稳定性加固、新手配置向导与来源扩展 · 0.4.0-phase4，versionCode 10）

- **4 步新手配置向导（`OnboardingScreen.kt`）**：首次安装无权限时自动引导，涵盖核心权限状态检测与跳转、消息来源与生活防打扰预设一键生词、可选本地/AI 分级配置（内置剪贴板粘贴与连接探测）以及 OEM 后台保活检查清单；同时注册 `ManageRoute.SetupGuide`（总计 24 个路由），随时可从「管理」重新进入。
- **稳定性与上下文增强**：新增 `AnalysisRecoveryWorker`（`NetworkType.CONNECTED` + 指数退避）与启动孤儿清扫，断网/进程被杀后自动补齐分析；AI 请求新增最多 3 条 5 分钟内过滤后同会话前文 `recentContext`（保持截止时间逐字摘录底线）；待办提取新增 12 小时同会话相似待办合并与截止时间更新。
- **中文口语截止时间解析、通知快捷操作与零密钥备份**：`DeadlineParser` 保守扩展支持 `本周五 18:00`、`下周一前`、`今晚八点半`、`明早十点` 等表达并严拒模糊词；新增非导出 `NotificationActionReceiver` 为待办提醒挂接「标记完成 / 延迟 1 小时」、为重要弹窗挂接「加入待办」；新增 `SettingsBackupCodec`（内置密钥正则拦截与 1 MiB 限制）在「存储与数据清理」提供 SAF JSON 导出/导入。
- **统一来源扩展**：新增 `钉钉`、`Discord`、`GitHub` 通知监听、私聊保护、仪表盘统计与 AI 提示词适配。
- **主机验证**：Room 保持 v3 零表变更，离线全量构建 `BUILD SUCCESSFUL in 1m 57s`（0 警告），**86/86 单元测试通过**，APK `10,762,606` 字节（`10.26 MB`，SHA-256 `acce4efcceffa7e4ad81a92a5cb5572b08541dbaebb3c03447e5a521b76cb4fd`）。

---

## 2026-12-18（Phase 3.1 私聊免屏蔽保护与生活场景化群聊注水屏蔽 · 0.3.1-phase3，versionCode 9）

- **私聊免屏蔽保护（默认开启）**：响应真实使用体验反馈，微信、企业微信、QQ 的私聊消息在开启保护时永不触发群聊注水屏蔽，也不受黑名单与「仅白名单」门控拦截；邮件来源（QQ 邮箱 / Gmail）继续沿用独立规则，避免误放广告邮件。
- **生活场景化群聊注水屏蔽（仅作用于群聊）**：在 `:core:contract` 新增 `GroupNoisePolicy`、`GroupNoiseCategory`（水群短句与附和 / 砍价拼单与广告推广 / 红包打卡与接龙刷屏 / 进退群与系统杂项）、`GroupNoisePresets`（外卖与拼单 / 游戏开黑 / 校园闲置与跑腿 / 转发助力与投票 4 组一键生活词包）以及自定义群屏蔽词；默认开启「命中重要关键词或 `@所有人` 自动豁免」兜底。被拦下的群聊注水消息记为 `LOCAL_FILTERED` + `P3`（零 AI Token、不进入「待处理/异常」、不重复计入今日滤噪率、自动收入底部低优先级折叠条）。
- **群聊「仅看关键词」分级与消息现场一键操作**：新增 `RuleAction.KEYWORDS_ONLY` 与 `InboxRepository.setConversationRule` 原子替换规则；在消息详情页针对群聊提供「该群仅看关键词 / 屏蔽整个群 / 加群屏蔽词 / 设白名单」一键操作，私聊页展示受保护提示防误拉黑；在「管理 → 屏蔽与黑白名单」新增 `群聊注水屏蔽`（总计 23 个管理路由）并升级 `按群聊快速分级` 为 `群聊 | 私聊` 分段切换。
- **主机验证**：Room 保持 `version = 3`（`3.json` 零变更），离线全量复编 `BUILD SUCCESSFUL in 2m 51s`（退出码 `0`，**0 Kotlin 编译警告**），单元测试 **77/77 通过**（`MessageFilterEngineTest` 扩展至 13 项），静态隐私安全扫描 0 命中；Debug APK `10,680,654` 字节（约 10.19 MB），SHA-256 `7b573d84e76e8a9cf3599029192e43d79fbf307f2cd9e228332bf5386540823b`。真机群聊滤噪效果与私聊保护手感留待真机实测。

---

## 2026-12-18（Phase 3 完整工作流 · 0.3.0-phase3，versionCode 8）

- **Room v2 → v3 数据层升级**：新增 `todos`、`daily_briefings`、`user_corrections` 三张表与 `WorkflowDao`，编写显式 `MIGRATION_2_3`（无破坏性迁移），KSP 导出 `3.json`（`identityHash = 2850b7687e4cda5ac3be63a45555b602`）经逐列、逐索引、外键核对一致。
- **待办中心与 WorkManager 截止提醒**：引入 `androidx.work:work-runtime-ktx:2.10.0`；在 `:core:contract` 实现保守截止时间解析器 `DeadlineParser`（严禁编造时间）与 `TodoReminderPolicy`（提前提醒窗口、重复提醒冷却、最大次数与延迟唤醒）；P0/P1 或需行动消息自动生成去重待办，支持手动增改、完成/重开、快捷延迟（+1h / 今晚 20:00 / 明早 09:00）与跳转原始消息；新增 `TodoReminderWorker`（15 分钟周期检查）与渠道 `todo_deadline_reminders_v1`。
- **每日结构化信息简报与勿扰时段**：在 `:core:contract` 实现 7 分区 `DailyBriefingGenerator`（紧急、未完成待办、即将截止、考试与课程、机会、其他 P1/P2 参考信息、今日统计），在 `:core:ai` 实现 `BriefingCodec` 与 `OpenAiCompatibleAnalyzer.generateBriefing`（在本地结构化底稿上润色摘要与标题，严格禁止编造事项，且严守外发隐私策略）；新增 `DailyBriefingWorker`、`daily_briefing_v1` 渠道与 `DndSchedule` 勿扰策略（支持跨零点时段与 P0 紧急穿透开关）。
- **用户纠错学习与分层降本**：支持在消息详情页一键纠正优先级并持久化至 `user_corrections`，最近偏好自动反馈至后续 AI 请求与本地降级；在 `AnalysisCoordinator` 实现普通消息短窗批量合并分析（≤ 5 条/次，`analyzeBatch`）与可选低置信度进阶模型复核（`escalationModel`），同时在异常响应场景下如实计入已上报 Token 用量。
- **舒展留白 4 Tab 界面与 22 路由目录**：延续 `v0.2.5` 清爽扁平风格，底部导航演进为「简报 | 消息（保留左侧抽屉）| 待办 | 管理」；新增 `BriefingScreen.kt`、`TodosScreen.kt`、`WorkflowSettingsScreen.kt`，在「管理」新增 `批量与进阶策略`、`纠错记录与偏好`、`每日简报与勿扰`、`待办截止提醒` 四个目录页，并打通通知深链（消息 / 简报 / 待办）。
- **主机验证**：完整 Gradle 构建与测试通过（含真实 WorkManager 依赖与 KSP Schema 生成，增量离线复编 `BUILD SUCCESSFUL in 1m 25s`，退出码 `0`，**0 Kotlin 编译警告**），单元测试 **70/70 通过**，静态安全扫描 0 命中；Debug APK `10,978,284` 字节（约 10.47 MB），SHA-256 `717fec6515963f0f689cf3521082647b6501c81487389c5513fb20f43d80c612`。真机升级迁移、后台 WorkManager 定时触发、勿扰静音与 4 Tab 交互手感留待真机实测。

---

## 2026-12-18（Phase 2 AI 对话式留白排版与三级文件夹目录 · 0.2.5-phase2，versionCode 7）

- **参考 AI 对话应用的信息架构减负**：将底部导航精简为「消息」与「管理」两栏；消息页移除顶部所有筛选芯片墙，新增类似 ChatGPT / Claude 手机端的左侧 `ModalNavigationDrawer` 文件夹抽屉（按「视图 / 按重要度 / 信息来源」折叠收纳），主页面仅保留顶部目录/搜索栏、一行今日概览与 3dp 比例细条，页面边距扩至 `20dp`、卡片间距扩至 `12dp`，彻底消除信息拥挤感。
- **三级文件夹下钻导航（`FolderNav.kt`）**：新增覆盖全部 18 个路由节点的 `ManageRoute` 树形模型与 `FolderGroup` / `FolderRow`（≥ 58dp 舒展行高）/ `SubPageHeader` 组件，配合 `AnimatedContent` 过渡动画、面包屑路径、旋转状态恢复和系统 `BackHandler` 逐级返回。「管理」首页不再堆放任何输入框与按钮，而是按「AI 与智能 / 消息与提醒 / 外观与系统」三大文件夹分组展示实时摘要，逐层下钻到专注单一职责的子页面（含 P0/P1 独立铃声页、状态与关键词子页、黑白名单与最近会话子页、事件日志与诊断导出子页）。
- **主机验证**：离线复编 `BUILD SUCCESSFUL in 6m 5s`（退出码 `0`，**0 Kotlin 编译警告**），单元测试 **56/56 通过**（含新增 `FolderNavTest` 4/4 覆盖全部 18 路由键值还原、面包屑与逐级返回断言）；Debug APK `10,153,834` 字节（约 9.68 MB），SHA-256 `354d84259fd68823334d5adf9dd4fced09fef271be37a80552d1d4afbe83d94d`，Room 保持 v2，权限集合无新增。真机交互手感留待真机实测。

---

## 2026-12-18（Phase 2 扁平精简 UI 与可选主题色 · 0.2.4-phase2，versionCode 6）

- **可选主题色与浅/深/跟随系统外观**：在 `UiThemeTokens.kt` 新增 6 套低饱和扁平配色预设（静谧蓝灰 / 极简墨黑 / 森系青绿 / 鸢尾靛蓝 / 暖陶琥珀 / 暮色梅紫）与 `UiDarkMode`（跟随系统 / 浅色 / 深色），共 12 套经 WCAG AA（≥ 4.5:1）对比度验证的配色方案；通过 `LocalIsDarkTheme` 让应用内切换明暗模式同步驱动语义标签与系统状态栏/导航栏图标，持久化于 `AiPreferences`，并在顶部栏和「设置」页提供实时换色预览。
- **全页扁平化与信息密度瘦身**：统一改为零阴影、1dp 细边框（`outlineVariant`）与 12dp 圆角卡片，底部导航栏采用扁平顶部分隔线。
- **消息页重点层级重构**：移除顶部三排重叠筛选芯片和常驻大搜索框，改为顶部搜索按钮按需展开 + 紧凑单行今日概览条（`今日 N · 滤噪 X%` + 快捷「待关注」按钮 + 4dp 比例条）+ 单排主视图标签（`重点 / 全部 / P0 / P1 / P2 / P3 / 待处理`）+ 来源下拉菜单与分组开关；消息卡片改为三层清晰结构，P0 醒目红条+淡底 tint、P1 琥珀左侧条、P2/P3 降噪弱化展示，非关键诊断徽章收进详情页。
- **设置 / 规则 / 状态页精简**：设置页顶部新增外观面板，模型/密钥配置（已保存密钥时默认收起）与预算单价改为可折叠面板，压缩 P0/P1 铃声操作按钮；规则页将状态自动生词置顶，外发模式改为扁平分段切换，关键词改用 `FlowRow`，会话规则与最近会话按需折叠；状态页新增顶部 2×2 扁平 KPI 概览并折叠采集诊断面板。
- **主机验证**：离线复编 `BUILD SUCCESSFUL in 1m 46s`（退出码 `0`，**0 Kotlin 编译警告**），单元测试 **52/52 通过**（含新增 `UiThemePresetTest` 3/3 对比度与持久化解析断言）；Debug APK `10,121,066` 字节（约 9.65 MB），SHA-256 `02eca3d3f6c1483177023f08753ab79b7cf0b6e39130f5fee59201a5d26bbd0d`，Room 保持 v2，权限集合无新增。真机界面阅读体验与主题切换留待真机实测。

---

## 2026-12-17（Phase 2 可视化、自动关键词与应用内铃声 · 0.2.3-phase2，versionCode 5）

- **解决国产系统渠道铃声入口不可用问题**：在 `SettingsScreen` 新增内联通知权限引导（Android 13+），为 P0 与 P1 分别接入官方 `RingtoneManager.ACTION_RINGTONE_PICKER` 应用内铃声选择与 2.5 秒防循环试听；更换铃声或震动后自动创建新版本渠道（`p0_urgent_popup_vN` / `p1_important_popup_vN`）并删除旧渠道，监听器防回环守卫升级为 `PriorityAlertNotifier.isAlertChannel(...)` 前缀匹配。
- **按工作/学习状态自动生成关键词**：在 `:core:contract` 新增 `StatusKeywordPresets`（4 组快捷场景预设 + 6 类离线关键词模板），在 `:core:ai` 新增 `OpenAiCompatibleAnalyzer.generateKeywords`（结构化分类 JSON 生成）与 `userContext` 注入；在 `RulesScreen` 新增「我的当前状态 · 自动生成关键词」卡片（支持勾选预览、追加/替换及「同步给 AI 作为判断背景」独立开关）。
- **方案 1 + 方案 2 融合可视化消息接收**：在 `AnalysisDao` 新增 `observeTodayDashboard` 当日统计查询（Room 仍为 `version = 2` 无表变更）；在 `Messages.kt` 落地呼吸监听状态胶囊、实时捕获/分析进度条（`LivePipelineState`）、三步漏斗（`今日收到 › 已滤除噪音% › 待你关注`）+ 四色堆叠降噪比例条 + 可点选来源迷你条，以及默认开启的「聚焦重点」视图（P0/P1 置顶，P2/P3/其他自动折叠到底部抽屉）。
- **主机验证**：离线复编 `BUILD SUCCESSFUL in 1m 43s`（退出码 `0`，**0 Kotlin 编译警告**），单元测试 **49/49 通过**；Debug APK `10,071,914` 字节，SHA-256 `c67a44c2129c795a3e8585fcb82968fbc7d4f2f53bed23f764b512e1548d2ba8`，权限集合无新增。真机铃声选择、动态渠道横幅及可视化交互留待真机实测。

---

## 2026-12-17（Phase 2 体验升级 · 0.2.1 / 0.2.2-phase2）

### 1. 真机反馈与迭代修复（0.2.1-phase2）

- 用户真机实测反馈 API 密钥输入框无法粘贴：定位为 `KeyboardType.Password` 触发国产系统安全键盘禁用了剪贴板粘贴。
- 将输入框改为 `KeyboardType.Ascii`（关闭自动纠错），新增基于 `ClipboardManager.coerceToText` 的一键「从剪贴板粘贴」（兼容网页富文本、自动去首尾空白与 `Bearer ` 前缀）与「显示/隐藏密钥」切换，并为 Base URL 新增一键粘贴、消息详情新增 `SelectionContainer` 长按选中复制。用户真机确认 API 连接测试成功。

### 2. 弹窗音效、多来源扩展与优先级视觉升级（0.2.2-phase2，versionCode 4）

- **P0 / P1 弹窗与提示音**：新增独立高重要性渠道 `p0_urgent_popup_v2`（双段震动 + 提示音 + `CATEGORY_ALARM`）与 `p1_important_popup_v1`（单段震动 + 提示音 + `CATEGORY_MESSAGE`），标题清晰展示 `【紧急/重要 · 来源】会话`，新增 `VIBRATE` 权限、应用内一键测试弹窗音效及直达系统通知渠道设置入口；监听器防回环守卫扩展至全部提醒渠道。
- **多来源扩展**：新增适配 **QQ / TIM / QQ HD**（`com.tencent.mobileqq` / `com.tencent.tim` / `com.tencent.minihd.qq`）、**QQ 邮箱**（`com.tencent.androidqqmail`）与 **Gmail**（`com.google.android.gm`），针对 QQ 折叠摘要/媒体占位和邮件「发件人 + 主题 + 正文摘要」/ `InboxStyle` 专项解析，并在 AI 请求中附带 `sourceType`。
- **双维分类与柔和优先级视觉**：消息中心拆分为可组合的「重要程度（带实时计数）× 信息来源」筛选，并支持「按时间 / 按重要程度分组」切换；新增深浅色柔和语义配色（[UiThemeTokens.kt](app/src/main/java/com/aiinbox/assistant/UiThemeTokens.kt)）、P0/P1 左侧 4dp 细强调条及 P3 自动弱化展示。Room 保持 `version = 2` 无表结构变更。
- **主机验证**：离线复编 `BUILD SUCCESSFUL in 2m 6s`（退出码 `0`，**0 Kotlin 编译警告**），单元测试 **41/41 通过**；Debug APK `10,006,374` 字节，SHA-256 `2e0b02e2222b764c28ae0fa8bae3d7edfc416a3cddcd862d24a2c28dddf82ef0`。真机弹窗横幅、QQ/邮件通知与覆盖升级留待真机实测。

---

## 2026-12-17（Phase 2 MVP · 0.2.0-phase2）

### 1. 阶段目标与架构落地

- 阶段一 APK 经用户真机实测可正常捕获消息，随后按阶段二 MVP 目标演进至 `0.2.0-phase2`（`versionCode = 2`）。
- 确认默认 AI 外发授权采用 **方案 B（`ALL_EXCEPT_BLACKLIST`）**：AI 默认关闭；用户填写密钥并开启 AI 后，除黑名单与不可用正文外自动允许分析，随时可在「规则」页切换为 `WHITELIST_ONLY`。
- 新增独立纯 JVM 模块 `:core:ai`（OkHttp `4.12.0` + `kotlinx-serialization-json` `1.7.3`），支持 OpenAI 兼容 `chat/completions` 接口与 DeepSeek / 通义千问 / OpenAI / 自定义预设，强制禁止编造截止时间（`deadline` 仅接受正文逐字子串，否则归为 `null`），提供低 Token 独立连接探测与完整 `MockWebServer` 单元测试。
- 在 `:core:contract` 扩展 `MessageFilterEngine`（黑名单优先、正文校验、白名单门控、校园关键词匹配、保守本地规则降级）。
- 将 `:core:database` 升级为 Room `version = 2`，导出 `core/database/schemas/com.aiinbox.core.database.AppDatabase/2.json`，编写显式 `MIGRATION_1_2`（无破坏性迁移），新增 `chat_rules`、`keyword_rules`、`message_analyses`（外键 `ON DELETE CASCADE`）与 `ai_usage_logs` 表。
- 在 `:app` 新增：
  - `ApiKeyVault`：基于 Android Keystore AES-256-GCM 加密 API Key，并以保存的 `baseUrl` 作为 GCM AAD 绑定，防止切换端点误发旧密钥；禁止备份并零日志输出。
  - `AnalysisCoordinator`：自动分析新入库消息，提供 24 小时指纹缓存复用、每日调用次数与估算费用上限检测、本地规则回退、紧急消息直通与普通消息 1500 ms 轻度防抖、手动重分析及过期消息清理。
  - `PriorityAlertNotifier`：高重要性渠道 `p0_urgent_alerts` 发送 P0 紧急推送，点按经 `singleTop` `MainActivity` 深链直达对应消息详情；监听器入口显式排除本包 `p0_urgent_alerts` 渠道以防止自测回环。
  - 四标签 Material 3 界面（`消息`、`规则`、`设置`、`状态`）与脱敏报告更新（AI 摘要/依据/建议/原句/截止时间/错误文本在脱敏报告中统一遮蔽，且永不导出密钥）。

### 2. 主机独立编译、审查与复验

- 首次在线主机 Gradle 全量构建（含拉取 OkHttp / MockWebServer / kotlinx-serialization 依赖与 KSP 生成 `2.json`）通过：`BUILD SUCCESSFUL in 3m 38s`，74 项任务执行，退出码 `0`，**0 Kotlin 编译警告**。
- 独立代码复核确认 `2.json` 与 `MIGRATION_1_2` 的全部表结构、字段类型、空值约束、外键级联及索引名称完全一致；同时优化 `Messages.kt` 详情页置信度百分比及费用 `USD %.6f` 展示。
- 优化后主机离线复编（`gradle.bat --no-daemon --offline --init-script <temp-aliyun-init.gradle> :core:contract:test :core:ai:test :core:database:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug --stacktrace`）通过：`BUILD SUCCESSFUL in 43s`，退出码 `0`，**0 Kotlin 编译警告**。
- 单元测试 **32/32 通过**；最终 Debug APK 为 `10,153,781` 字节，SHA-256 `d531e8590bd7096c3e01922f2a88f2df9c7ff8e573c1fa3366063fdd7ca69fac`。
- 权限审查与静态隐私扫描确认新增且仅新增 `INTERNET` 与 `ACCESS_NETWORK_STATE`，零 `Log.*` 调用、零硬编码密钥、零镜像仓库污染。真机 Keystore、真实模型 API 联调、P0 推送及 v1 → v2 覆盖升级留待真机实测，详见 [测试报告](TEST_REPORT.md)。

---

## 2026-12-17（Phase 1 · 0.1.0-phase1）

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
