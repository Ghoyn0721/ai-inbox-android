namespace AiInbox.Widget.Core;

public sealed class WidgetConfig
{
    public string ServerUrl { get; set; } = "http://127.0.0.1:8787";
    public string Username { get; set; } = "";
    public string UserId { get; set; } = "";
    public string DeviceId { get; set; } = "";
    public long LastSyncSeq { get; set; }
    public string ThemePreset { get; set; } = "SLATE";
    public string DarkMode { get; set; } = "LIGHT";
    public bool AlwaysOnTop { get; set; } = true;
    public string DockEdge { get; set; } = "";
    public double? PillLeft { get; set; }
    public double? PillTop { get; set; }
    public double Opacity { get; set; } = 1;
    public int PollIntervalSeconds { get; set; } = 90;
    public GitHubConfig GitHub { get; set; } = new();
    public DiscordConfig Discord { get; set; } = new();
    public WebhookConfig Webhook { get; set; } = new();
}

public sealed class GitHubConfig
{
    public bool Enabled { get; set; }
    public string? ETag { get; set; }
    public DateTimeOffset? LastModified { get; set; }
    public DateTimeOffset? NextPoll { get; set; }
}

public sealed class DiscordConfig
{
    public bool Enabled { get; set; }
    public string[] ChannelIds { get; set; } = [];
    public string[] Keywords { get; set; } = ["紧急", "urgent", "截止", "请确认"];
    public Dictionary<string, ulong> LastMessageId { get; set; } = new();
    public Dictionary<string, string> GuildIds { get; set; } = new();
}

public sealed class WebhookConfig
{
    public string? MaskedPreview { get; set; }
    public string TestSource { get; set; } = "DINGTALK";
}
