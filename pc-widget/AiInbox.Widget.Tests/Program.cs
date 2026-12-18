using AiInbox.Widget.Core;
using System.Diagnostics;
using System.Net;
using System.Net.Http.Headers;
using System.Net.Http.Json;
using System.Net.Sockets;
using System.Text;
using System.Text.Json;
using System.Text.RegularExpressions;

var tests = new List<(string Name, Func<Task> Run)>
{
    ("HTTPS policy", Policy),
    ("HttpListener v1 routes and wire format", Routes),
    ("GitHub parsing, priorities, validators and 304", GitHub),
    ("Discord Bot authorization, cursors and priorities", Discord),
    ("Webhook payloads and classification", Webhooks),
    ("Six palettes in light and dark", Themes),
    ("Atomic cache, local todo lifecycle and restart", Storage)
};
if (OperatingSystem.IsWindows())
{
    tests.Add(("Windows DPAPI encrypted file round trip", Secrets));
    tests.Add(("Connector secrets, cached messages and cursor restart", Connectors));
    tests.Add(("Coordinator pagination, offline queue and account isolation", Queue));
    if (args.Contains("--live")) tests.Add(("Node in-memory server with simulated Android peer", Live));
}
else Console.WriteLine("SKIP Windows DPAPI and account tests");
int failed = 0;
foreach (var test in tests)
{
    try { await test.Run(); Console.WriteLine("PASS " + test.Name); }
    catch (Exception ex)
    {
        failed++;
        Console.Error.WriteLine($"FAIL {test.Name} · {ex.GetType().Name} {ex.StackTrace}");
    }
}
Console.WriteLine($"{tests.Count - failed}/{tests.Count} passed");
return failed == 0 ? 0 : 1;

static void Check(bool result)
{
    if (!result) throw new Exception("Assertion failed");
}

static Task Policy()
{
    foreach (var host in new[] { "localhost", "127.0.0.1", "10.0.0.1", "192.168.0.5", "172.16.1.1", "172.31.255.254" })
        Check(new HubSyncClient($"http://{host}:8787/").IngestUrl == $"http://{host}:8787/api/v1/ingest/webhook");
    Check(new HubSyncClient("https://hub.example").IngestUrl.StartsWith("https://hub.example/"));
    foreach (var bad in new[] { "http://8.8.8.8", "http://localhost.example", "http://172.32.0.1",
        "http://172.15.2.1", "http://169.254.2.1", "ftp://localhost", "https://user@hub.example",
        "http://127.0.0.1@public.example", "https://hub.example/?token=invalid", "http://192.169.1.1" })
    {
        try { _ = new HubSyncClient(bad); throw new Exception(); } catch (ArgumentException) { }
    }
    return Task.CompletedTask;
}

