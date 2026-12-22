using System;
using System.Diagnostics;
using System.Drawing.Imaging;
using System.Linq;
using System.Runtime.InteropServices;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Interop;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Shapes;
using GdiBitmap = System.Drawing.Bitmap;
using PixelFormat = System.Drawing.Imaging.PixelFormat;

namespace Kopikar
{
    /// The small green button that stays over other programs.
    sealed class Bubble : Window
    {
        [DllImport("user32.dll")] static extern bool RegisterHotKey(IntPtr h, int id, uint mod, uint key);
        [DllImport("user32.dll")] static extern int GetWindowLong(IntPtr h, int i);
        [DllImport("user32.dll")] static extern int SetWindowLong(IntPtr h, int i, int v);
        public static bool HotKeyOk;

        public Bubble()
        {
            Width = Height = 58; WindowStyle = WindowStyle.None; AllowsTransparency = true; Background = Brushes.Transparent;
            Topmost = true; ShowInTaskbar = false; ShowActivated = false; ResizeMode = ResizeMode.NoResize; Title = "کۆپیکار"; Cursor = Cursors.Hand;
            ToolTip = "سکانی شاشە (Ctrl + Shift + Space)";
            var g = new Grid { Margin = new Thickness(4) };
            g.Children.Add(new Ellipse { Fill = Ui.Brand, Opacity = .94 });
            var bars = new Canvas { Width = 26, Height = 24, HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Center };
            void Bar(double x, double y, double w, Brush c) { var r = new Rectangle { Width = w, Height = 4, Fill = c, RadiusX = 1.5, RadiusY = 1.5 }; Canvas.SetLeft(r, x); Canvas.SetTop(r, y); bars.Children.Add(r); }
            Bar(0, 2, 26, Brushes.White); Bar(0, 10, 26, Ui.B("#FFC857")); Bar(10, 18, 16, Brushes.White);
            g.Children.Add(bars); Content = g;
            var a = SystemParameters.WorkArea;
            Left = double.TryParse(Store.Get("x", ""), out var x0) ? x0 : a.Right - 76;
            Top = double.TryParse(Store.Get("y", ""), out var y0) ? y0 : a.Bottom - 180;
            Left = Math.Max(SystemParameters.VirtualScreenLeft, Math.Min(Left, SystemParameters.VirtualScreenLeft + SystemParameters.VirtualScreenWidth - Width));
            Top = Math.Max(SystemParameters.VirtualScreenTop, Math.Min(Top, SystemParameters.VirtualScreenTop + SystemParameters.VirtualScreenHeight - Height));
            MouseLeftButtonDown += (s, e) =>
            {
                double l = Left, t = Top;
                DragMove();
                if (Math.Abs(Left - l) + Math.Abs(Top - t) < 4) App.Me.Snip();
                else { Store.Set("x", Left.ToString()); Store.Set("y", Top.ToString()); }
            };
            MouseRightButtonUp += (s, e) => App.Me.ShowMain();
        }

        protected override void OnSourceInitialized(EventArgs e)
        {
            base.OnSourceInitialized(e);
            var h = new WindowInteropHelper(this).Handle;
            SetWindowLong(h, -20, GetWindowLong(h, -20) | 0x08000000 | 0x80); // never takes the focus, not in Alt+Tab
            HotKeyOk = RegisterHotKey(h, 1, 2 | 4 | 0x4000, 0x20);
            HwndSource.FromHwnd(h).AddHook((IntPtr w, int msg, IntPtr wp, IntPtr lp, ref bool done) => { if (msg == 0x0312) { done = true; App.Me.Snip(); } return IntPtr.Zero; });
        }
    }

    /// A still picture of the whole desktop on which the user marks what to read.
    sealed class SnipWindow : Window
    {
        readonly GdiBitmap shot;
        readonly double scale;
        readonly Path shade = new Path { Fill = Ui.B("#8C000000") }, corners = new Path { Stroke = Brushes.White, StrokeThickness = 4, StrokeStartLineCap = PenLineCap.Round, StrokeEndLineCap = PenLineCap.Round, StrokeLineJoin = PenLineJoin.Round };
        readonly Border hint;
        Point from; bool down;

