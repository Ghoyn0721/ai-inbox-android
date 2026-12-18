# 架构与边界

## 九层目标与路线

当前版本为 0.3.0-phase3（versionCode 8）。九层描述职责，工程包含四个 Gradle 模块。

| 层 | 责任 | 落点与阶段 |
|---|---|---|
| 1 | 通知采集层 | Phase 1–2 通过 `:core:contract` 与 `:app` 实现多来源采集与去重 |
| 2 | 本地数据层 | `:core:database`（Room v3，`MIGRATION_1_2` / `MIGRATION_2_3`）持久化消息、分析、用量、待办、简报与纠错 |
| 3 | 消息预处理层 | `:core:contract` 提供解析、去重、黑白名单、关键词匹配、保守截止时间解析与本地降级 |
| 4 | AI 分析层 | 独立 JVM 模块 `:core:ai` 支持单条分析、批量分析（≤5 条）、关键词生成、简报润色与低置信度进阶复核 |
| 5 | 个性化规则层 | Phase 3 已实现用户纠错记录持久化（`user_corrections`）并反馈至后续 AI 提示词与本地降级 |
| 6 | 待办管理层 | Phase 3 已实现待办自动提取、手动增改、完成/重开、延迟处理与 WorkManager 截止提醒 |
| 7 | 通知与提醒层 | P0/P1 动态版本弹窗铃声渠道、待办截止提醒渠道、每日简报渠道与勿扰时段控制 |
| 8 | 用户界面层 | `:app` 采用 Material 3 扁平留白布局，提供简报、消息（含左侧抽屉）、待办、管理（22 路由三级目录）四页及 6 套主题色 |
| 9 | 配置与安全管理层 | Android Keystore 保护 AES-256-GCM 密钥，私有偏好保存 API Key 密文与 IV，禁用备份 |

### 阶段路线

- **Phase 1（基础采集）** 完成环境调查、架构设计和最小通知监听验证程序，通过真机测试验证采集可行性。
- **Phase 2（MVP 与交互演进）** 完善多来源采集、本地存储、去重过滤、AI API 配置、P0/P1 弹窗铃声、状态生词及留白扁平目录 UI。
- **Phase 3（当前，完整工作流）** 实现待办自动提取与管理、每日结构化简报、WorkManager 截止提醒与重复提醒控制、勿扰时段、用户纠错学习、普通消息批量分析及可选进阶模型复核。
- **Phase 4（规划，优化与验收）** 排查遗漏、重复和误判，验证后台稳定性、重启与网络恢复，验收功耗、费用、隐私安全与 UI 可用性。

## 数据流

`:app` 依赖三个核心模块，`:core:ai` 和 `:core:database` 依赖纯 JVM 契约。应用容器共享设置、仓库和监督式 IO 协程作用域。监听回调先通过 `SourceType.fromPackageName` 检查微信、企业微信、QQ/TIM/QQ HD、QQ 邮箱、Gmail 或自测包名与开关，再同步提取字段。异常只报告固定错误分类。未启用包不读取 extras，也不记包名。已启用包的常驻通知与分组摘要由解析选项默认过滤。

1. `RawNotificationSnapshot` 固化原始通知。即时通讯优先逐条处理 MessagingStyle，空正文保留缺失状态。其次处理无大文本时的非空 InboxStyle 行，最后选择较长大文本、普通文本或 ticker。QQ 识别折叠摘要和媒体占位。邮件在无大文本时逐行保留 InboxStyle 内容，不猜测每行发件人。单封邮件排除通用标题，组合主题与摘要，避免重复主题。完整 extras 不入库。
2. `NotificationParser.parse` 返回 `Parsed` 或 `Ignored`。MessagingStyle 优先采用显式会话标志。`isGroupConversation == false` 时，即使发送者与会话标题不同也判定为 DIRECT，发送者缺失时可用标题。明确群聊缺少会话标题时，群名可回退到通知标题。仅在标志缺失时，才用非空且不同的会话标题和发送者判断群聊。普通群通知按受限前缀拆分，未知会话还须有折叠前缀并排除通用标签，仍标记 PARTIAL。两者都排除时间、以 `//` 开头的候选正文以及 http、https、ftp、mailto、tel、weixin 等协议前缀，避免将 URL 或 URI 拆成发送者。未知字段保留 null 或 UNKNOWN，不推断截止时间。
3. 保留摘要时使用 GROUP_SUMMARY。正文为空、通用隐藏、系统脱敏或媒体占位的专用状态优先于 PARTIAL。折叠只保留可见内容和数量，媒体无二进制内容。多条限制以 `; ` 连接。统计中除 COMPLETE 外全部算不完整。
4. IO 作用域调用 `InboxRepository`。Room 事务内解析、查候选、判重、更新或插入并写事件，避免并发先查后写。首次和末次观察时间使用入库时钟，接收时间使用通知 postTime，来源消息时间仅来自消息条目。Room Flow 驱动列表和统计。日志保留最近 1000 条，界面显示 200 条，导出取 500 条。消息默认保留 30 天，可选 7 天、90 天或永久。