static async Task Routes()
{
    using var listener = new HttpListener();
    using var port = new TcpListener(IPAddress.Loopback, 0);
    port.Start();
    var url = $"http://localhost:{((IPEndPoint)port.LocalEndpoint).Port}";
    port.Stop();
    listener.Prefixes.Add(url + "/");
    listener.Start();
    var fixture = Guid.NewGuid().ToString("N");
    var secret = Guid.NewGuid().ToString("N");
    var token = Guid.NewGuid().ToString("N");
    var user = new HubUser("1", "test");
    var device = new HubDevice("2", "desktop", "windows");
    var message = new SyncMessage("3", "WECHAT", 123, 123, OriginPlatform: "android", Priority: "P0");
    var todo = new SyncTodo("4", "todo", "P1", 123, 123);
    var briefing = new SyncBriefing("2026-12-18", "hello", "{}", "", false, 123, 123);
    var routes = new (string Route, object Result)[]
    {
        ("GET health", new HealthResult(true, "ai-inbox-sync", 1, 1)),
        ("POST auth/register", new AuthResult(fixture, user, device, 1)),
        ("POST auth/login", new AuthResult(fixture, user, device, 1)),
        ("GET auth/me", new AccountInfo(user, [device])),
        ("POST sync/push", new PushResult(true, new(1,1,1,0), 5, 1)),
        ("GET sync/pull?sinceSeq=2&limit=200", new SyncPullResponse(5, false, 1, [message], [todo], [briefing])),
        ("GET dashboard", new DashboardSnapshot(1,0,1,briefing,[message],[todo],5,1)),
        ("GET webhooks/token", new { configured = false }),
        ("POST webhooks/token", new { webhookToken = token, maskedPreview = "…", ingestUrl = url }),
        ("POST ingest/webhook", new IngestResult(true, message, todo, 6, 1)),
        ("POST auth/logout", new { ok = true })
    };
    async Task Serve()
    {
        foreach (var (route, result) in routes)
        {
            var ctx = await listener.GetContextAsync().WaitAsync(TimeSpan.FromSeconds(8));
            using var response = ctx.Response;
            var req = ctx.Request;
            Check(req.HttpMethod + " " + req.RawUrl == route.Replace(" ", " /api/v1/"));
            var anon = route is "GET health" or "POST auth/register" or "POST auth/login" or "POST ingest/webhook";
            Check(req.Headers["Authorization"] == (anon ? null : "Bearer " + fixture));
            if (req.HttpMethod == "POST")
            {
                using var doc = await JsonDocument.ParseAsync(req.InputStream);
                var json = doc.RootElement;
                if (route is "POST auth/register" or "POST auth/login")
                {
                    Check(json.GetProperty("username").GetString() == "test" && json.GetProperty("password").GetString() == secret);
                    Check(json.GetProperty("platform").GetString() == "windows" && json.GetProperty("deviceName").GetString() == "desktop");
                }
                if (route == "POST sync/push")
                {
                    Check(json.GetProperty("deviceId").GetString() == "2");
                    Check(json.GetProperty("messages")[0].GetProperty("sourceType").GetString() == "WECHAT");
                    Check(json.GetProperty("briefings")[0].GetProperty("contentJson").GetString() == "{}");
                    Check(json.GetProperty("todos")[0].GetProperty("status").GetString() == "OPEN");
                }
                if (route == "POST ingest/webhook")
                    Check(req.Headers["X-Webhook-Token"] == token && req.Headers["X-GitHub-Event"] == "pull_request");
            }
            response.StatusCode = route == "POST auth/register" ? 201 : 200;
            response.ContentType = "application/json";
            var bytes = JsonSerializer.SerializeToUtf8Bytes(result, new JsonSerializerOptions(JsonSerializerDefaults.Web));
            response.ContentLength64 = bytes.Length;
            await response.OutputStream.WriteAsync(bytes);
        }
    }
    var server = Serve();
    using var client = new HttpClient(new HttpClientHandler { UseProxy = false }) { Timeout = TimeSpan.FromSeconds(5) };
    var hub = new HubSyncClient(url, fixture, client);
    Check((await hub.HealthAsync()).ProtocolVersion == 1);
    Check((await hub.RegisterAsync("test", secret, "desktop")).User == user);
    Check((await hub.LoginAsync("test", secret, "desktop")).Token == fixture);
    Check((await hub.MeAsync()).Devices.Single() == device);
    Check((await hub.PushAsync(new("2", [message], [todo], [briefing]))).Accepted.Messages == 1);
    var page = await hub.PullAsync(2);
    Check(page.ServerSeq == 5 && page.Messages.Single() == message && page.Todos.Single() == todo);
    Check((await hub.DashboardAsync()).LatestBriefing == briefing);
    Check(!(await hub.WebhookInfoAsync()).Configured);
    Check((await hub.RotateWebhookAsync()).WebhookToken == token);
    Check((await DingTalkWebhookHelper.SendTestAsync(hub, token, true)).Ok);
    await hub.LogoutAsync();
    await server;
}

