# AI Inbox · Windows 桌面挂件

这是一个 .NET 8 WPF 桌面程序。挂件可在本机独立使用，也可通过 `hub-sync-contract-v1` 与 Android 账号同步。只使用系统框架和官方 API，不读取其他桌面程序的窗口、数据库或用户登录凭据。

## 构建、运行与测试

在装有 **.NET 8 SDK 和 Windows Desktop 组件** 的 Windows 电脑上，从仓库根目录运行以下 PowerShell 命令。

```powershell
dotnet build pc-widget/AiInbox.Widget.sln -c Release
dotnet run --project pc-widget/AiInbox.Widget.Tests -c Release
& .\pc-widget\AiInbox.Widget.App\bin\Release\net8.0-windows\AiInbox.Widget.App.exe
```

也可运行 `dotnet run --project pc-widget/AiInbox.Widget.App -c Release`。复制到另一台电脑时保留整个输出目录，并安装 .NET 8 桌面运行时。三个工程均无外部 NuGet 引用，子目录的 NuGet.Config 清空包源。若默认 SDK 较新且要求的 8.0 引用包补丁不存在，Directory.Build.targets 会使用本机已安装的 .NET 8 引用包和应用宿主。首次离线构建之前须装好完整的 SDK。

常规测试在本机临时端口启动 HttpListener，GitHub 与 Discord 使用内存响应，无需任何真实凭据。Windows 下另测 DPAPI、账号隔离、断线重试与连接器重启。若已装 Node.js 24，可用下列命令额外启动仓库的真实服务端并模拟 Android 对端。该模式使用随机环回端口、内存数据库和一次性账号，测试结束后关闭进程。

```powershell
dotnet run --project pc-widget/AiInbox.Widget.Tests -c Release -- --live
```

## 操作

- 单击挂件展开或收起面板。移动满 5 个屏幕像素即开始拖动。靠近工作区边缘 24 个布局单位内松开会吸附，并记住位置。Esc 收起面板。
- 右键挂件或系统托盘图标可同步、置顶、隐藏或退出。隐藏后从托盘恢复。关闭面板不会退出应用。
- 状态点灰色为本地，黄色为同步中，绿色为在线，红色为离线。挂件分别统计全部未删除的 P0、P1 和未完成待办，超过 99 显示 99+。
- **简报** 优先显示本机日期对应的同步简报，并汇总缓存中的各平台消息、紧急事项和截止预览。**重要** 可叠加来源和优先级筛选。“全部”也包括 P3 及未分级消息。打开链接仅支持 HTTP 和 HTTPS，请先核对悬停提示中的域名。
- **待办** 可添加、完成、延后 1 小时或重开。截止时间建议输入本地时间，例如 `2027-01-08 18:00`。无法转换为时间的内容原样保存为说明。延后会同步 SNOOZED 和提醒时间，桌面端不另发系统闹钟。
- **设置** 底部可选择六种配色、浅色或深色、置顶与挂件透明度。账号和连接器均可按需配置。

## 手机与电脑使用同一账号

1. 按 [同步服务说明](../sync-server/README.md) 启动服务。电脑上的默认地址是 `http://127.0.0.1:8787`。在挂件的 **设置 → 账号与多端同步** 中输入服务器根地址，无需附加 API 路径。首次注册使用至少 8 位密码。
2. 在支持同步的 Android 版本上连接同一台服务器，并登录同一账号。手机需填写电脑可达的局域网地址或 HTTPS 域名。手机上的 127.0.0.1 指向手机自身。手机端的同步范围会影响可见消息。
3. 两端分别同步，检查设备列表。PC 按账号合并消息、待办及简报。来源通知和待办会上传，账号下离线操作会先落盘再重试。仅以成功拉取页面的 serverSeq 推进游标，按 updatedAtMillis 合并改动和删除标记。挂件不编辑或应用手机规则包。
4. 默认每 90 秒轮询，手动同步可立即刷新。待办变更会立即尝试同步。手机看到改动的时间取决于手机端下一次同步。切换服务器、账号或凭据过期时请先退出登录，再重新登录。

公网强制使用 HTTPS。仅 localhost、127.0.0.1 以及 10/8、172.16/12、192.168/16 的数字 IPv4 地址允许 HTTP。HTTP 流量为明文，请仅在可信网络中使用，敏感数据建议始终使用 HTTPS。挂件不会自动跟随认证重定向。