### Room v3、分层分析与 Phase 3 调度

0.3.0 将 Room 升级为 `version = 3`（导出 `3.json`，`identityHash = 2850b7687e4cda5ac3be63a45555b602`），通过显式 `MIGRATION_2_3` 新增三张表并保留全部历史数据：

- `todos`：外键 `sourceMessageId -> captured_messages(id) ON DELETE SET NULL`（唯一索引保证同一消息不重复自动生成待办，多条手动待办 `NULL` 互不冲突），记录 `isManual`、标题、优先级、`OPEN/SNOOZED/DONE` 状态、原始截止文本 `deadlineText`、保守解析的 `deadlineAtMillis`、`snoozedUntilMillis`、`lastRemindedAtMillis` 与 `remindCount`。
- `daily_briefings`：按唯一 `briefingDate`（`YYYY-MM-DD`）持久化每日简报标题、JSON 结构化正文（`BriefingCodec`）及 `fromAi` 来源标识。
- `user_corrections`：外键 `messageId -> captured_messages(id) ON DELETE SET NULL`，记录来源、会话名、原优先级与用户纠正后的优先级。

核心运行机制补充：

1. **普通消息批量分析与进阶复核**：紧急快通道消息（命中白名单、关键词或私聊）直接单条分析；启用批量分析时，普通消息在内存队列中合并（默认 10 秒窗口、每批最多 5 条），派发时在共享 `Mutex` 门控下重新核对规则与 24 小时缓存，经 `OpenAiCompatibleAnalyzer.analyzeBatch` 合并单次调用并逐条校验截止时间原文字串。若配置了 `escalationModel` 且主模型对 P0/P1 或关键词命中消息返回低于阈值的置信度，且当日调用与预算尚有余量，则额外复核一次并记录 `AI_ESCALATED` 与对应消耗。
2. **用户纠错学习**：用户修改消息优先级时写入 `user_corrections` 并同步更新 `message_analyses`（升级为 P0/P1 时自动同步待办）；最近最多 8 条纠错偏好以结构化提示传入后续 AI 请求与本地降级判断。
3. **每日简报与待办截止提醒（WorkManager 2.10.0）**：`WorkflowScheduler` 注册每 15 分钟运行的 `TodoReminderWorker` 与按本地目标时刻计算的 `DailyBriefingWorker`（应用启动与开机/更新广播 `BootRebindReceiver` 均自动校准调度）。提醒渠道新增 `todo_deadline_reminders_v1` 与 `daily_briefing_v1`，均纳入 `PriorityAlertNotifier.isAlertChannel` 排除列表以防止监听自回环，且受 `DndSchedule` 勿扰时段约束（支持 P0 穿透勿扰，被静音时记录 `ALERT_SUPPRESSED_DND`）。
4. **隐私外发边界**：简报 AI 润色仅接收满足当前外发策略的消息与待办；因原消息被清理而脱钩的自动待办（`sourceMessageId == null && !isManual`）仅保留本地简报，不随 AI 简报请求外发。

Room v2 原有表结构与分析基础流程保持如下：

