global using System;
global using System.Linq;
global using System.Threading.Tasks;
global using System.Windows;
global using System.Windows.Controls;
global using System.Windows.Media;
global using AiInbox.Widget.Core;
using System.Threading;
using Forms = System.Windows.Forms;

namespace AiInbox.Widget.App;

public partial class App : Application
{
    private Mutex? mutex;
    private HubCoordinator? hub;
    private Forms.NotifyIcon? tray;
    private Forms.ContextMenuStrip? menu;

    protected override void OnStartup(StartupEventArgs e)
    {
        base.OnStartup(e);
        mutex = new Mutex(false, @"Local\AiInbox.Widget.v1", out bool first);
        if (!first) { Shutdown(); return; }
        try
        {
            hub = new();
            ApplyTheme(hub.Config);
            var pill = new FloatingPillWindow(hub);
            MainWindow = pill;
            pill.Show();
            menu = new();
            foreach (var (label, action) in pill.Actions)
                menu.Items.Add(label, null, (_, _) => action());
            menu.Opening += (_, _) =>
            {
                ((Forms.ToolStripMenuItem)menu.Items[2]).Checked = hub.Config.AlwaysOnTop;
                menu.Items[3].Text = pill.IsVisible ? "隐藏挂件" : "显示挂件";
            };
            tray = new() { Text = "AI Inbox · 消息收件箱", Icon = System.Drawing.SystemIcons.Information,
                Visible = true, ContextMenuStrip = menu };
            tray.MouseClick += (_, args) => { if (args.Button == Forms.MouseButtons.Left) pill.Toggle(); };
            _ = hub.RunAsync();
        }
        catch (Exception ex)
        {
            MessageBox.Show("挂件启动失败。" + HubCoordinator.Explain(ex), "AI Inbox");
            Shutdown(1);
        }
    }

    internal static SolidColorBrush Brush(string hex) => new((Color)ColorConverter.ConvertFromString(hex));
    internal static WidgetTheme Palette { get; private set; } = new("SLATE", false);
    internal static void ApplyTheme(WidgetConfig config)
    {
        Palette = new(config.ThemePreset, config.DarkMode == "DARK");
        foreach (var pair in Palette.Colors) Current.Resources[pair.Key] = Brush(pair.Value);
    }

    protected override void OnExit(ExitEventArgs e)
    {
        tray?.Dispose();
        menu?.Dispose();
        hub?.Dispose();
        mutex?.Dispose();
        base.OnExit(e);
    }
}
