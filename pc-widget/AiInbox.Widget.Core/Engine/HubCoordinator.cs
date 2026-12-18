using System.Net;
using System.Security.Cryptography;
using System.Text;

namespace AiInbox.Widget.Core;

// Instantiate and call on the UI context. All async mutations are serialized, including polling.
public sealed class HubCoordinator : IDisposable
{
    private readonly LocalStateStore root;
    private readonly SecretStore secrets;
    private readonly CancellationTokenSource stop = new();
    private readonly SemaphoreSlim gate = new(1);
    private readonly HttpClient? client;
    private LocalStateStore files;
    private LocalState state;
    private string profile;
    private CancellationToken Ct => stop.Token;
    private string Key(string name) => profile + "." + name;
    private string SessionKey => Key("jwt." + Config.DeviceId);
    public WidgetConfig Config => state.Config;
    public IEnumerable<SyncMessage> Messages => state.Messages.Values.Where(m => m.Deleted != true)
        .OrderByDescending(m => m.ReceivedAtMillis);
    public IEnumerable<SyncTodo> Todos => state.Todos.Values.Where(t => t.Deleted != true)
        .OrderByDescending(t => t.UpdatedAtMillis);
    public SyncBriefing? Today => state.Briefings.GetValueOrDefault(DateTime.Now.ToString("yyyy-MM-dd",
        System.Globalization.CultureInfo.InvariantCulture));
    public HubDevice[] Devices { get; private set; } = [];
    public bool SignedIn => profile != "local";
    public string Status { get; private set; } = "本地";
    public string Note { get; private set; } = "";
    public event Action? Changed;
    public string IngestUrl => new HubSyncClient(Config.ServerUrl).IngestUrl;
    private HubSyncClient Hub => SignedIn
        ? new(Config.ServerUrl, secrets.Get(SessionKey), client) : throw new InvalidOperationException("请先登录");

    public sealed class Profile { public string Id { get; set; } = "local"; }
    public HubCoordinator(string? folder = null, HttpClient? client = null)
    {
        root = new(folder);
        secrets = new(root.Folder);
        this.client = client;
        profile = root.Read<Profile>("active.json").Id;
        if (SignedIn && (profile.Length != 64 || !profile.All(char.IsAsciiHexDigit))) throw new InvalidDataException();
        files = new(Path.Combine(root.Folder, profile));
        state = files.Load();
        if (SignedIn && profile != AccountKey(Config.ServerUrl, Config.UserId)) throw new InvalidDataException();
        Status = SignedIn ? "待同步" : "本地";
    }

    private static string AccountKey(string url, string user) =>
        Convert.ToHexString(SHA256.HashData(Encoding.UTF8.GetBytes(url + "\n" + user)));

    public void Save() => files.Save(state);
    private void Notify() => Changed?.Invoke();

    public async Task RunAsync()
    {
        try
        {
            while (!Ct.IsCancellationRequested)
            {
                await SyncAsync();
                await Task.Delay(TimeSpan.FromSeconds(Math.Clamp(Config.PollIntervalSeconds, 30, 3600)), Ct);
            }
        }
        catch (OperationCanceledException) when (stop.IsCancellationRequested) { }
    }

    public static string Explain(Exception error) => error switch
    {
        HttpRequestException { StatusCode: HttpStatusCode.Unauthorized } => "凭据无效或已过期",
        HttpRequestException { StatusCode: HttpStatusCode.Forbidden } => "授权不足",
        HttpRequestException { StatusCode: HttpStatusCode.Conflict } => "用户名已存在",
        HttpRequestException { StatusCode: HttpStatusCode.TooManyRequests } => "请求过快，请稍后再试",
        HttpRequestException { StatusCode: { } code } => $"请求失败 · HTTP {(int)code}",
        HttpRequestException or OperationCanceledException => "连接失败，请检查网络与地址",
        CryptographicException => "Windows 凭据解密失败",
        IOException or UnauthorizedAccessException => "无法读写本地缓存",
        _ => "操作失败，请检查输入与服务配置"
    };

    private async Task Serialized(Func<Task> work)
    {
        await gate.WaitAsync(Ct);
        try { await work(); }
        finally { gate.Release(); Notify(); }
    }

    public Task SignInAsync(string url, string username, string password, bool register) => Serialized(async () =>
    {
        var server = HubSyncClient.ValidateServer(url);
        var api = new HubSyncClient(server, client: client);
        var health = await api.HealthAsync(Ct);
        if (!health.Ok || health.ProtocolVersion != 1) throw new InvalidDataException();
        var auth = register
            ? await api.RegisterAsync(username.Trim(), password, Environment.MachineName, Ct)
            : await api.LoginAsync(username.Trim(), password, Environment.MachineName, Ct);
        var id = AccountKey(server, auth.User.Id);
        var next = new LocalStateStore(Path.Combine(root.Folder, id));
        var data = next.Load();
        var cfg = data.Config;
        CopyAppearance(Config, cfg);
        cfg.ServerUrl = server;
        cfg.Username = auth.User.Username;
        cfg.UserId = auth.User.Id;
        cfg.DeviceId = auth.Device.Id;
        secrets.Set(id + ".jwt." + cfg.DeviceId, auth.Token);
        next.Save(data);
        root.Write("active.json", new Profile { Id = id });
        profile = id;
        files = next;
        state = data;
        Devices = [];
        await Refresh(false);
    });