今日看板按设备时区零点起的入库消息接收时间聚合，每分钟检查日期变化。总量包含自测，来源条仅展示当天有记录的五类外部来源。降噪率为 P3 与跳过数之和占今日总量的比例，四色条末段合并 P3 与所有未分级消息。关注数为 P0 与 P1 之和。默认聚焦仅在全部优先级且搜索为空时生效。活动条使用进程内 `LivePipelineState`，只展示来源、处理阶段和分类结果，可手动关闭或超时消失。

状态与背景开关存入私有偏好，开关默认开启。主动生成关键词仅发送状态，独立于消息分析额度，沿用相同的地址、鉴权、禁重定向和响应校验。AI 不可用时按六类场景匹配本地模板。选中词经去重后在 Room 事务中追加或替换。

Room v2 保留 captured_messages 和 listener_events，显式 MIGRATION_1_2 新增 chat_rules、keyword_rules、message_analyses 和 ai_usage_logs。messageId 是分析表的主键，引用消息并级联删除。查询通过左连接保留未分析的旧消息。用量记录不含原文，独立于消息保留期限。启动和自动处理时按 24 小时间隔清理过期消息，更改期限或手动清理时立即执行。默认关键词首次写入，删除后不会因重启补回。

1. 只将新插入的 ID 交给进程内协调器。黑名单优先，其次检查正文可用性，再执行白名单限制。默认授权为方案 B（ALL_EXCEPT_BLACKLIST），可收紧为 WHITELIST_ONLY。规则按来源和目标字段去首尾空白后忽略大小写精确匹配。私聊、白名单及正文含关键词的消息直接排队，其他可分析消息先等待 1500 ms。处理时重新读取规则。
2. 复用 24 小时内同指纹的成功结果，缓存命中不延长原结果有效期。手动重分析跳过缓存。仅启用 AI 且密钥可解密、当日本地日期的调用次数和估算费用均未达上限时调用模型。串行处理避免并发重复消费额度。连接测试为用户主动发起的独立请求，不含通知内容，不计入分析统计。
3. 分析请求包含来源类型、正文、聊天类型和命中关键词。背景开关开启且状态非空时附加 `userContext`（最多 300 字），仅用于判断相关性。请求禁止重定向，使用 HTTPS，JVM 测试允许 HTTP 回环地址。解析器提取平衡 JSON 对象，将置信度限制在 0–1，丢弃未逐字出现在正文中的截止时间。模型仍可能误判语义。默认本地回退仅产生 P1–P3，截止时间始终为空。用量按服务返回的输入和输出 token 数分别乘配置单价再除以一百万，失败尝试计次数，缺少用量时费用可能偏低。
4. 启用 AI 和对应提醒时，仅 ANALYZED、CACHE_HIT 的 P0/P1 结果分别使用高重要性渠道 `p0_urgent_popup_vN` 和 `p1_important_popup_vN`，初始版本为 2 和 1。铃声 URI 为 null 表示系统默认，空串表示静音。更换铃声递增对应版本，调整震动递增两个版本，创建新渠道后删除旧渠道。消息级时间戳与同指纹 30 分钟冷却阻止重复提醒。监听器在提取字段前按前缀排除本包两个系列的全部版本和旧 `p0_urgent_alerts` 渠道，主动同步也走相同入口。不可变 PendingIntent 用唯一数据 URI 和请求码区分消息，将消息 ID 交给 singleTop Activity，冷启动及 onNewIntent 均可打开独立于列表筛选的详情页。队列不跨进程重启，未处理消息可手动重试。

### 去重

去重指纹为以下五项以竖线连接后计算的 UTF-8 SHA-256 小写十六进制值。

```text
packageName | groupKey 或 notificationKey | conversationLabel | sender | 归一正文或 captureStatus
```

实际分隔符两侧不加空格。会话、发送者缺失时为空串，正文去首尾空白并压缩连续空白。仅比较同指纹记录，按下列顺序优先匹配，时间差取绝对值。

1. 相同通知键与发布时间。
2. 两个非空来源消息时间相同。带来源时间时检索该指纹全部历史，支持长时间后重放。
3. 相同通知键、折叠数相等且相差至多 5 秒。
4. 折叠数相等且相差至多 15 秒。

