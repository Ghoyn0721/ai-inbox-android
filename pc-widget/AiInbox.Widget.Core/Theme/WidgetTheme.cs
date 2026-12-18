namespace AiInbox.Widget.Core;

public sealed class WidgetTheme
{
    public static readonly string[] Presets = ["SLATE", "INK", "FOREST", "INDIGO", "TERRACOTTA", "PLUM"];
    public static readonly string[] Names = ["静谧蓝灰", "极简墨黑", "森系青绿", "鸢尾靛蓝", "暖陶琥珀", "暮色梅紫"];
    private static readonly string[] Light =
    [
        "2E5A78 FFFFFF DBECF8 173D57 E4EDF4 25455C",
        "1F2328 FFFFFF E0E4EA 191E25 E9ECF0 303742",
        "1F6E58 FFFFFF D5F1E6 124534 E1F0EA 224B3E",
        "3F4FA6 FFFFFF E0E5FF 202E76 E9ECFB 303D73",
        "9F4E30 FFFFFF FFE4D8 652D17 F7EBE5 673D2B",
        "6A498A FFFFFF F0E2FC 472463 F1EAF7 533865"
    ];
    private static readonly string[] Night =
    [
        "9CC7E6 0A2D42 203F55 D1EBFF 293B49 D1E4F2",
        "E6EDF3 191D23 383F49 F2F5F9 30363F DFE5ED",
        "8AD4B9 062F25 174538 C3F5E3 243E37 D2EEE4",
        "B2BCFA 16205B 303D78 E1E5FF 303755 DAE0FF",
        "F0AE94 4B1F0F 61311F FFE1D5 49342C F7DED3",
        "CFB5E8 341950 4C3167 F2E0FF 40334F EBDDF7"
    ];
    public bool Dark { get; }
    public Dictionary<string, string> Colors { get; } = new();

    public WidgetTheme(string preset, bool dark)
    {
        Dark = dark;
        var index = Math.Max(0, Array.IndexOf(Presets, preset));
        var accent = (dark ? Night : Light)[index];
        var common = dark ? "0E1115 15191F 181D24 1B2028 20262F 252C35 222832 39424E 252C35 F2F4F7 98A2B3"
                          : "F7F8FA FFFFFF F7F8FA F1F3F6 EFF1F5 ECEFF3 ECEFF3 D0D5DD E5E8EC 111827 667085";
        var keys = ("Primary OnPrimary PrimaryContainer OnPrimaryContainer SecondaryContainer OnSecondaryContainer " +
            "Canvas Surface Low Container High Highest Variant Outline Line Ink Muted").Split();
        var values = (accent + " " + common).Split();
        for (int i = 0; i < keys.Length; i++) Colors[keys[i]] = "#" + values[i];
        Colors["InversePrimary"] = "#" + (dark ? Light : Night)[index].Split()[0];
    }

    public SourceMeta Priority(string? level) => level switch
    {
        "P0" => Dark ? new("P0", "#FF94A5", "#351C26") : new("P0", "#AB183E", "#FFF2F4"),
        "P1" => Dark ? new("P1", "#FFCA6B", "#382A14") : new("P1", "#865100", "#FEF4E6"),
        "P2" => Dark ? new("P2", "#9CC7E6", "#1C2D3A") : new("P2", "#2B5876", "#EAF2F8"),
        "P3" => Dark ? new("P3", "#9AA4B2", "#22272D") : new("P3", "#606A7F", "#F0F2F4"),
        _ => new("未分级", Colors["Muted"], Colors["Variant"])
    };

    public SourceMeta Source(string source)
    {
        var (name, light, dark) = source switch
        {
            "WECHAT" => ("微信", "146545", "89DAB4"),
            "WECOM" => ("企业微信", "315A9D", "A6BFFA"),
            "QQ" => ("QQ", "14627B", "8FD4EA"),
            "QQ_MAIL" => ("QQ邮箱", "60488B", "C9B8ED"),
            "DINGTALK" => ("钉钉", "225E96", "94C6FF"),
            "DISCORD" => ("Discord", "50489B", "BCBEFF"),
            "GITHUB" => ("GitHub", "394453", "C4CCD5"),
            "GMAIL" => ("Gmail", "894148", "E7ABAC"),
            "FEISHU" => ("飞书", "14627B", "8FD4EA"),
            "SLACK" => ("Slack", "60488B", "C9B8ED"),
            "OUTLOOK" => ("Outlook", "315A9D", "A6BFFA"),
            "CUSTOM" => ("自定义", "394453", "C4CCD5"),
            _ => (source == "SELF_TEST" ? "自测" : source, "667085", "98A2B3")
        };
        return Dark ? new(name, "#" + dark, "#24" + dark) : new(name, "#" + light, "#14" + light);
    }
}
