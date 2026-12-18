using System.Text.Json;
using System.Text.Json.Serialization;

namespace AiInbox.Widget.Core;

public sealed class LocalState
{
    public WidgetConfig Config { get; set; } = new();
    public Dictionary<string, SyncMessage> Messages { get; set; } = new();
    public Dictionary<string, SyncTodo> Todos { get; set; } = new();
    public Dictionary<string, SyncBriefing> Briefings { get; set; } = new();
    public HashSet<string> PendingMessages { get; set; } = [];
    public HashSet<string> PendingTodos { get; set; } = [];
}

public sealed class LocalStateStore(string? root = null)
{
    internal static readonly JsonSerializerOptions Json = new(JsonSerializerDefaults.Web)
        { DefaultIgnoreCondition = JsonIgnoreCondition.WhenWritingNull };
    public string Folder { get; } = root ?? Path.Combine(
        Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "AiInboxWidget");

    internal T Read<T>(string name) where T : new()
    {
        var path = Path.Combine(Folder, name);
        if (!File.Exists(path)) return new();
        using var file = File.OpenRead(path);
        return JsonSerializer.Deserialize<T>(file, Json) ?? throw new InvalidDataException();
    }

    internal void Write<T>(string name, T value)
    {
        Directory.CreateDirectory(Folder);
        var path = Path.Combine(Folder, name);
        var temp = path + "." + Guid.NewGuid().ToString("N") + ".tmp";
        try
        {
            using (var file = new FileStream(temp, FileMode.CreateNew, FileAccess.Write, FileShare.None))
            {
                JsonSerializer.Serialize(file, value, Json);
                file.Flush(true);
            }
            File.Move(temp, path, true);
        }
        finally { File.Delete(temp); }
    }

    public LocalState Load() => Read<LocalState>("state.json");
    public void Save(LocalState state) => Write("state.json", state);
}
