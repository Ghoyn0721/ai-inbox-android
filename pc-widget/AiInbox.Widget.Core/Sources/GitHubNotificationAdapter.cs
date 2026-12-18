using System.Net;
using System.Net.Http.Headers;
using System.Text.Json;
using System.Text.RegularExpressions;

namespace AiInbox.Widget.Core;

internal static class JsonFields
{
    internal static JsonElement Field(this JsonElement item, string key) =>
        item.ValueKind == JsonValueKind.Object && item.TryGetProperty(key, out var value) ? value : default;
    internal static string? Text(this JsonElement item, string key) => item.Field(key).GetStringOrNull();
    private static string? GetStringOrNull(this JsonElement value) =>
        value.ValueKind == JsonValueKind.String ? value.GetString() : null;
    internal static long Timestamp(this JsonElement item, string key) =>
        item.Field(key).GetDateTimeOffset().ToUnixTimeMilliseconds();
}

public sealed class GitHubNotificationAdapter(HttpClient? client = null)
{
    public async Task<List<SyncMessage>> PollAsync(string pat, GitHubConfig config, CancellationToken ct = default)
    {
        var messages = new List<SyncMessage>();
        string? etag = null;
        DateTimeOffset? modified = null;
        for (int page = 1; ; page++)
        {
            var suffix = page == 1 ? "" : "?page=" + page;
            using var request = new HttpRequestMessage(HttpMethod.Get, "https://api.github.com/notifications" + suffix);
            request.Headers.UserAgent.ParseAdd("AiInbox-PC-Widget");
            request.Headers.Authorization = new AuthenticationHeaderValue("Bearer", pat);
            request.Headers.Accept.ParseAdd("application/vnd.github+json");
            if (page == 1)
            {
                if (config.ETag != null) request.Headers.IfNoneMatch.ParseAdd(config.ETag);
                request.Headers.IfModifiedSince = config.LastModified;
            }
            using var response = await (client ?? HubSyncClient.Shared).SendAsync(request, ct).ConfigureAwait(false);
            if (response.Headers.TryGetValues("X-Poll-Interval", out var values) &&
                int.TryParse(values.FirstOrDefault(), out int seconds))
                config.NextPoll = DateTimeOffset.UtcNow.AddSeconds(Math.Clamp(seconds, 1, 86400));
            if (response.StatusCode == HttpStatusCode.NotModified) return [];
            response.EnsureSuccessStatusCode();
            if (page == 1)
            {
                etag = response.Headers.ETag?.ToString();
                modified = response.Content.Headers.LastModified;
            }
            using var json = JsonDocument.Parse(await response.Content.ReadAsStreamAsync(ct).ConfigureAwait(false));
            messages.AddRange(json.RootElement.EnumerateArray().Select(Parse));
            if (!response.Headers.TryGetValues("Link", out var links) || !links.Any(l => l.Contains("rel=\"next\""))) break;
        }
        config.ETag = etag;
        config.LastModified = modified;
        return messages;
    }

    public static SyncMessage Parse(JsonElement item)
    {
        var subject = item.Field("subject");
        var repo = item.Field("repository").Text("full_name");
        var title = subject.Text("title") ?? "GitHub";
        var reason = item.Text("reason");
        var priority = reason switch
        {
            "security_alert" or "repository_vulnerability_alert" => "P0",
            "ci_activity" when Regex.IsMatch(title, @"\b(fail(ed|ure|ing|ures)?|error|timed out)\b|失败", RegexOptions.IgnoreCase)
                || (subject.Text("conclusion") ?? item.Text("conclusion")) is "failure" or "timed_out" => "P0",
            "mention" or "review_requested" or "assign" or "author" => "P1",
            _ => "P2"
        };
        var updated = item.Timestamp("updated_at");
        var path = repo ?? "notifications";
        if (Uri.TryCreate(subject.Text("url"), UriKind.Absolute, out var uri) &&
            uri.Host == "api.github.com" && uri.AbsolutePath.StartsWith("/repos/", StringComparison.Ordinal))
        {
            var parts = uri.AbsolutePath[7..].Split('/');
            if (parts.Length >= 4)
            {
                parts[2] = parts[2] switch { "pulls" => "pull", "commits" => "commit", _ => parts[2] };
                path = string.Join('/', parts);
                if (parts[2] == "releases") path = string.Join('/', parts.Take(3));
            }
        }
        return new("github:" + item.GetProperty("id").GetString(), "GITHUB", updated, updated,
            ConversationLabel: repo, Body: title, Summary: title, Reason: reason, Priority: priority,
            ActionRequired: priority != "P2", ExternalUrl: "https://github.com/" + path);
    }
}