static async Task GitHub()
{
    string[] reasons = ["review_requested", "mention", "security_alert", "subscribed", "ci_activity", "ci_activity", "author", "assign"];
    var data = reasons.Select((reason, n) => new
    {
        id = n.ToString(), reason, updated_at = "2026-12-18T01:02:03Z", repository = new { full_name = "a/b" },
        subject = new { title = n == 4 ? "Build failed" : "OK", url = "https://api.github.com/repos/a/b/" + (n == 0 ? "pulls/7" : "issues/8") }
    }).ToArray();
    int calls = 0;
    using var client = new HttpClient(new Fake(req =>
    {
        Check(req.Method == HttpMethod.Get && req.RequestUri!.AbsoluteUri == "https://api.github.com/notifications");
        Check(req.Headers.Authorization?.ToString() == "Bearer fake" && req.Headers.UserAgent.ToString() == "AiInbox-PC-Widget");
        if (calls++ == 0)
        {
            var res = Reply(data);
            res.Headers.ETag = new EntityTagHeaderValue("\"rev\"");
            res.Content.Headers.LastModified = DateTimeOffset.UnixEpoch;
            return res;
        }
        Check(req.Headers.IfNoneMatch.Single().Tag == "\"rev\"" && req.Headers.IfModifiedSince == DateTimeOffset.UnixEpoch);
        return new(HttpStatusCode.NotModified);
    }));
    var adapter = new GitHubNotificationAdapter(client);
    GitHubConfig config = new();
    var messages = await adapter.PollAsync("fake", config);
    Check(messages.Select(m => m.Priority).SequenceEqual(["P1","P1","P0","P2","P0","P2","P1","P1"]));
    Check(messages.All(m => m.SourceType == "GITHUB" && m.ActionRequired == (m.Priority != "P2")));
    Check(messages[0].ExternalUrl == "https://github.com/a/b/pull/7" && messages[1].ExternalUrl == "https://github.com/a/b/issues/8");
    Check((await adapter.PollAsync("fake", config)).Count == 0 && calls == 2);
}

static async Task Discord()
{
    int calls = 0;
    using var client = new HttpClient(new Fake(req =>
    {
        Check(req.Headers.Authorization?.ToString() == "Bot fake");
        if (req.RequestUri!.AbsoluteUri == "https://discord.com/api/v10/channels/34")
            return Reply(new { guild_id = "8" });
        var channel = calls % 2 == 0 ? "12" : "34";
        var suffix = calls++ >= 2 ? "&after=104" : "";
        Check(req.RequestUri!.AbsoluteUri == $"https://discord.com/api/v10/channels/{channel}/messages?limit=10{suffix}");
        return Reply(new[] { "@everyone", "@here", "URGENT!", "<@123>", "ok" }.Select((content, n) =>
            new { id = (104 - n).ToString(), content, author = new { username = "person" }, guild_id = channel == "12" ? "9" : null, timestamp = "2026-12-18T01:02:03Z" }).ToArray());
    }));
    var adapter = new DiscordBotAdapter(client);
    DiscordConfig config = new() { ChannelIds = ["12","34"] };
    var messages = await adapter.PollAsync("fake", config);
    Check(messages.Count == 10 && messages.Take(5).Select(m => m.Priority).SequenceEqual(["P0","P0","P1","P1","P2"]));
    Check(messages.All(m => m.SourceType == "DISCORD") && messages[0].ExternalUrl == "https://discord.com/channels/9/12/104");
    Check(messages[5].ExternalUrl == "https://discord.com/channels/8/34/104");
    Check(config.LastMessageId.Count == 2 && config.LastMessageId.Values.All(x => x == 104));
    Check((await adapter.PollAsync("fake", config)).Count == 0);
    try { await adapter.PollAsync("Bearer invalid", config); throw new Exception(); } catch (ArgumentException) { }
    Check(calls == 4);
}