其余保留新行。折叠数从 2 变 3 或相隔 30 秒，且未命中前两项时均保留。短时真实重复、隐藏正文及同一通知中内容完全相同的条目仍可能误合并。自动分组改变指纹也可能漏判。重复只累加计数和最后观察时间。

### 扩展

QQ、TIM、QQ HD 共用 QQ 来源和采集开关，去重保留实际包名。QQ 邮箱、Gmail 仅处理系统可见的通知字段，不连接邮箱或同步历史邮件。未来接入账户或日历时需单独授权并设计稳定的来源键。

## 平台限制

- Android 13–16 的侧载应用可能遇到[受限制的设置](https://support.google.com/android/answer/12623953?hl=zh-Hans)，受安装来源、系统与策略影响。通知使用权和本机发送权限分开。用户可以在设置页或状态页申请发送权限。
- [Android 15 敏感通知保护](https://developer.android.com/about/versions/15/behavior-changes-all)可能遮蔽验证码。仅识别实际收到的中英文提示，其他系统文案可能无法识别。禁止绕过遮蔽。[Android 16 自动分组](https://developer.android.com/develop/ui/compose/notifications)可能改变 groupKey 与摘要数量。
- [NotificationListenerService](https://developer.android.com/reference/android/service/notification/NotificationListenerService) 由系统绑定。状态页只在已连接时通过弱引用读取当前活动通知。断开、开机、应用更新或手动操作可在已授权时请求重绑，进程内共用 10 秒冷却。请求成功仅代表已提交，连接以实际回调为准。进程被杀可能失去尚未落库的任务。
- [OPPO 省电管理](https://support.oppo.com/lk/answer/?aid=neu135)可能限制后台活动。按机型检查自启动、关联启动、后台电池及任务加锁。电池按钮仅打开系统列表。当前没有前台服务。未来若确有用户可见的持续任务，先评估后台启动限制和常驻通知成本；Android 14+ 的 [specialUse](https://developer.android.com/develop/background-work/services/fgs/service-types) 还需符合适用条件、声明服务类型、相应权限和子类型理由，按分发渠道接受审核，不能保证监听常驻。

## 隐私与外部接口核查

声明 INTERNET 和 ACCESS_NETWORK_STATE，默认关闭 AI。密钥加密时使用保存的服务地址作为附加认证数据，禁止切换地址后复用旧密钥。关闭备份并排除数据库及偏好。默认诊断保留结构字段、键名、类型和数量。启用原始字段预览后，最多保存 32 个文本、数值或布尔字段。`CharSequence`（包括 `SpannableString`）转为纯文本后最多保留 160 个字符，数值文本最多保留 40 个字符。不开启预览仍保存选中消息原文。日志不记录消息内容。

导出读取一致快照，写入私有缓存 exports 子目录，FileProvider 仅临时授予所选接收方读取权限。脱敏版替换发送者、会话、群名、正文、原始标题和文本、通知键及标签、分组键、渠道 ID 和去重指纹，移除 rawExtrasPreview。分析摘要、依据、建议、原句、截止时间和错误文本也脱敏，保留模型名、状态、等级、置信度和用量。报告不访问密钥存储。短哈希未加盐，可能被字典匹配。设备信息、时间、结构键名仍可关联。缓存保留至清空或系统回收。清空不撤销外部副本，也不阻止后续新通知入库。

- [New Computer 官方公告](https://new.computer/)确认 New Computer 与 Dot 关停。该 Dot 已停止服务，无可用的公开 API、MCP 或 webhook 接口。
- [ChatGPT 自定义 MCP](https://help.openai.com/en/articles/12584461-connecting-custom-mcp-servers-in-chatgpt)支持在适用账户与工作区权限下连接远程工具。未来可由用户授权的个人后端提供受限 MCP 查询，按来源和字段控制访问。
- [Responses API](https://developers.openai.com/api/docs/guides/migrate-to-responses)使用有凭据的 `POST /v1/responses`。[OpenAI Webhooks](https://developers.openai.com/api/docs/guides/webhooks)向开发者控制的 HTTP 端点发送 API 事件。二者均不能据此推定可向消费者 ChatGPT 会话直接无认证推送。后续应由个人后端保管凭据、验证签名、限制出站数据并提供撤销机制。