    private static void CopyAppearance(WidgetConfig old, WidgetConfig next)
    {
        next.AlwaysOnTop = old.AlwaysOnTop;
        next.PillLeft = old.PillLeft;
        next.PillTop = old.PillTop;
        next.DockEdge = old.DockEdge;
        next.ThemePreset = old.ThemePreset;
        next.DarkMode = old.DarkMode;
        next.Opacity = old.Opacity;
    }

    public Task LogoutAsync() => Serialized(async () =>
    {
        if (!SignedIn) return;
        bool revoked = true;
        try { await Hub.LogoutAsync(Ct); }
        catch (Exception) { revoked = false; }
        secrets.Set(SessionKey, null);
        secrets.Set(Key("webhook"), null);
        Config.Webhook.MaskedPreview = null;
        Save();
        var local = new LocalStateStore(Path.Combine(root.Folder, "local"));
        var data = local.Load();
        CopyAppearance(Config, data.Config);
        data.Config.ServerUrl = Config.ServerUrl;
        data.Config.Username = Config.Username;
        local.Save(data);
        root.Write("active.json", new Profile());
        profile = "local";
        files = local;
        state = data;
        Devices = [];
        Status = "本地";
        Note = revoked ? "已退出登录" : "已在本机退出，服务器会话未确认撤销";
    });

    public Task SyncAsync() => Serialized(() => Refresh(true));

    private async Task Refresh(bool sources)
    {
        var notes = new List<string>();
        Status = "同步中";
        Notify();
        try
        {
            if (sources)
            {
                foreach (var source in new[] { "GitHub", "Discord" })
                {
                    try { await Poll(source); }
                    catch (Exception e) { notes.Add(source + " · " + Explain(e)); }
                }
            }
            if (SignedIn)
            {
                var api = Hub;
                await Exchange(api);
                Devices = (await api.MeAsync(Ct)).Devices;
                Status = "在线";
                notes.Add("上次同步 " + DateTime.Now.ToString("HH:mm:ss"));
            }
            else Status = "本地";
        }
        catch (Exception e)
        {
            Status = "离线";
            notes.Add(Explain(e));
        }
        Note = string.Join("  ·  ", notes);
    }

    private async Task Exchange(HubSyncClient api)
    {
        await Pull(api);
        bool sent = false;
        while (state.PendingMessages.Count + state.PendingTodos.Count > 0)
        {
            var messages = state.PendingMessages.Take(30).Select(id => state.Messages[id]).ToArray();
            var todos = state.PendingTodos.Take(30).Select(id => state.Todos[id]).ToArray();
            var result = await api.PushAsync(new(Config.DeviceId, messages, todos), Ct);
            if (!result.Ok) throw new InvalidDataException();
            foreach (var m in messages) state.PendingMessages.Remove(m.SyncId);
            foreach (var t in todos) state.PendingTodos.Remove(t.SyncId);
            sent = true;
            Save();
        }
        if (sent) await Pull(api);
    }

    private async Task Pull(HubSyncClient api)
    {
        while (true)
        {
            var page = await api.PullAsync(Config.LastSyncSeq, ct: Ct);
            if (page.HasMore && page.ServerSeq <= Config.LastSyncSeq) throw new InvalidDataException();
            foreach (var m in page.Messages)
            {
                if (state.Messages.TryGetValue(m.SyncId, out var old) && old.UpdatedAtMillis > m.UpdatedAtMillis) continue;
                state.Messages[m.SyncId] = m;
                state.PendingMessages.Remove(m.SyncId);
            }
            foreach (var t in page.Todos)
            {
                if (state.Todos.TryGetValue(t.SyncId, out var old) && old.UpdatedAtMillis > t.UpdatedAtMillis) continue;
                state.Todos[t.SyncId] = t;
                state.PendingTodos.Remove(t.SyncId);
            }
            foreach (var b in page.Briefings) state.Briefings[b.BriefingDate] = b;
            // Dashboard and push sequences may skip other devices' writes.
            if (Config.LastSyncSeq != page.ServerSeq)
            {
                Config.LastSyncSeq = page.ServerSeq;
                Save();
            }
            if (!page.HasMore) return;
        }
    }

