using System.Diagnostics;
using System.Windows.Input;

namespace AiInbox.Widget.App;

public partial class DetailPanelWindow : Window
{
    private readonly HubCoordinator hub;
    private readonly Action collapse, appearance;
    private WidgetConfig? loaded;
    private WidgetConfig Config => hub.Config;
    private static WidgetTheme Theme => App.Palette;
    private int tab, take = 30;
    private string priority = "全部", source = "全部", todoPriority = "P1";
    private bool busy;

    public DetailPanelWindow(HubCoordinator hub, Action collapse, Action appearance)
    {
        this.hub = hub;
        this.collapse = collapse;
        this.appearance = appearance;
        InitializeComponent();
        Instructions.Text = string.Join("\n\n", DingTalkWebhookHelper.Instructions.Select(p => p.Key + "  ·  " + p.Value));
        Alpha.ValueChanged += (_, _) =>
        {
            if (loaded != Config || Math.Abs(Alpha.Value - Config.Opacity) < .001) return;
            Config.Opacity = Alpha.Value;
            appearance();
        };
        PreviewKeyDown += (_, e) => { if (e.Key == Key.Escape) collapse(); };
        Closing += (_, e) => { e.Cancel = true; collapse(); };
        IsVisibleChanged += (_, _) => { if (!IsVisible) ClearPasswords(); };
    }

    private void ClearPasswords() { Password.Clear(); Pat.Clear(); Bot.Clear(); }

    private static TextBlock Label(string text, bool muted = false, double size = 13) => new()
    {
        Text = text, FontSize = size, TextWrapping = TextWrapping.Wrap,
        Foreground = App.Brush(Theme.Colors[muted ? "Muted" : "Ink"]),
        Margin = new(0, 0, 0, 8), LineHeight = size * 1.55
    };

    private static Border Badge(SourceMeta badge) => new()
    {
        CornerRadius = new(7), Background = App.Brush(badge.Background), Padding = new(8, 3, 8, 3),
        Margin = new(0, 0, 6, 0), VerticalAlignment = VerticalAlignment.Center,
        Child = new TextBlock { Text = badge.Label, Foreground = App.Brush(badge.Foreground),
            FontSize = 12, FontWeight = FontWeights.SemiBold }
    };

    private static Button ButtonFor(string title, Action action, bool selected = false)
    {
        Button button = new() { Content = title };
        if (selected)
        {
            button.Background = App.Brush(Theme.Colors["Primary"]);
            button.Foreground = App.Brush(Theme.Colors["OnPrimary"]);
        }
        button.Click += (_, _) => action();
        return button;
    }

    private static void Options(Panel row, string[] choices, string selected, Action<string> choose)
    {
        row.Children.Clear();
        foreach (var option in choices)
            row.Children.Add(ButtonFor(option, () => choose(option), option == selected));
    }

    private StackPanel Card(Panel parent)
    {
        var content = new StackPanel();
        parent.Children.Add(new Border { Style = (Style)FindResource("Card"), Child = content });
        return content;
    }

    private void SelectTab(int index)
    {
        tab = index;
        take = 30;
        Feedback.Visibility = Visibility.Collapsed;
        Scroll.ScrollToTop();
        Refresh();
    }

