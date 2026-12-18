using System.Net;
using System.Net.Http.Headers;
using System.Net.Http.Json;

namespace AiInbox.Widget.Core;

public sealed class HubSyncClient
{
    internal static readonly HttpClient Shared = new(new HttpClientHandler
        { AllowAutoRedirect = false, UseCookies = false }) { Timeout = TimeSpan.FromSeconds(18) };
    private readonly HttpClient http;
    private readonly string api;
    private readonly string? jwt;
    public string IngestUrl => api + "ingest/webhook";

    public HubSyncClient(string serverUrl, string? token = null, HttpClient? client = null)
    {
        api = ValidateServer(serverUrl) + "/api/v1/";
        jwt = token;
        http = client ?? Shared;
    }

    public static string ValidateServer(string value)
    {
        if (!Uri.TryCreate(value.Trim(), UriKind.Absolute, out var uri) || uri.UserInfo != "" ||
            uri.Query != "" || uri.Fragment != "" || uri.AbsolutePath != "/" ||
            !(uri.Scheme == "https" || uri.Scheme == "http" && IsLocal(uri.Host)))
            throw new ArgumentException("请填写服务器根地址，公网必须使用 HTTPS");
        return uri.GetLeftPart(UriPartial.Authority);
    }

    private static bool IsLocal(string host)
    {
        if (host == "localhost") return true;
        return IPAddress.TryParse(host, out var ip) && ip.GetAddressBytes() is
            [127, 0, 0, 1] or [10, _, _, _] or [172, >= 16 and <= 31, _, _] or [192, 168, _, _];
    }

    private async Task<T> Send<T>(string route, object? body = null, bool auth = true,
        string? webhook = null, string? githubEvent = null, CancellationToken ct = default)
    {
        using var request = new HttpRequestMessage(body == null ? HttpMethod.Get : HttpMethod.Post, api + route);
        if (body != null) request.Content = JsonContent.Create(body, options: LocalStateStore.Json);
        if (auth) request.Headers.Authorization = new AuthenticationHeaderValue("Bearer",
            jwt ?? throw new InvalidOperationException("请先登录"));
        if (webhook != null) request.Headers.Add("X-Webhook-Token", webhook);
        if (githubEvent != null) request.Headers.Add("X-GitHub-Event", githubEvent);
        using var response = await http.SendAsync(request, ct).ConfigureAwait(false);
        response.EnsureSuccessStatusCode();
        return await response.Content.ReadFromJsonAsync<T>(LocalStateStore.Json, ct).ConfigureAwait(false)
            ?? throw new InvalidDataException();
    }

    public Task<HealthResult> HealthAsync(CancellationToken ct = default) =>
        Send<HealthResult>("health", auth: false, ct: ct);
    public Task<AuthResult> RegisterAsync(string username, string password, string deviceName, CancellationToken ct = default) =>
        Send<AuthResult>("auth/register", new { username, password, deviceName, platform = "windows" }, false, ct: ct);
    public Task<AuthResult> LoginAsync(string username, string password, string deviceName, CancellationToken ct = default) =>
        Send<AuthResult>("auth/login", new { username, password, deviceName, platform = "windows" }, false, ct: ct);
    public Task<AccountInfo> MeAsync(CancellationToken ct = default) => Send<AccountInfo>("auth/me", ct: ct);
    public Task LogoutAsync(CancellationToken ct = default) => Send<object>("auth/logout", new { }, ct: ct);
    public Task<PushResult> PushAsync(SyncPushRequest push, CancellationToken ct = default) =>
        Send<PushResult>("sync/push", push, ct: ct);
    public Task<SyncPullResponse> PullAsync(long sinceSeq, int limit = 200, CancellationToken ct = default) =>
        Send<SyncPullResponse>($"sync/pull?sinceSeq={sinceSeq}&limit={limit}", ct: ct);
    public Task<DashboardSnapshot> DashboardAsync(CancellationToken ct = default) =>
        Send<DashboardSnapshot>("dashboard", ct: ct);
    public Task<WebhookTokenInfo> WebhookInfoAsync(CancellationToken ct = default) =>
        Send<WebhookTokenInfo>("webhooks/token", ct: ct);
    public Task<WebhookTokenInfo> RotateWebhookAsync(CancellationToken ct = default) =>
        Send<WebhookTokenInfo>("webhooks/token", new { }, ct: ct);
    public Task<IngestResult> IngestAsync(string token, object payload, string? githubEvent = null, CancellationToken ct = default) =>
        Send<IngestResult>("ingest/webhook", payload, false, token, githubEvent, ct);
}