    public Task AddTodoAsync(string title, string priority, string? deadline = null, string? messageId = null)
        => Serialized(async () =>
    {
        title = string.Concat(title.Select(c => char.IsControl(c) ? ' ' : c)).Trim();
        if (title.Length == 0 || title.Length > 4096) throw new ArgumentException();
        var now = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
        long? due = DateTimeOffset.TryParse(deadline, out var date) && date >= DateTimeOffset.UnixEpoch
            ? date.ToUnixTimeMilliseconds() : null;
        await Commit(new(Guid.NewGuid().ToString(), title, priority, now, now, SourceMessageSyncId: messageId,
            DeadlineText: string.IsNullOrWhiteSpace(deadline) ? null : deadline, DeadlineAtMillis: due, IsManual: messageId == null));
    });

    public Task SetStatusAsync(string id, string status) => Serialized(async () =>
    {
        if (status is not ("OPEN" or "SNOOZED" or "DONE")) throw new ArgumentException();
        var old = state.Todos[id];
        if (old.Deleted == true) return;
        var now = DateTimeOffset.UtcNow.ToUnixTimeMilliseconds();
        await Commit(old with { Status = status, UpdatedAtMillis = Math.Max(now, old.UpdatedAtMillis + 1),
            SnoozedUntilMillis = status == "SNOOZED" ? now + 3600000 : null });
    });

    private async Task Commit(SyncTodo todo)
    {
        state.Todos[todo.SyncId] = todo;
        if (SignedIn) state.PendingTodos.Add(todo.SyncId);
        Save();
        Notify();
        if (SignedIn) await Refresh(false);
    }

    public Task ConfigureAsync(string source, bool enabled, string token, string[]? channels = null,
        string[]? keywords = null) => Serialized(async () =>
    {
        if (source is not ("GitHub" or "Discord")) throw new ArgumentException();
        if (source == "Discord" && enabled && (channels is not { Length: > 0 } || !channels.All(DiscordBotAdapter.ValidId)))
            throw new ArgumentException();
        if (token.Length > 0 || !enabled)
        {
            secrets.Set(Key(source), enabled ? token : null);
            if (source == "GitHub") Config.GitHub = new();
            else Config.Discord.LastMessageId.Clear();
        }
        if (enabled && string.IsNullOrEmpty(secrets.Get(Key(source)))) throw new ArgumentException();
        if (source == "GitHub") Config.GitHub.Enabled = enabled;
        else
        {
            Config.Discord.Enabled = enabled;
            Config.Discord.ChannelIds = channels ?? [];
            if (keywords != null) Config.Discord.Keywords = keywords;
        }
        Save();
        await Poll(source);
        if (SignedIn) await Refresh(false);
    });

    private async Task Poll(string source)
    {
        List<SyncMessage> updates;
        // Keep cursors private to the poll until its messages can be saved on the same context.
        // An appearance change during a network await must not persist an advanced cursor alone.
        if (source == "GitHub" && Config.GitHub.Enabled && !(Config.GitHub.NextPoll > DateTimeOffset.UtcNow))
        {
            var github = new GitHubConfig { Enabled = true, ETag = Config.GitHub.ETag, LastModified = Config.GitHub.LastModified };
            updates = await new GitHubNotificationAdapter(client).PollAsync(secrets.Get(Key(source))!, github, Ct);
            Config.GitHub = github;
        }
        else if (source == "Discord" && Config.Discord.Enabled)
        {
            var previous = Config.Discord;
            var discord = new DiscordConfig
            {
                Enabled = true, ChannelIds = previous.ChannelIds, Keywords = previous.Keywords,
                LastMessageId = previous.LastMessageId, GuildIds = new(previous.GuildIds)
            };
            updates = await new DiscordBotAdapter(client).PollAsync(secrets.Get(Key(source))!, discord, Ct);
            Config.Discord = discord;
        }
        else return;
        foreach (var item in updates)
        {
            if (state.Messages.TryGetValue(item.SyncId, out var old) && old.UpdatedAtMillis >= item.UpdatedAtMillis) continue;
            state.Messages[item.SyncId] = item;
            if (SignedIn) state.PendingMessages.Add(item.SyncId);
        }
        Save();
    }

    public string? WebhookToken => SignedIn ? secrets.Get(Key("webhook")) : null;
    public Task RotateAsync() => Serialized(async () =>
    {
        var info = await Hub.RotateWebhookAsync(Ct);
        secrets.Set(Key("webhook"), info.WebhookToken);
        Config.Webhook.MaskedPreview = info.MaskedPreview;
        Save();
    });

    public Task TestWebhookAsync(bool github) => Serialized(async () =>
    {
        await DingTalkWebhookHelper.SendTestAsync(Hub, WebhookToken ?? throw new InvalidOperationException(), github, Ct);
        Config.Webhook.TestSource = github ? "GITHUB" : "DINGTALK";
        await Refresh(false);
    });

    public void Dispose() => stop.Cancel();
}
