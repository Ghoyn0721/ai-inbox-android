using System.Net.Http.Headers;
using System.Text.Json;
using System.Text.RegularExpressions;

namespace AiInbox.Widget.Core;

public sealed class DiscordBotAdapter(HttpClient? client = null)
{
    public static bool ValidId(string value) => value.All(char.IsAsciiDigit) && ulong.TryParse(value, out var id) && id > 0;

    private async Task<JsonDocument> Get(string path, string botToken, CancellationToken ct)
    {
        using var request = new HttpRequestMessage(HttpMethod.Get, "https://discord.com/api/v10/channels/" + path);
        request.Headers.Authorization = new AuthenticationHeaderValue("Bot", botToken);
        request.Headers.UserAgent.ParseAdd("DiscordBot (https://discord.com/developers, 1.0)");
        using var response = await (client ?? HubSyncClient.Shared).SendAsync(request, ct).ConfigureAwait(false);
        response.EnsureSuccessStatusCode();
        return JsonDocument.Parse(await response.Content.ReadAsStreamAsync(ct).ConfigureAwait(false));
    }

    public async Task<List<SyncMessage>> PollAsync(string botToken, DiscordConfig config, CancellationToken ct = default)
    {
        if (string.IsNullOrWhiteSpace(botToken) || botToken.Any(char.IsWhiteSpace) || botToken.StartsWith("mfa."))
            throw new ArgumentException("仅支持官方 Bot Token");
        var cursors = new Dictionary<string, ulong>(config.LastMessageId);
        List<SyncMessage> result = [];
        foreach (var channel in config.ChannelIds.Distinct())
        {
            if (!ValidId(channel)) throw new ArgumentException("无效的频道 ID");
            cursors.TryGetValue(channel, out var cursor);
            // Bootstrap with the latest ten. Subsequent pages use the snowflake boundary.
            for (int page = 0; page < 10; page++)
            {
                var after = cursor > 0 ? "&after=" + cursor : "";
                using var doc = await Get($"{channel}/messages?limit=10{after}", botToken, ct).ConfigureAwait(false);
                ulong previous = cursor;
                foreach (var item in doc.RootElement.EnumerateArray())
                {
                    var id = ulong.Parse(item.GetProperty("id").GetString()!);
                    if (id <= previous) continue;
                    cursor = Math.Max(cursor, id);
                    var text = item.Text("content") ?? "";
                    var priority = Classify(text, config.Keywords, item.Field("mention_everyone").ValueKind == JsonValueKind.True);
                    var author = item.Field("author");
                    var at = item.Timestamp("timestamp");
                    var guild = item.Text("guild_id") ?? config.GuildIds.GetValueOrDefault(channel);
                    if (guild == null)
                    {
                        using var metadata = await Get(channel, botToken, ct).ConfigureAwait(false);
                        guild = config.GuildIds[channel] = metadata.RootElement.Text("guild_id") ?? "@me";
                    }
                    result.Add(new($"discord:{channel}:{id}", "DISCORD", at, at, guild == "@me" ? "DIRECT" : "GROUP", "#" + channel,
                        Sender: author.Text("global_name") ?? author.Text("username"), Body: text,
                        Summary: text.Length == 0 ? "无文本内容或缺少读取权限" : text, Priority: priority,
                        ActionRequired: priority != "P2", ExternalUrl: $"https://discord.com/channels/{guild}/{channel}/{id}"));
                }
                cursors[channel] = cursor;
                if (previous == 0 || cursor == previous || doc.RootElement.GetArrayLength() < 10) break;
            }
        }
        config.LastMessageId = cursors;
        return result;
    }

    public static string Classify(string text, IEnumerable<string> keywords, bool broadcast = false)
    {
        if (broadcast || Regex.IsMatch(text, @"@(everyone|here)\b")) return "P0";
        return Regex.IsMatch(text, @"<@[!&]?\d+>") ||
            keywords.Any(k => k.Length > 0 && text.Contains(k, StringComparison.OrdinalIgnoreCase)) ? "P1" : "P2";
    }
}