        public SnipWindow(GdiBitmap shot, System.Drawing.Rectangle area)
        {
            this.shot = shot;
            scale = area.Width / SystemParameters.VirtualScreenWidth;
            WindowStyle = WindowStyle.None; ResizeMode = ResizeMode.NoResize; Topmost = true; ShowInTaskbar = false; Cursor = Cursors.Cross; Title = "کۆپیکار"; Background = Brushes.Black;
            WindowStartupLocation = WindowStartupLocation.Manual;
            Left = SystemParameters.VirtualScreenLeft; Top = SystemParameters.VirtualScreenTop; Width = SystemParameters.VirtualScreenWidth; Height = SystemParameters.VirtualScreenHeight;
            hint = new Border { Background = Ui.B("#E614231F"), CornerRadius = new CornerRadius(12), Padding = new Thickness(18, 10, 18, 12), HorizontalAlignment = HorizontalAlignment.Center, VerticalAlignment = VerticalAlignment.Top,
                Margin = new Thickness(0, 40, 0, 0), IsHitTestVisible = false, FlowDirection = FlowDirection.RightToLeft, Child = Ui.Text("بە ماوس چوارگۆشەیەک بەدەوری نووسین یان بارکۆدەکەدا بکێشە  ·  Esc بۆ داخستن", 16, true, Brushes.White) };
            var g = new Grid();
            g.Children.Add(new Image { Source = App.ToSource(shot), Stretch = Stretch.Fill });
            g.Children.Add(shade); g.Children.Add(corners); g.Children.Add(hint);
            Content = g;
            Mark(new Rect());
            KeyDown += (s, e) => { if (e.Key == Key.Escape) Close(); };
            MouseRightButtonDown += (s, e) => Close();
            MouseLeftButtonDown += (s, e) => { from = e.GetPosition(this); down = true; hint.Visibility = Visibility.Collapsed; CaptureMouse(); };
            MouseMove += (s, e) => { if (down) Mark(new Rect(from, e.GetPosition(this))); };
            MouseLeftButtonUp += (s, e) =>
            {
                if (!down) return;
                down = false; ReleaseMouseCapture();
                var r = new Rect(from, e.GetPosition(this));
                if (r.Width < 6 || r.Height < 6) { Mark(new Rect()); hint.Visibility = Visibility.Visible; return; }
                var cut = Cut(r);
                Close();
                App.Me.Show(cut);
            };
            Loaded += (s, e) => { Activate(); Focus(); };
            Closed += (s, e) => { shot.Dispose(); App.Me.SnipDone(); };
        }

        GdiBitmap Cut(Rect r)
        {
            var p = System.Drawing.Rectangle.Intersect(new System.Drawing.Rectangle((int)(r.X * scale), (int)(r.Y * scale), (int)Math.Ceiling(r.Width * scale), (int)Math.Ceiling(r.Height * scale)),
                new System.Drawing.Rectangle(0, 0, shot.Width, shot.Height));
            return shot.Clone(p, PixelFormat.Format24bppRgb);
        }

        public void Mark(Rect r)
        {
            var all = new RectangleGeometry(new Rect(0, 0, Width, Height));
            shade.Data = r.Width < 1 ? (Geometry)all : new CombinedGeometry(GeometryCombineMode.Exclude, all, new RectangleGeometry(r));
            var g = new StreamGeometry();
            if (r.Width >= 1)
                using (var c = g.Open())
                {
                    double n = Math.Min(24, Math.Min(r.Width, r.Height) / 2);
                    foreach (var (x, y, dx, dy) in new[] { (r.Left, r.Top, n, n), (r.Right, r.Top, -n, n), (r.Left, r.Bottom, n, -n), (r.Right, r.Bottom, -n, -n) })
                    { c.BeginFigure(new Point(x + dx, y), false, false); c.LineTo(new Point(x, y), true, true); c.LineTo(new Point(x, y + dy), true, true); }
                }
            corners.Data = g;
        }
    }

    /// The reading, ready to correct and copy.
    sealed class ResultWindow : Window
    {
        readonly TextBox box = new TextBox { FontSize = 17, AcceptsReturn = true, TextWrapping = TextWrapping.Wrap, VerticalScrollBarVisibility = ScrollBarVisibility.Auto, MinHeight = 90, MaxHeight = 260,
            Padding = new Thickness(10), BorderThickness = new Thickness(0), Background = Ui.Paper, Foreground = Ui.Ink };
        readonly TextBlock status = Ui.Text("", 13, false, Ui.Muted);
        readonly StackPanel options = new StackPanel(), extra = new StackPanel();
        GdiBitmap picture;
        int turn;