    internal void Refresh()
    {
        if (loaded != Config)
        {
            ClearPasswords();
            Server.Text = Config.ServerUrl;
            User.Text = Config.Username;
            GitEnabled.IsChecked = Config.GitHub.Enabled;
            BotEnabled.IsChecked = Config.Discord.Enabled;
            Channels.Text = string.Join(", ", Config.Discord.ChannelIds);
            Keywords.Text = string.Join(", ", Config.Discord.Keywords);
            Alpha.Value = Math.Clamp(Config.Opacity, .5, 1);
            TodoTitle.Clear();
            Deadline.Clear();
            loaded = Config;
        }
        Connection.Text = hub.Status;
        Status.Text = hub.Status + "  " + hub.Note;
        Devices.Text = hub.SignedIn ? "已连接设备\n" + string.Join("\n", hub.Devices.Select(d =>
            d.Name + " · " + d.Platform + (d.Id == Config.DeviceId ? "  本机" : ""))) :
            "尚未登录。本地数据单独保存，登录后切换到账号缓存。";
        Login.IsEnabled = Register.IsEnabled = Server.IsEnabled = User.IsEnabled = Password.IsEnabled = !hub.SignedIn;
        Logout.IsEnabled = Rotate.IsEnabled = hub.SignedIn;
        Url.Text = hub.IngestUrl;
        Preview.Text = Config.Webhook.MaskedPreview ?? "本机尚未生成令牌";
        Copy.IsEnabled = DingTest.IsEnabled = GitTest.IsEnabled = hub.SignedIn && Config.Webhook.MaskedPreview != null;
        Pin.IsChecked = Config.AlwaysOnTop;
        Dark.IsChecked = Theme.Dark;
        Swatches.Children.Clear();
        foreach (string name in WidgetTheme.Presets)
        {
            var button = ButtonFor(name == Config.ThemePreset ? "✓" : "", () => { Config.ThemePreset = name; appearance(); });
            var colors = new WidgetTheme(name, Theme.Dark).Colors;
            button.Background = App.Brush(colors["Primary"]);
            button.Foreground = App.Brush(colors["OnPrimary"]);
            button.ToolTip = WidgetTheme.Names[Array.IndexOf(WidgetTheme.Presets, name)];
            Swatches.Children.Add(button);
        }
        string[] titles = ["简报", "重要", "待办", "设置"];
        Options(Tabs, titles, titles[tab], choice => SelectTab(Array.IndexOf(titles, choice)));
        StackPanel[] pages = [Brief, Inbox, TodoPage, Settings];
        for (int i = 0; i < pages.Length; i++) pages[i].Visibility = i == tab ? Visibility.Visible : Visibility.Collapsed;
        switch (tab)
        {
            case 0: RenderBrief(); break;
            case 1: RenderMessages(); break;
            case 2: RenderTodos(); break;
        }
    }

    private void RenderBrief()
    {
        Brief.Children.Clear();
        var messages = hub.Messages.ToArray();
        var urgent = messages.Where(m => m.Priority == "P0").ToArray();
        var active = hub.Todos.Where(t => t.Status != "DONE").ToArray();
        var summary = Card(Brief);
        var date = Label(DateTime.Now.ToString("MM 月 dd 日  ·  dddd"), true, 12);
        summary.Children.Add(date);
        var headline = Label(hub.Today?.Headline ?? (urgent.Length > 0 ? $"有 {urgent.Length} 条紧急消息待查看" :
            active.Length > 0 ? $"还有 {active.Length} 项待办" : "暂时没有紧急事项"), size: 19);
        headline.FontWeight = FontWeights.SemiBold;
        summary.Children.Add(headline);
        if (hub.Today?.PlainText is { Length: > 0 } body) summary.Children.Add(Label(body));
        summary.Children.Add(Label($"手机 {messages.Count(m => m.OriginPlatform == "android")}    " +
            $"电脑 {messages.Count(m => m.OriginPlatform == "windows")}    Webhook {messages.Count(m => m.OriginPlatform == "webhook")}    待办 {active.Length}", true));
        if (!hub.SignedIn) summary.Children.Add(ButtonFor("连接手机与电脑  →", () => SelectTab(3)));
        Brief.Children.Add(Label("紧急消息", size: 15));
        if (urgent.Length == 0) Card(Brief).Children.Add(Label("没有 P0 通知", true));
        foreach (var item in urgent.Take(3)) MessageCard(Brief, item);
        if (urgent.Length > 3) Brief.Children.Add(ButtonFor("查看全部紧急消息", () => { priority = "P0"; source = "全部"; SelectTab(1); }));
        Brief.Children.Add(Label("临近截止", size: 15));
        var due = active.Where(t => t.DeadlineAtMillis != null || !string.IsNullOrWhiteSpace(t.DeadlineText))
            .OrderBy(t => t.DeadlineAtMillis ?? long.MaxValue).Take(3).ToArray();
        if (due.Length == 0) Card(Brief).Children.Add(Label("暂无设定截止时间的待办", true));
        foreach (var todo in due) TodoCard(Brief, todo);
    }

    private static string Filter(string type) => type switch
    {
        "WECHAT" or "WECOM" or "QQ" or "DINGTALK" or "DISCORD" or "GITHUB" => Theme.Source(type).Label,
        "QQ_MAIL" or "GMAIL" or "OUTLOOK" => "邮箱",
        _ => "其他"
    };