static Task Webhooks()
{
    var ding = JsonSerializer.SerializeToElement(DingTalkWebhookHelper.TestPayload(false));
    Check(ding.GetProperty("msgtype").GetString() == "text" && ding.GetProperty("text").GetProperty("content").GetString()!.Contains("钉钉"));
    Check(JsonSerializer.SerializeToElement(DingTalkWebhookHelper.TestPayload(true)).GetProperty("action").GetString() == "review_requested");
    Check(DingTalkWebhookHelper.Classify("紧急") == "P0" && DingTalkWebhookHelper.Classify("请审批") == "P1" &&
        DingTalkWebhookHelper.Classify("谢谢") == "P2");
    return Task.CompletedTask;
}

static Task Themes()
{
    Check(WidgetTheme.Presets.Length == 6);
    foreach (bool dark in new[] { true, false })
    {
        var themes = WidgetTheme.Presets.Select(p => new WidgetTheme(p, dark)).ToArray();
        Check(themes.Select(t => t.Colors["Primary"]).Distinct().Count() == 6);
        foreach (var t in themes)
        {
            Check(t.Colors.Values.All(c => Regex.IsMatch(c, "^#[0-9A-F]{6}$")));
            Check(t.Colors["Canvas"] == (dark ? "#0E1115" : "#F7F8FA"));
            Check(t.Priority("P0").Foreground != t.Priority("P1").Foreground);
            foreach (var type in "WECHAT WECOM QQ DINGTALK DISCORD GITHUB QQ_MAIL GMAIL FEISHU SLACK".Split())
                Check(t.Source(type).Background.Length == 9 && t.Source(type).Foreground.Length == 7);
        }
    }
    return Task.CompletedTask;
}

static async Task Storage()
{
    using var folder = new Sandbox();
    using (var hub = new HubCoordinator(folder.Path))
    {
        await hub.AddTodoAsync("复习", "P1", "2027-01-01 12:00");
        var todo = hub.Todos.Single();
        Check(todo.DeadlineAtMillis > 0);
        await hub.SetStatusAsync(todo.SyncId, "SNOOZED");
        Check(hub.Todos.Single().SnoozedUntilMillis > DateTimeOffset.UtcNow.AddMinutes(59).ToUnixTimeMilliseconds());
        await hub.SetStatusAsync(todo.SyncId, "DONE");
        Check(hub.Todos.Single().Status == "DONE");
        await hub.SetStatusAsync(todo.SyncId, "OPEN");
    }
    using var restored = new HubCoordinator(folder.Path);
    Check(restored.Todos.Single() is { Status: "OPEN", SnoozedUntilMillis: null });
    Check(!Directory.EnumerateFiles(folder.Path, "*.tmp", SearchOption.AllDirectories).Any());
}

static Task Secrets()
{
    using var folder = new Sandbox();
    var store = new SecretStore(folder.Path);
    var secret = Guid.NewGuid().ToString("N");
    store.Set("key", secret);
    var file = File.ReadAllText(Path.Combine(folder.Path, "secrets.json"));
    Check(!file.Contains(secret) && !file.Contains(Convert.ToBase64String(Encoding.UTF8.GetBytes(secret))));
    Check(new SecretStore(folder.Path).Get("key") == secret);
    store.Set("key", null);
    Check(store.Get("key") == null);
    return Task.CompletedTask;
}

static HttpResponseMessage Reply(object obj) => new(HttpStatusCode.OK) { Content = JsonContent.Create(obj) };