        public ResultWindow()
        {
            Title = "کۆپیکار"; Width = 430; SizeToContent = SizeToContent.Height; ResizeMode = ResizeMode.NoResize; Topmost = true; Background = Ui.Card; FontFamily = Ui.Font;
            FlowDirection = FlowDirection.RightToLeft; Icon = App.IconSource(); WindowStartupLocation = WindowStartupLocation.Manual;
            var p = new StackPanel { Margin = new Thickness(16) };
            p.Children.Add(status); p.Add(box, 8);
            p.Add(Ui.Row(Ui.Button("کۆپی", true, () => { if (box.Text.Trim().Length > 0) Copy("کۆپی کرا ✓"); }), Ui.Button("سکانی تر", false, () => App.Me.Snip()),
                Ui.Button("گەڕان", false, () => { if (box.Text.Trim().Length > 0) App.Open("https://www.google.com/search?q=" + Uri.EscapeDataString(box.Text.Trim())); })), 10);
            p.Add(extra, 0); p.Add(options, 0);
            Content = p; DrawOptions();
            box.TextChanged += (s, e) => { box.FlowDirection = Rtl(box.Text) ? FlowDirection.RightToLeft : FlowDirection.LeftToRight; DrawExtra(); };
            SizeChanged += (s, e) => Place(); Loaded += (s, e) => Place();
            KeyDown += (s, e) => { if (e.Key == Key.Escape) Close(); };
            Closed += (s, e) => { picture?.Dispose(); picture = null; turn++; };
        }

        static bool Rtl(string s) { var c = s.FirstOrDefault(char.IsLetter); return c >= '\u0590' && c <= '\u08FF'; }
        void Place() { var a = SystemParameters.WorkArea; Left = a.Right - ActualWidth - 16; Top = Math.Max(a.Top, a.Bottom - ActualHeight - 16); }
        void Copy(string done) { status.Text = Ui.Copy(box.Text) ? done : "کۆپی نەکرا، دووبارە هەوڵ بدەوە"; Store.Remember(box.Text); }

        void DrawOptions()
        {
            options.Children.Clear();
            options.Add(Ui.Modes(() => { DrawOptions(); _ = Read(); }), 8);
            options.Add(Ui.Langs(() => { DrawOptions(); _ = Read(); }), 8);
        }

        void DrawExtra()
        {
            extra.Children.Clear();
            var link = TextTools.FindLink(box.Text); var phone = TextTools.FindPhone(box.Text);
            if (link != null) extra.Add(Ui.Button("کردنەوەی لینک", false, () => App.Open(link.StartsWith("http", StringComparison.OrdinalIgnoreCase) ? link : "https://" + link)), 8);
            if (phone != null) extra.Add(Ui.Button("واتساپ بۆ " + "\u2066+" + phone + "\u2069", false, () => App.Open("https://wa.me/" + phone)), 8);
        }

        public Task Load(GdiBitmap b) { picture?.Dispose(); picture = b; return Read(); }

        async Task Read()
        {
            if (picture == null) return;
            int me = ++turn; status.Text = "دەخوێنرێتەوە…";
            string mode = Store.Get("mode", "all"), lang = Store.Get("lang", "auto"), text = null;
            var copy = (GdiBitmap)picture.Clone();
            try { text = await Task.Run(() => { using (copy) return Reader.Read(copy, mode, lang); }); }
            catch (Exception e) { App.Log(e); }
            if (me != turn) return;
            box.Text = text ?? "";
            if (text == null) status.Text = "هەڵەیەک ڕوویدا، دووبارە هەوڵ بدەوە";
            else if (text.Length == 0) status.Text = mode == "num" ? "هیچ ژمارەیەک نەدۆزرایەوە" : mode == "code" ? "هیچ بارکۆدێک نەدۆزرایەوە" : "هیچ نەدۆزرایەوە، چوارگۆشەکە گەورەتر بکە";
            else { Copy("خوێنرایەوە و کۆپی کرا ✓  ئێستا Ctrl + V دابگرە"); Ui.Beep(); }
        }
    }

    sealed class MainWindow : Window
    {
        readonly StackPanel body = new StackPanel { Margin = new Thickness(22) };

        public MainWindow()
        {
            Title = "کۆپیکار"; Width = 520; Height = Math.Min(760, SystemParameters.WorkArea.Height - 20); MinWidth = 440; MinHeight = 420; Background = Ui.Paper; FontFamily = Ui.Font; FlowDirection = FlowDirection.RightToLeft;
            WindowStartupLocation = WindowStartupLocation.CenterScreen; Icon = App.IconSource(); AllowDrop = true;
            Content = new ScrollViewer { Content = body, VerticalScrollBarVisibility = ScrollBarVisibility.Auto };
            Drop += (s, e) => { if (e.Data.GetData(DataFormats.FileDrop) is string[] f && f.Length > 0) App.Me.ShowFile(f[0]); };
            Closing += (s, e) => { if (!App.Quitting) { e.Cancel = true; Hide(); } };
            IsVisibleChanged += (s, e) => { if (IsVisible) Draw(); };
            Activated += (s, e) => Draw();
        }