    private void RenderMessages()
    {
        Options(Priorities, ["全部", "P0", "P1", "P2"], priority, p => { priority = p; take = 30; RenderMessages(); });
        Options(Sources, ["全部", "微信", "企业微信", "QQ", "钉钉", "Discord", "GitHub", "邮箱", "其他"],
            source, s => { source = s; take = 30; RenderMessages(); });
        Rows.Children.Clear();
        var items = hub.Messages.Where(m => (priority == "全部" || m.Priority == priority) &&
            (source == "全部" || Filter(m.SourceType) == source)).Take(take + 1).ToArray();
        if (items.Length == 0) Card(Rows).Children.Add(Label("没有符合条件的消息", true));
        foreach (var item in items.Take(take)) MessageCard(Rows, item);
        if (items.Length > take) Rows.Children.Add(ButtonFor("加载更多", () => { take += 30; RenderMessages(); }));
    }

    private static string LocalTime(long millis) => millis is >= 0 and <= 253402300799999
        ? DateTimeOffset.FromUnixTimeMilliseconds(millis).ToLocalTime().ToString("MM-dd HH:mm") : "—";

    private void MessageCard(Panel parent, SyncMessage m)
    {
        var card = Card(parent);
        var meta = new DockPanel { Margin = new(0, 0, 0, 10) };
        meta.Children.Add(Badge(Theme.Source(m.SourceType)));
        meta.Children.Add(Badge(Theme.Priority(m.Priority)));
        var time = Label(LocalTime(m.ReceivedAtMillis), true, 12);
        time.HorizontalAlignment = HorizontalAlignment.Right;
        time.Margin = new(0, 2, 0, 0);
        meta.Children.Add(time);
        card.Children.Add(meta);
        var who = string.Join(" · ", new[] { m.Sender, m.ConversationLabel ?? m.GroupName }.Where(s => !string.IsNullOrWhiteSpace(s)).Distinct());
        if (who.Length > 0) card.Children.Add(Label(who, true, 12));
        var title = new[] { m.Summary, m.Body, who, Theme.Source(m.SourceType).Label }.First(s => !string.IsNullOrWhiteSpace(s))!;
        card.Children.Add(Label(title, size: 15));
        if (!string.IsNullOrWhiteSpace(m.Deadline)) card.Children.Add(Label("截止  " + m.Deadline, true));
        var actions = new WrapPanel();
        if (Uri.TryCreate(m.ExternalUrl, UriKind.Absolute, out var url) && url.Scheme is "http" or "https" && url.UserInfo == "")
        {
            var open = ButtonFor("打开链接", () =>
            {
                try { Process.Start(new ProcessStartInfo(url.AbsoluteUri) { UseShellExecute = true }); }
                catch { Tell("无法打开链接"); }
            });
            open.ToolTip = url.Host;
            actions.Children.Add(open);
        }
        actions.Children.Add(ButtonFor("转待办", async () => await Run(() =>
            hub.AddTodoAsync(title[..Math.Min(title.Length, 4096)], m.Priority ?? "P2", m.Deadline, m.SyncId), "已添加待办")));
        card.Children.Add(actions);
    }

    private void RenderTodos()
    {
        Options(TodoPriorities, ["P0", "P1", "P2", "P3"], todoPriority, p => { todoPriority = p; RenderTodos(); });
        TodoRows.Children.Clear();
        var items = hub.Todos.OrderBy(t => t.Status == "DONE").Take(take + 1).ToArray();
        if (items.Length == 0) TodoRows.Children.Add(Label("还没有待办", true));
        foreach (var group in items.Take(take).GroupBy(t => t.Status == "DONE"))
        {
            TodoRows.Children.Add(Label(group.Key ? "已完成" : "进行中", size: 15));
            foreach (var todo in group) TodoCard(TodoRows, todo);
        }
        if (items.Length > take) TodoRows.Children.Add(ButtonFor("加载更多", () => { take += 30; RenderTodos(); }));
    }

    private void TodoCard(Panel parent, SyncTodo t)
    {
        var card = Card(parent);
        var header = new DockPanel();
        var chip = Badge(Theme.Priority(t.Priority));
        chip.VerticalAlignment = VerticalAlignment.Top;
        header.Children.Add(chip);
        header.Children.Add(Label(t.Title, t.Status == "DONE", 15));
        card.Children.Add(header);
        if (t.DeadlineAtMillis is long deadline) card.Children.Add(Label("截止  " + LocalTime(deadline), true));
        else if (t.DeadlineText != null) card.Children.Add(Label("截止  " + t.DeadlineText, true));
        if (t.SnoozedUntilMillis is long until && t.Status == "SNOOZED") card.Children.Add(Label("延后至  " + LocalTime(until), true));
        var actions = new WrapPanel { Margin = new(0, 6, 0, 0) };
        Button Change(string text, string status) => ButtonFor(text, async () => await Run(() => hub.SetStatusAsync(t.SyncId, status)));
        if (t.Status == "DONE") actions.Children.Add(Change("重开", "OPEN"));
        else { actions.Children.Add(Change("完成", "DONE")); actions.Children.Add(Change("延后1h", "SNOOZED")); }
        card.Children.Add(actions);
    }

