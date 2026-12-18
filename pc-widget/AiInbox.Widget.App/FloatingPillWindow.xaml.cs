using System.Windows.Input;
using Forms = System.Windows.Forms;

namespace AiInbox.Widget.App;

public partial class FloatingPillWindow : Window
{
    private readonly HubCoordinator hub;
    private readonly DetailPanelWindow panel;
    private WidgetConfig Config => hub.Config;
    private Point start, original;
    private bool dragging, quitting;
    private double Scale => VisualTreeHelper.GetDpi(this).DpiScaleX;
    private Point Pointer => new(Forms.Cursor.Position.X, Forms.Cursor.Position.Y);
    internal (string, Action)[] Actions { get; }

    public FloatingPillWindow(HubCoordinator hub)
    {
        this.hub = hub;
        InitializeComponent();
        panel = new(hub, Collapse, Appearance);
        Actions = [
            ("展开/收起面板", Toggle), ("立即同步", async () => await hub.SyncAsync()),
            ("置顶挂件", () => { Config.AlwaysOnTop = !Config.AlwaysOnTop; Appearance(); }),
            ("隐藏挂件", () => { if (IsVisible) { Collapse(); Hide(); } else Show(); }),
            ("退出", () => { quitting = true; Application.Current.Shutdown(); })
        ];
        ContextMenu = new();
        foreach (var (label, action) in Actions)
        {
            var item = new MenuItem { Header = label };
            item.Click += (_, _) => action();
            ContextMenu.Items.Add(item);
        }
        ContextMenu.Opened += (_, _) => ((MenuItem)ContextMenu.Items[2]).IsChecked = Topmost;
        SourceInitialized += (_, _) =>
        {
            var area = WorkArea(Pointer);
            Left = Config.PillLeft ?? area.Right - Width - 24;
            Top = Config.PillTop ?? area.Top + 64;
            Fit(false);
            panel.Owner = this;
        };
        Closing += (_, e) => { if (!quitting) { e.Cancel = true; Collapse(); Hide(); } };
        hub.Changed += Update;
        Update();
    }

    private Rect WorkArea(Point pixels)
    {
        var bounds = Forms.Screen.FromPoint(new((int)pixels.X, (int)pixels.Y)).WorkingArea;
        var s = Scale;
        return new(bounds.Left / s, bounds.Top / s, bounds.Width / s, bounds.Height / s);
    }
    private Rect Area => WorkArea(new((Left + Width / 2) * Scale, (Top + Height / 2) * Scale));

    private void Update()
    {
        Topmost = panel.Topmost = Config.AlwaysOnTop;
        Opacity = Math.Clamp(Config.Opacity, .5, 1);
        var counts = hub.Messages.ToLookup(m => m.Priority);
        int count = counts["P0"].Count();
        static string Number(int n) => n > 99 ? "99+" : n.ToString();
        P0.Text = "P0 " + Number(count);
        var badge = App.Palette.Priority("P0");
        P0.Foreground = App.Brush(count > 0 ? badge.Foreground : App.Palette.Colors["Muted"]);
        Urgent.Background = App.Brush(count > 0 ? badge.Background : App.Palette.Colors["Container"]);
        Important.Text = "重要 " + Number(counts["P1"].Count());
        Tasks.Text = "待办 " + Number(hub.Todos.Count(t => t.Status != "DONE"));
        Dot.Fill = App.Brush(hub.Status switch {
            "在线" => "#36AE83", "同步中" => "#E7A13A", "离线" => "#DC5269", _ => App.Palette.Colors["Muted"] });
        Dot.ToolTip = hub.Status + "  " + hub.Note;
        panel.Refresh();
    }

    private void Appearance()
    {
        App.ApplyTheme(Config);
        Update();
        try { hub.Save(); }
        catch (Exception ex) { MessageBox.Show(HubCoordinator.Explain(ex)); }
    }

    private void Press(object sender, MouseButtonEventArgs e)
    {
        start = Pointer;
        original = new(Left, Top);
        dragging = false;
        CaptureMouse();
    }
    private void MovePill(object sender, MouseEventArgs e)
    {
        if (!IsMouseCaptured || e.LeftButton != MouseButtonState.Pressed) return;
        var delta = Pointer - start;
        if (!dragging && delta.Length < 5) return;
        dragging = true;
        Left = original.X + delta.X / Scale;
        Top = original.Y + delta.Y / Scale;
        if (panel.IsVisible) Anchor();
    }
    private void Release(object sender, MouseButtonEventArgs e)
    {
        if (!IsMouseCaptured) return;
        ReleaseMouseCapture();
        if (!dragging) { Toggle(); return; }
        Fit(true);
        Config.PillLeft = Left;
        Config.PillTop = Top;
        if (panel.IsVisible) Anchor();
        try { hub.Save(); }
        catch (Exception ex) { MessageBox.Show(HubCoordinator.Explain(ex)); }
    }

    private void Fit(bool snap)
    {
        var area = Area;
        Left = Math.Clamp(Left, area.Left, area.Right - Width);
        Top = Math.Clamp(Top, area.Top, area.Bottom - Height);
        if (!snap) return;
        double[] distance = [Left - area.Left, area.Right - Width - Left, Top - area.Top, area.Bottom - Height - Top];
        int edge = Array.IndexOf(distance, distance.Min());
        Config.DockEdge = distance[edge] <= 24 ? new[] { "Left", "Right", "Top", "Bottom" }[edge] : "";
        switch (Config.DockEdge)
        {
            case "Left": Left = area.Left + 6; break;
            case "Right": Left = area.Right - Width - 6; break;
            case "Top": Top = area.Top + 6; break;
            case "Bottom": Top = area.Bottom - Height - 6; break;
        }
    }
    private void Anchor()
    {
        var a = Area;
        double w = panel.Width = Math.Min(420, a.Width - 16);
        double h = panel.Height = Math.Min(660, a.Height - 16);
        double x = Left + Width - w, y = Top + Height + 8;
        if (y + h > a.Bottom - 8)
        {
            if (Top - h - 8 >= a.Top + 8) y = Top - h - 8;
            else
            {
                x = Left - w - 8 >= a.Left ? Left - w - 8 : Left + Width + 8;
                y = Top;
            }
        }
        panel.Left = Math.Clamp(x, a.Left + 8, Math.Max(a.Left + 8, a.Right - w - 8));
        panel.Top = Math.Clamp(y, a.Top + 8, Math.Max(a.Top + 8, a.Bottom - h - 8));
    }

    internal void Toggle()
    {
        if (!IsVisible) Show();
        if (panel.IsVisible) { Collapse(); return; }
        Fit(false);
        Anchor();
        panel.Refresh();
        panel.Show();
        panel.Activate();
        Chevron.RenderTransform = new RotateTransform(180);
    }
    private void Collapse()
    {
        panel.Hide();
        Chevron.RenderTransform = null;
    }
}