        Border Box(Action<StackPanel> fill) { var p = new StackPanel(); fill(p); return new Border { Background = Ui.Card, CornerRadius = new CornerRadius(14), Padding = new Thickness(16), Child = p }; }

        CheckBox Check(string label, bool on, Action<bool> set)
        {
            var c = new CheckBox { Content = Ui.Text(label, 14), IsChecked = on, VerticalContentAlignment = VerticalAlignment.Center };
            c.Click += (s, e) => set(c.IsChecked == true);
            return c;
        }

        public void Draw()
        {
            body.Children.Clear();
            body.Children.Add(Ui.Text("کۆپیکار", 28, true));
            body.Add(Box(p =>
            {
                var b = Ui.Button("سکانی شاشە", true, () => App.Me.Snip(), 18); b.MinHeight = 58;
                p.Children.Add(b);
                p.Add(Ui.Row(Ui.Button("وێنە لە فایل", false, App.Me.PickFile), Ui.Button("وێنەی کۆپیکراو", false, App.Me.FromClipboard)), 8);
                p.Add(Ui.Text(Bubble.HotKeyOk ? "دوگمەی خێرا: Ctrl + Shift + Space" : "دوگمەی خێرا کار ناکات چونکە بەرنامەیەکی تر بەکاری دەهێنێت. دوگمە سەوزەکە بەکاربهێنە.", 13, false, Ui.Muted), 10);
                p.Add(Ui.Text("چی بخوێنێتەوە؟", 14, true), 14); p.Add(Ui.Modes(Draw), 6);
                p.Add(Ui.Text("زمانی نووسین", 14, true), 14); p.Add(Ui.Langs(Draw), 6);
            }), 14);
            body.Add(Box(p =>
            {
                p.Children.Add(Check("دوگمەی سەوزی سەر شاشە", Store.On("bubble"), v => { Store.Set("bubble", v ? "1" : "0"); App.Me.UpdateBubble(); }));
                p.Add(Check("دەنگی توت توت", Store.On("beep"), v => { Store.Set("beep", v ? "1" : "0"); Ui.Beep(); }), 10);
                p.Add(Check("هەڵگرتنی مێژووی کۆپی", Store.On("keep"), v => Store.Set("keep", v ? "1" : "0")), 10);
                p.Add(Check("لەگەڵ Windows بکرێتەوە", Store.Startup, v => Store.Startup = v), 10);
            }), 12);
            var h = Store.History();
            body.Add(Ui.Text("مێژوو", 18, true), 20);
            if (h.Count == 0) body.Add(Ui.Text("ئەوەی سکانی بکەیت لێرە دەمێنێتەوە.", 14, false, Ui.Muted), 6);
            foreach (var t in h.Take(50))
                body.Add(Box(p =>
                {
                    var x = Ui.Text(t.Length > 220 ? t.Substring(0, 220) + "…" : t, 14); x.MaxHeight = 66; x.TextTrimming = TextTrimming.CharacterEllipsis;
                    p.Children.Add(x);
                    var c = Ui.Button("کۆپی", false, () => { }, 13); c.Click += (s, e) => c.Content = Ui.Copy(t) ? "کۆپی کرا ✓" : "کۆپی نەکرا";
                    p.Add(Ui.Row(c, Ui.Button("سڕینەوە", false, () => { var n = Store.History(); n.Remove(t); Store.SaveHistory(n); Draw(); }, 13)), 8);
                }), 8);
            if (h.Count > 0) body.Add(Ui.Button("سڕینەوەی هەموو مێژوو", false, () =>
            {
                if (MessageBox.Show(this, "هەموو مێژووەکە بسڕدرێتەوە؟ ناگەڕێتەوە.", "کۆپیکار", MessageBoxButton.YesNo, MessageBoxImage.Question, MessageBoxResult.No, MessageBoxOptions.RtlReading | MessageBoxOptions.RightAlign) == MessageBoxResult.Yes) { Store.SaveHistory(new string[0]); Draw(); }
            }), 14);
        }
    }
}