    private void Tell(string message)
    {
        Feedback.Text = message;
        Feedback.Visibility = message.Length == 0 ? Visibility.Collapsed : Visibility.Visible;
    }
    private async Task Run(Func<Task> work, string success = "")
    {
        if (busy) return;
        busy = true;
        Tell("正在处理…");
        try
        {
            await work();
            Tell(hub.Status == "离线" ? success + "  " + hub.Note : success);
        }
        catch (Exception e) { Tell(HubCoordinator.Explain(e)); }
        finally { busy = false; }
    }

    private void Fold(object sender, RoutedEventArgs e) => collapse();
    private async void Sync(object sender, RoutedEventArgs e)
    {
        await Run(hub.SyncAsync);
        if (hub.Note.Length > 0) Tell(hub.Note);
    }
    private async void Add(object sender, RoutedEventArgs e)
    {
        if (string.IsNullOrWhiteSpace(TodoTitle.Text)) { Tell("请填写待办标题"); return; }
        await Run(async () =>
        {
            var title = TodoTitle.Text;
            var deadline = Deadline.Text;
            await hub.AddTodoAsync(title, todoPriority, deadline);
            if (title == TodoTitle.Text && deadline == Deadline.Text) { TodoTitle.Clear(); Deadline.Clear(); }
        });
    }
    private async void Authenticate(object sender, RoutedEventArgs e)
    {
        try { HubSyncClient.ValidateServer(Server.Text); }
        catch { Tell("请填写服务器根地址，公网必须使用 HTTPS"); return; }
        if (User.Text.Trim() == "" || Password.Password.Length < (sender == Login ? 1 : 8))
        { Tell("请检查用户名和密码长度"); return; }
        await Run(async () =>
        {
            var pending = hub.SignInAsync(Server.Text, User.Text, Password.Password, sender == Register);
            Password.Clear();
            await pending;
        }, "已登录");
    }
    private async void SignOut(object sender, RoutedEventArgs e) => await Run(hub.LogoutAsync);
    private async void SaveGit(object sender, RoutedEventArgs e)
    {
        var token = Pat.Password.Trim();
        Pat.Clear();
        await Run(() => hub.ConfigureAsync("GitHub", GitEnabled.IsChecked == true, token), "GitHub 设置已保存");
    }
    private static string[] Split(string value) => value.Split([',', '，'], StringSplitOptions.TrimEntries | StringSplitOptions.RemoveEmptyEntries);
    private async void SaveBot(object sender, RoutedEventArgs e)
    {
        var token = Bot.Password.Trim();
        Bot.Clear();
        await Run(() => hub.ConfigureAsync("Discord", BotEnabled.IsChecked == true, token,
            Split(Channels.Text), Split(Keywords.Text)), "Discord 设置已保存");
    }
    private async void Generate(object sender, RoutedEventArgs e) => await Run(hub.RotateAsync, "已生成令牌");
    private async void Test(object sender, RoutedEventArgs e) => await Run(() => hub.TestWebhookAsync(sender == GitTest), "测试通知已发送");
    private void CopyUrl(object sender, RoutedEventArgs e) => CopyText(hub.IngestUrl);
    private void CopyToken(object sender, RoutedEventArgs e)
    {
        try { if (hub.WebhookToken is string token) CopyText(token); else Tell("请重新生成令牌"); }
        catch { Tell("无法读取令牌"); }
    }
    private void CopyText(string text)
    {
        try
        {
            var data = new DataObject();
            data.SetText(text);
            data.SetData("CanIncludeInClipboardHistory", new System.IO.MemoryStream(new byte[4]));
            data.SetData("CanUploadToCloudClipboard", new System.IO.MemoryStream(new byte[4]));
            Clipboard.SetDataObject(data, false);
            Tell("已复制");
        }
        catch { Tell("无法访问剪贴板"); }
    }
    private void ChangeAppearance(object sender, RoutedEventArgs e)
    {
        Config.DarkMode = Dark.IsChecked == true ? "DARK" : "LIGHT";
        Config.AlwaysOnTop = Pin.IsChecked == true;
        appearance();
    }
}