static async Task Connectors()
{
    using var folder = new Sandbox();
    string pat = Guid.NewGuid().ToString("N"), bot = Guid.NewGuid().ToString("N");
    int github = 0, discord = 0;
    using var client = new HttpClient(new Fake(req =>
    {
        if (req.RequestUri!.Host == "api.github.com")
        {
            Check(req.Headers.Authorization?.ToString() == "Bearer " + pat);
            if (++github == 2)
            {
                Check(req.Headers.IfNoneMatch.Single().Tag == "\"1\"");
                return new(HttpStatusCode.NotModified);
            }
            var response = Reply(new[] { new { id="12", reason="mention", updated_at="2026-12-18T00:00:00Z" } });
            response.Headers.ETag = new("\"1\"");
            return response;
        }
        Check(req.RequestUri.Host == "discord.com" && req.Headers.Authorization?.ToString() == "Bot " + bot);
        if (++discord == 2) Check(req.RequestUri.Query == "?limit=10&after=7");
        return Reply(new[] { new { id="7", guild_id="20", content="hello", timestamp="2026-12-18T00:00:00Z" } });
    }));
    using (var hub = new HubCoordinator(folder.Path, client))
    {
        await hub.ConfigureAsync("GitHub", true, pat);
        await hub.ConfigureAsync("Discord", true, bot, ["10"]);
    }
    using var next = new HubCoordinator(folder.Path, client);
    await next.SyncAsync();
    Check(next.Messages.Count() == 2 && github == 2 && discord == 2 && next.Note.Length == 0);
    foreach (var file in Directory.EnumerateFiles(folder.Path, "*.json", SearchOption.AllDirectories))
    {
        var contents = File.ReadAllText(file);
        Check(!contents.Contains(pat) && !contents.Contains(bot));
    }
    await next.ConfigureAsync("GitHub", false, "");
    await next.ConfigureAsync("Discord", false, "");
    Check(File.ReadAllText(Path.Combine(folder.Path, "secrets.json")) == "{}");
}

static async Task Queue()
{
    using var folder = new Sandbox();
    var user = new HubUser("u","name");
    var device = new HubDevice("d","desktop","windows");
    string jwt = Guid.NewGuid().ToString(), password = Guid.NewGuid().ToString();
    bool offline = false;
    int pushes = 0;
    var msg = new SyncMessage("m","QQ",1,1, OriginPlatform:"android");
    using var client = new HttpClient(new Fake(req =>
    {
        if (offline) throw new HttpRequestException();
        switch (req.RequestUri!.PathAndQuery.Split("/api/v1/")[1])
        {
            case "health": return Reply(new HealthResult(true,"ai-inbox-sync",1,1));
            case "auth/login": return Reply(new AuthResult(jwt,user,device,1));
            case "auth/me": return Reply(new AccountInfo(user,[device]));
            case "auth/logout": return Reply(new { ok = true });
            case "sync/pull?sinceSeq=0&limit=200": return Reply(new SyncPullResponse(3,true,1,[msg],[],[]));
            case "sync/pull?sinceSeq=3&limit=200": return Reply(new SyncPullResponse(4,false,1,[msg with { UpdatedAtMillis=2,Deleted=true }],[],[]));
            case "sync/pull?sinceSeq=4&limit=200": return Reply(new SyncPullResponse(4,false,1,[],[],[]));
            case "sync/push": pushes++; return Reply(new PushResult(true,new(0,1,0,0),99,1));
            default: throw new Exception();
        }
    }));
    using (var hub = new HubCoordinator(folder.Path, client))
    {
        await hub.SignInAsync("http://localhost", "name", password, false);
        Check(hub.Config.LastSyncSeq == 4 && !hub.Messages.Any() && hub.Status == "在线");
        offline = true;
        await hub.AddTodoAsync("queued","P0");
        Check(hub.Status == "离线");
    }
    offline = false;
    using var restored = new HubCoordinator(folder.Path, client);
    await restored.SyncAsync();
    await restored.SyncAsync();
    Check(restored.Status == "在线" && pushes == 1 && restored.Config.LastSyncSeq == 4);
    foreach (var file in Directory.EnumerateFiles(folder.Path,"*.json",SearchOption.AllDirectories))
        Check(!File.ReadAllText(file).Contains(jwt) && !File.ReadAllText(file).Contains(password));
    await restored.LogoutAsync();
    Check(!restored.Todos.Any() && !restored.SignedIn);
}

