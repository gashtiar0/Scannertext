using System;
using System.Diagnostics;
using System.Drawing.Imaging;
using System.IO;
using System.Linq;
using System.Threading;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Media.Imaging;
using System.Windows.Threading;
using Forms = System.Windows.Forms;
using GdiBitmap = System.Drawing.Bitmap;

namespace Kopikar
{
    sealed class App : Application
    {
        public static App Me;
        public static bool Quitting;
        Forms.NotifyIcon tray;
        Bubble bubble;
        MainWindow main;
        SnipWindow snip;
        ResultWindow result;

        [STAThread]
        static int Main(string[] args)
        {
            if (args.Length > 1 && args[0] == "--selftest") return SelfTest.Run(args[1]);
            using (var one = new Mutex(true, "KopikarRunning", out bool first))
            using (var wake = new EventWaitHandle(false, EventResetMode.AutoReset, "KopikarWake"))
            {
                if (!first) { wake.Set(); return 0; }
                Me = new App { ShutdownMode = ShutdownMode.OnExplicitShutdown };
                Me.DispatcherUnhandledException += (s, e) => { Log(e.Exception); e.Handled = true; };
                ThreadPool.RegisterWaitForSingleObject(wake, (s, t) => Me.Dispatcher.BeginInvoke(new Action(Me.ShowMain)), null, -1, false);
                Me.Startup += (s, e) => Me.Begin(args.Contains("--quiet"));
                return Me.Run();
            }
        }

        void Begin(bool quiet)
        {
            tray = new Forms.NotifyIcon { Icon = TrayIcon(), Text = "کۆپیکار", Visible = true };
            var menu = new Forms.ContextMenuStrip { RightToLeft = Forms.RightToLeft.Yes };
            menu.Items.Add("سکانی شاشە", null, (s, e) => Snip());
            menu.Items.Add("فەرمان بە دەنگ", null, (s, e) => Voice());
            menu.Items.Add("کۆنترۆڵ بە دەنگ", null, (s, e) => Tool.Open(() => new ControlWindow()));
            menu.Items.Add("کردنەوەی کۆپیکار", null, (s, e) => ShowMain());
            menu.Items.Add("داخستن", null, (s, e) => { Quitting = true; tray.Visible = false; Shutdown(); });
            tray.ContextMenuStrip = menu;
            tray.MouseClick += (s, e) => { if (e.Button == Forms.MouseButtons.Left) ShowMain(); };
            bubble = new Bubble(); bubble.Show(); UpdateBubble();
            if (!quiet) ShowMain(); Desk.Watch(); if (Store.On("hands", false) && Listener.Ready) HandsFree.Set(true);
            if (Store.On("update") && (!long.TryParse(Store.Get("checked", "0"), out var at) || DateTime.UtcNow.Ticks - at > TimeSpan.FromHours(20).Ticks)) { var t = new DispatcherTimer { Interval = TimeSpan.FromSeconds(15) }; t.Tick += (s, e) => { t.Stop(); _ = Update(false); }; t.Start(); }
            Task.Run(() => { try { Reader.Warm(); } catch (Exception e) { Log(e); } });
        }

        static System.Drawing.Icon TrayIcon() { using (var s = GetResourceStream(new Uri("pack://application:,,,/Kopikar;component/icon.ico")).Stream) return new System.Drawing.Icon(s, Forms.SystemInformation.SmallIconSize); }
        public static BitmapSource IconSource() => BitmapFrame.Create(new Uri("pack://application:,,,/Kopikar;component/icon.ico"));

        public void ShowMain() { if (main == null) main = new MainWindow(); main.Show(); if (main.WindowState == WindowState.Minimized) main.WindowState = WindowState.Normal; main.Activate(); }
        /// Kept alive when hidden, because it also owns the keyboard shortcut.
        public void UpdateBubble() { bubble.Visibility = Store.On("bubble") ? Visibility.Visible : Visibility.Hidden; }

        public async void Snip(bool draw = false)
        {
            if (snip != null) return;
            bool wasMain = main != null && main.IsVisible;
            if (wasMain) main.Hide();
            result?.Close();
            bubble.Visibility = Visibility.Hidden;
            await Task.Delay(180); // let Windows redraw without our own windows
            if (snip != null) return;
            try
            {
                var area = Forms.SystemInformation.VirtualScreen;
                var b = new GdiBitmap(area.Width, area.Height, PixelFormat.Format24bppRgb);
                using (var g = System.Drawing.Graphics.FromImage(b)) g.CopyFromScreen(area.Location, System.Drawing.Point.Empty, area.Size);
                snip = new SnipWindow(b, area, draw ? (Action<GdiBitmap>)(c => { new MarkWindow(c).Show(); }) : c => Show(c)); snip.Show();
            }
            catch (Exception e) { Log(e); SnipDone(); }
        }
        public void SnipDone() { snip = null; if (bubble != null) UpdateBubble(); }

