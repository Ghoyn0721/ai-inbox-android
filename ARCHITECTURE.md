# 架构与边界

## 九层目标与路线

九层是职责划分。Phase 1 只有三个 Gradle 模块，后续项均为规划。

| 层 | 责任 | 落点与阶段 |
|---|---|---|
| 1 | 通知采集层 | Phase 1 已通过 `:core:contract` 与 `:app` 实现基础采集 |
| 2 | 本地数据层 | Phase 1 已通过 `:core:database` 实现消息与事件持久化 |
| 3 | 消息预处理层 | Phase 1 已在 `:core:contract` 实现解析、去重与基础开关过滤，来源开关由 `:app` 执行。Phase 2–3 规划黑白名单、关键词过滤与批量合并 |
| 4 | AI 分析层 | Phase 2 规划兼容 OpenAI API，输出 P0–P3 重要性分级的结构化 JSON |
| 5 | 个性化规则层 | Phase 3 规划用户纠错反馈与个性化筛选规则 |
| 6 | 待办管理层 | Phase 3 规划待办提取、截止时间与状态管理 |
| 7 | 通知与提醒层 | Phase 2 规划 P0 主动推送。Phase 3 规划每日简报、截止提醒与勿扰时段 |
| 8 | 用户界面层 | Phase 1 已在 `:app` 实现消息、状态、日志三页最小验证界面。Phase 2–3 规划完整六页界面 |
| 9 | 配置与安全管理层 | Phase 1 已实现非敏感开关、脱敏导出、零联网与禁用备份。Phase 2 规划通过 Android Keystore 管理加密密钥，加密存储 API Key |

### 阶段路线

- **Phase 1（当前，待真机验证）** 完成环境调查、架构设计和最小通知监听验证程序，通过真机测试判断采集可行性。
- **Phase 2（规划，MVP）** 完善采集、本地存储与列表、去重和基础过滤，增加 AI API 配置、重要性分析和重要消息推送。
- **Phase 3（规划，完整工作流）** 实现待办提取、每日简报、截止时间提醒、个性化规则、分层降本与每日预算控制、运行状态监控。
- **Phase 4（规划，优化与验收）** 排查遗漏、重复和误判，验证后台稳定性、重启与网络恢复，验收功耗、费用、隐私安全与 UI 可用性。

## 数据流

`:app` 依赖两个核心模块，`:core:database` 依赖纯 JVM 契约。应用容器共享设置、仓库和监督式 IO 协程作用域。监听回调先检查微信、企业微信或自测包名与开关，再同步提取字段。异常只报告固定错误分类。未启用包不读取 extras，也不记包名。已启用包的常驻通知与分组摘要由解析选项默认过滤。

1. `RawNotificationSnapshot` 固化原始通知。优先逐条处理 MessagingStyle，空正文保留缺失状态。其次处理无大文本时的非空 InboxStyle 行，最后选择较长大文本、普通文本或 ticker。原始标题和文本对应选中的标题及条目，完整 extras 不入库。
2. `NotificationParser.parse` 返回 `Parsed` 或 `Ignored`。MessagingStyle 优先采用显式会话标志。`isGroupConversation == false` 时，即使发送者与会话标题不同也判定为 DIRECT，发送者缺失时可用标题。明确群聊缺少会话标题时，群名可回退到通知标题。仅在标志缺失时，才用非空且不同的会话标题和发送者判断群聊。普通群通知按受限前缀拆分，未知会话还须有折叠前缀并排除通用标签，仍标记 PARTIAL。两者都排除时间、以 `//` 开头的候选正文以及 http、https、ftp、mailto、tel、weixin 等协议前缀，避免将 URL 或 URI 拆成发送者。未知字段保留 null 或 UNKNOWN，不推断截止时间。
3. 保留摘要时使用 GROUP_SUMMARY。正文为空、通用隐藏、系统脱敏或媒体占位的专用状态优先于 PARTIAL。折叠只保留可见内容和数量，媒体无二进制内容。多条限制以 `; ` 连接。统计中除 COMPLETE 外全部算不完整。
4. IO 作用域调用 `InboxRepository`。Room 事务内解析、查候选、判重、更新或插入并写事件，避免并发先查后写。首次和末次观察时间使用入库时钟，接收时间使用通知 postTime，来源消息时间仅来自消息条目。Room Flow 驱动列表和统计。日志保留最近 1000 条，界面显示 200 条，导出取 500 条。消息无自动过期策略，测试后应主动清空。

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