static async Task Live()
{
    using var folder = new Sandbox();
    var script = Path.GetFullPath(Path.Combine(AppContext.BaseDirectory, "../../../../../sync-server/src/server.mjs"));
    var start = new ProcessStartInfo("node") { UseShellExecute = false, CreateNoWindow = true, RedirectStandardOutput = true };
    start.ArgumentList.Add(script);
    start.Environment["HOST"] = "127.0.0.1";
    start.Environment["PORT"] = "0";
    start.Environment["DB_PATH"] = ":memory:";
    start.Environment["JWT_SECRET"] = Convert.ToHexString(System.Security.Cryptography.RandomNumberGenerator.GetBytes(32));
    using var node = Process.Start(start)!;
    try
    {
        var timeout = new CancellationTokenSource(TimeSpan.FromSeconds(12));
        string? line;
        do { line = await node.StandardOutput.ReadLineAsync(timeout.Token) ?? throw new Exception(); }
        while (!line.Contains("http://127.0.0.1:"));
        var url = line[line.IndexOf("http",StringComparison.Ordinal)..];
        using var hub = new HubCoordinator(folder.Path);
        var password = Guid.NewGuid().ToString();
        await hub.SignInAsync(url, "inbox", password, true);
        Check(hub.Status == "在线");
        using var peer = new HttpClient();
        using var login = await peer.PostAsJsonAsync(url + "/api/v1/auth/login", new { username = "inbox", password, deviceName = "phone", platform = "android" });
        var phone = (await login.Content.ReadFromJsonAsync<AuthResult>())!;
        var api = new HubSyncClient(url, phone.Token);
        var message = new SyncMessage("android-id", "WECHAT", 10, 10, Priority:"P0", OriginPlatform:"android");
        string date = DateTime.Now.ToString("yyyy-MM-dd",System.Globalization.CultureInfo.InvariantCulture);
        await api.PushAsync(new(phone.Device.Id, [message], Briefings:[new(date,"today","{}","brief",false,10,10)]));
        await hub.SyncAsync();
        Check(hub.Messages.Single().SyncId == "android-id" && hub.Today?.Headline == "today" && hub.Devices.Length == 2);
        await hub.AddTodoAsync("assignment","P1",messageId:message.SyncId);
        var todo = (await api.PullAsync(0)).Todos.Single();
        await hub.SetStatusAsync(todo.SyncId, "DONE");
        var done = (await api.PullAsync(0)).Todos.Single();
        Check(done.Status == "DONE");
        await api.PushAsync(new(phone.Device.Id, Todos:[done with { Status="OPEN", UpdatedAtMillis=done.UpdatedAtMillis+2 }]));
        await hub.SyncAsync();
        Check(hub.Todos.Single().Status == "OPEN");
        await hub.RotateAsync();
        await hub.TestWebhookAsync(false);
        await hub.TestWebhookAsync(true);
        Check(hub.Messages.Select(m => m.SourceType).Order().SequenceEqual(["DINGTALK","GITHUB","WECHAT"]));
        Check((await api.DashboardAsync()).OpenTodoCount == 3);
        await hub.LogoutAsync();
        await api.LogoutAsync();
    }
    finally { if (!node.HasExited) node.Kill(); await node.WaitForExitAsync(); }
}

sealed class Fake(Func<HttpRequestMessage, HttpResponseMessage> reply) : HttpMessageHandler
{
    protected override Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken cancellationToken) =>
        Task.FromResult(reply(request));
}

sealed class Sandbox : IDisposable
{
    public string Path { get; } = Directory.CreateDirectory(System.IO.Path.Combine(AppContext.BaseDirectory, "widget-" + Guid.NewGuid().ToString("N"))).FullName;
    public void Dispose() => Directory.Delete(Path, true);
}
