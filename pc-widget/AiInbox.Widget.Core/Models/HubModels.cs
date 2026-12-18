namespace AiInbox.Widget.Core;

public record SyncMessage(string SyncId, string SourceType, long ReceivedAtMillis, long UpdatedAtMillis,
    string ChatType = "UNKNOWN", string? ConversationLabel = null, string? GroupName = null,
    string? Sender = null, string? Body = null, string? Priority = null, string? AnalysisStatus = null,
    string? Summary = null, string? Reason = null, bool? ActionRequired = null, string? SuggestedAction = null,
    string? Deadline = null, double? Confidence = null, string? ExternalUrl = null,
    string OriginPlatform = "windows", bool? Deleted = null, long? ServerSeq = null);

public record SyncTodo(string SyncId, string Title, string Priority, long CreatedAtMillis, long UpdatedAtMillis,
    string Status = "OPEN", string? SourceMessageSyncId = null, string? DeadlineText = null,
    long? DeadlineAtMillis = null, long? SnoozedUntilMillis = null, bool? IsManual = null,
    bool? Deleted = null, long? ServerSeq = null);

public record SyncBriefing(string BriefingDate, string Headline, string ContentJson, string PlainText,
    bool FromAi, long CreatedAtMillis, long UpdatedAtMillis, long? ServerSeq = null);
public record SyncRulesBundle(long UpdatedAtMillis, string SettingsJson, long? ServerSeq = null);
public record SyncPushRequest(string DeviceId, SyncMessage[]? Messages = null, SyncTodo[]? Todos = null,
    SyncBriefing[]? Briefings = null, SyncRulesBundle? RulesBundle = null);
public record SyncPullResponse(long ServerSeq, bool HasMore, long ServerTimeMillis,
    SyncMessage[] Messages, SyncTodo[] Todos, SyncBriefing[] Briefings, SyncRulesBundle? RulesBundle = null);
public record AcceptedCounts(int Messages, int Todos, int Briefings, int Rules);
public record PushResult(bool Ok, AcceptedCounts Accepted, long ServerSeq, long ServerTimeMillis);
public record DashboardSnapshot(int UrgentCount, int ImportantCount, int OpenTodoCount,
    SyncBriefing? LatestBriefing, SyncMessage[] RecentImportantMessages, SyncTodo[] ActiveTodos,
    long ServerSeq, long ServerTimeMillis);
public record HealthResult(bool Ok, string Service, int ProtocolVersion, long ServerTimeMillis);
public record HubUser(string Id, string Username);
public record HubDevice(string Id, string Name, string Platform);
public record AccountInfo(HubUser User, HubDevice[] Devices);
public record AuthResult(string Token, HubUser User, HubDevice Device, long ServerTimeMillis)
{
    public override string ToString() => "AuthResult [redacted]";
}
public record WebhookTokenInfo(bool Configured = false, string? MaskedPreview = null,
    string? WebhookToken = null, string? IngestUrl = null)
{
    public override string ToString() => "WebhookTokenInfo [redacted]";
}
public record IngestResult(bool Ok, SyncMessage Message, SyncTodo? Todo, long ServerSeq, long ServerTimeMillis);
public record SourceMeta(string Label, string Foreground, string Background);