`MessageSourceDescriptor` 用于描述来源，`SourceType` 预留 QQ、EMAIL、CALENDAR。QQ 通知可新增 `NotificationParser` 实现并显式加入开关和分发。QQ 邮箱、Gmail、日历等应由独立授权适配器处理账户、来源 ID 与增量游标，复用 `NormalizedMessage` 的语义和完整度约定。非通知来源需先抽取通用入库入口并设计稳定来源键，当前仓库仅接收通知快照。

## 平台限制

- Android 13–16 的侧载应用可能遇到[受限制的设置](https://support.google.com/android/answer/12623953?hl=zh-Hans)，受安装来源、系统与策略影响。通知使用权和本机发送权限分开。仅在用户明确自测时申请发送权限。
- [Android 15 敏感通知保护](https://developer.android.com/about/versions/15/behavior-changes-all)可能遮蔽验证码。仅识别实际收到的中英文提示，其他系统文案可能无法识别。禁止绕过遮蔽。[Android 16 自动分组](https://developer.android.com/develop/ui/compose/notifications)可能改变 groupKey 与摘要数量。
- [NotificationListenerService](https://developer.android.com/reference/android/service/notification/NotificationListenerService) 由系统绑定。状态页只在已连接时通过弱引用读取当前活动通知。断开、开机、应用更新或手动操作可在已授权时请求重绑，进程内共用 10 秒冷却。请求成功仅代表已提交，连接以实际回调为准。进程被杀可能失去尚未落库的任务。
- [OPPO 省电管理](https://support.oppo.com/lk/answer/?aid=neu135)可能限制后台活动。按机型检查自启动、关联启动、后台电池及任务加锁。电池按钮仅打开系统列表。当前没有前台服务。未来若确有用户可见的持续任务，先评估后台启动限制和常驻通知成本；Android 14+ 的 [specialUse](https://developer.android.com/develop/background-work/services/fgs/service-types) 还需符合适用条件、声明服务类型、相应权限和子类型理由，按分发渠道接受审核，不能保证监听常驻。

## 隐私与外部接口核查

无 INTERNET 权限，关闭备份并排除数据库及偏好。默认诊断保留结构字段、键名、类型和数量。启用原始字段预览后，最多保存 32 个文本、数值或布尔字段。`CharSequence`（包括 `SpannableString`）转为纯文本后最多保留 160 个字符，数值文本最多保留 40 个字符。不开启预览仍保存选中消息原文。日志不记录消息内容。

导出读取一致快照，写入私有缓存 exports 子目录，FileProvider 仅临时授予所选接收方读取权限。脱敏版替换发送者、会话、群名、正文、原始标题和文本、通知键及标签、分组键、渠道 ID 和去重指纹，移除 rawExtrasPreview。短哈希未加盐，可能被字典匹配。设备信息、时间、结构键名仍可关联。缓存保留至清空或系统回收。清空不撤销外部副本，也不阻止后续新通知入库。

- [New Computer 官方公告](https://new.computer/)确认 New Computer 与 Dot 关停。该 Dot 已停止服务，无可用的公开 API、MCP 或 webhook 接口。
- [ChatGPT 自定义 MCP](https://help.openai.com/en/articles/12584461-connecting-custom-mcp-servers-in-chatgpt)支持在适用账户与工作区权限下连接远程工具。未来可由用户授权的个人后端提供受限 MCP 查询，按来源和字段控制访问。
- [Responses API](https://developers.openai.com/api/docs/guides/migrate-to-responses)使用有凭据的 `POST /v1/responses`。[OpenAI Webhooks](https://developers.openai.com/api/docs/guides/webhooks)向开发者控制的 HTTP 端点发送 API 事件。二者均不能据此推定可向消费者 ChatGPT 会话直接无认证推送。后续应由个人后端保管凭据、验证签名、限制出站数据并提供撤销机制。