        ResultWindow Result() { if (result == null) { result = new ResultWindow(); result.Closed += (s, e) => result = null; result.Show(); } return result; }
        public void Show(GdiBitmap b) => _ = Result().Load(b);
        public void ShowText(string t) => Result().Load(t);
        public static void Translate(string t) { TranslateWindow w = null; Tool.Open(() => w = new TranslateWindow(t)); if (w == null && t != null) foreach (Window x in Current.Windows) if (x is TranslateWindow y) y.Set(t); }
        public static void Voice() { bool open = false; foreach (Window x in Current.Windows) open |= x is VoiceWindow; var w = Tool.Open(() => new VoiceWindow()); if (open) w.Listen(); }
        /// A shop command said while hands-free: shown for approval as always.
        public static void VoiceText(string t) { var w = Tool.Open(() => new VoiceWindow(false)); w.Understand(t, true); }
        public static void Tell(string s) => Say(s);
        public void Find(string q) { ShowMain(); main.Find(q); }
        public static string ClipText() { try { return Clipboard.GetText(); } catch (System.Runtime.InteropServices.COMException) { return ""; } }
        public static bool Ask(string s) => MessageBox.Show(s, "کۆپیکار", MessageBoxButton.YesNo, MessageBoxImage.Question, MessageBoxResult.No, MessageBoxOptions.RtlReading | MessageBoxOptions.RightAlign) == MessageBoxResult.Yes;

        bool updating;
        public async Task Update(bool asked)
        {
            if (updating) return; updating = true;
            try
            {
                var r = await Updater.Newest(); Store.Set("checked", DateTime.UtcNow.Ticks.ToString());
                if (r == null || r.Version <= Updater.Mine) { if (asked) Say("کۆتا ڤێرژنت هەیە: " + Updater.Mine); return; }
                if (!Ask("ڤێرژنی نوێ هەیە: " + r.Version + "\nئێستا دایبمەزرێنم؟ کۆپیکار دادەخرێت و خۆی دەکرێتەوە.")) return;
                tray.ShowBalloonTip(4000, "کۆپیکار", "ڤێرژنی نوێ دادەبەزێت…", Forms.ToolTipIcon.Info);
                var f = await Updater.Download(r);
                Process.Start(new ProcessStartInfo(f, "/SILENT /SUPPRESSMSGBOXES /relaunch=1") { UseShellExecute = true });
                Quitting = true; tray.Visible = false; Shutdown();
            }
            catch (Exception e) { Log(e); if (asked) Say("نوێ نەکرایەوە. ئینتەرنێت بپشکنە و دووبارە هەوڵ بدەوە."); }
            finally { updating = false; }
        }

        public void PickFile()
        {
            var d = new Microsoft.Win32.OpenFileDialog { Filter = "وێنە|*.png;*.jpg;*.jpeg;*.bmp;*.gif;*.tif;*.tiff" };
            if (d.ShowDialog() == true) ShowFile(d.FileName);
        }
        public void ShowFile(string path)
        {
            try { using (var m = new MemoryStream(File.ReadAllBytes(path))) using (var i = new GdiBitmap(m)) Show(new GdiBitmap(i)); }
            catch (Exception e) { Log(e); Say("ئەم فایلە وێنە نییە یان ناکرێتەوە."); }
        }
        public void FromClipboard()
        {
            System.Drawing.Image i = null;
            try { i = Forms.Clipboard.GetImage(); } catch (Exception e) { Log(e); }
            if (i == null) Say("هیچ وێنەیەکت کۆپی نەکردووە."); else using (i) Show(new GdiBitmap(i));
        }
        static void Say(string s) => MessageBox.Show(s, "کۆپیکار", MessageBoxButton.OK, MessageBoxImage.Information, MessageBoxResult.OK, MessageBoxOptions.RtlReading | MessageBoxOptions.RightAlign);

        public static void Open(string url) { try { Process.Start(new ProcessStartInfo(url) { UseShellExecute = true }); } catch (Exception e) { Log(e); } }
        public static void Log(Exception e)
        {
            try { Directory.CreateDirectory(Store.Dir); File.AppendAllText(Path.Combine(Store.Dir, "errors.txt"), DateTime.Now + " " + e + Environment.NewLine); } catch (IOException) { }
        }

        public static BitmapSource ToSource(GdiBitmap b)
        {
            var d = b.LockBits(new System.Drawing.Rectangle(0, 0, b.Width, b.Height), ImageLockMode.ReadOnly, PixelFormat.Format24bppRgb);
            var s = BitmapSource.Create(b.Width, b.Height, 96, 96, System.Windows.Media.PixelFormats.Bgr24, null, d.Scan0, d.Stride * d.Height, d.Stride);
            b.UnlockBits(d); s.Freeze(); return s;
        }
    }
}