## 官方来源

建议先登录目标账号，再配置来源。登录后新接入的消息会同步到该账号的服务器和其他设备。仅处理你获准访问及转发的内容。

### GitHub

按 [GitHub 通知 REST 文档](https://docs.github.com/en/rest/activity/notifications) 创建带 notifications 权限的 classic PAT。勾选启用，粘贴到密码框并点击“保存并拉取测试”。轮询未读通知，复用 ETag 和 Last-Modified，并遵循 X-Poll-Interval。同一通知线程复用 ID。安全警报及可识别的 CI 失败为 P0，提及、请求评审、分配及作者通知为 P1，其他为 P2。CI 仅在标题或返回字段明确指示失败时升级。

### Discord

**仅支持官方 Bot Token，严禁用户自用 Token。** 在 Developer Portal 创建 Bot 并授权加入目标服务器，授予 View Channel 与 Read Message History。按需要启用 Message Content Intent。详见 [频道消息 API](https://docs.discord.com/developers/resources/message#get-channel-messages) 和 [频道信息 API](https://docs.discord.com/developers/resources/channel#get-channel)。

输入原始 Bot Token 和用逗号分隔的数字频道 ID。请求只使用 Bot 认证。每个频道首次取最近 10 条，后续按消息 ID 增量拉取，每轮最多 10 页。全体提及或 @here 为 P0，用户、角色提及和自定义关键词为 P1，其余为 P2。缺少正文权限时只能展示可读元数据。测试两个连接器时，空令牌沿用已保存值，取消勾选后保存可清除相应凭据。

### 钉钉、飞书、Slack、Discord、GitHub 与通用 Webhook

1. 登录后点击“生成/轮换 Webhook 令牌”。轮换会立即废止旧值。复制 Ingest URL 和 Token 到可信中继的保密配置。不要把令牌放入 URL、源码或日志。
2. “发送钉钉测试通知”和“发送 GitHub 测试通知”直接调用当前同步服务，可在重要列表与待办中检查结果。每次测试都会写入真实账号。这验证中继之后的链路，第三方平台仍需自行授权和配置回调。
3. 使用平台的官方机器人、事件订阅或应用回调。中继负责验证来源签名、处理挑战和解密、筛选已授权内容、去重，再向 `/api/v1/ingest/webhook` 发送 JSON，添加 `X-Webhook-Token` 请求头。群机器人用于向群内发消息的入站 URL 不能用来读取聊天记录。
4. 钉钉可转发含 msgtype 和 text.content 的消息，飞书可转发 im.message.receive_v1 事件并标注 FEISHU，Slack 可转发 Events API 的 event，Discord 可转发官方 Bot 事件并标注 DISCORD。GitHub 需保留 X-GitHub-Event。详见 [服务端接收规则](../sync-server/README.md#webhook-relays)。

通用 JSON 示例

```json
{
  "sourceType": "CUSTOM",
  "title": "课程通知",
  "body": "请确认作业提交状态",
  "priority": "P1",
  "actionRequired": true
}
```

## 本地数据与隐私

- 根目录为 `%LOCALAPPDATA%\AiInboxWidget\`。secrets.json 只保存 [Windows 当前用户 DPAPI](https://learn.microsoft.com/en-us/windows/win32/api/dpapi/nf-dpapi-cryptprotectdata) 密文，包括 JWT、PAT、Bot 和 Webhook 令牌。密码只在认证时使用。令牌复制后请妥善管理剪贴板。
- active.json 选择当前配置。local 和按服务器地址与用户 ID 散列命名的目录分别保存 state.json，包含配置、游标、消息、简报、待办及待推送 ID。缓存内容是明文，请保护 Windows 账号和目录访问权限。保存时先写入同目录临时文件，再原子替换。
- 未登录时的消息、待办和来源设置独立保留，不会自动上传或迁移给新登录账号。退出登录会尝试撤销会话并清除本机该会话及 Webhook 凭据，账号缓存和加密的连接器设置仍会保留，离线退出无法保证服务器已撤销会话。删除本地数据前先确认同步完成并退出程序，避免丢失待推送修改。
