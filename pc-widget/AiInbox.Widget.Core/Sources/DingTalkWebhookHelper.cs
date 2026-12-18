namespace AiInbox.Widget.Core;

public static class DingTalkWebhookHelper
{
    public static readonly Dictionary<string, string> Instructions = new()
    {
        ["钉钉"] = "用企业应用机器人接收授权消息，验证回调并转发 msgtype 和 text.content。",
        ["飞书"] = "订阅 im.message.receive_v1，完成验证与解密后转发事件，标记 sourceType 为 FEISHU。",
        ["Slack"] = "在 Events API 订阅允许的 message 事件，校验签名与挑战后转发 event。",
        ["Discord"] = "用官方 Bot 接收授权频道事件，转发 content 和 author，标记 sourceType 为 DISCORD。",
        ["GitHub"] = "核验仓库 Webhook 签名并保留 X-GitHub-Event 请求头。",
        ["通用"] = "POST JSON，包含 sourceType、title、body、priority。由可信中继添加 X-Webhook-Token。"
    };

    public static string Classify(string text) =>
        text.Contains("紧急") || text.Contains("@所有人") ? "P0" :
        DiscordBotAdapter.Classify(text, ["请确认", "截止", "请审批", "待办"]);

    public static object TestPayload(bool github) => github
        ? new { action = "review_requested", repository = new { full_name = "demo/inbox" },
            pull_request = new { title = "GitHub 接入测试", number = 1, html_url = "https://github.com/notifications" } }
        : new { sourceType = "DINGTALK", msgtype = "text", senderNick = "桌面助手",
            text = new { content = "请确认钉钉测试通知" }, priority = Classify("请确认钉钉测试通知"), actionRequired = true };

    public static Task<IngestResult> SendTestAsync(HubSyncClient hub, string token, bool github, CancellationToken ct = default) =>
        hub.IngestAsync(token, TestPayload(github), github ? "pull_request" : null, ct);
}
