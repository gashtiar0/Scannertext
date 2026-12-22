using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Printing;
using System.Text;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Controls.Primitives;
using System.Windows.Documents;
using System.Windows.Input;
using System.Windows.Markup;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Shapes;
using System.Windows.Threading;
using AForge.Video;
using AForge.Video.DirectShow;
using ZXing;
using GdiBitmap = System.Drawing.Bitmap;
using GdiFormat = System.Drawing.Imaging.PixelFormat;
using Path = System.Windows.Shapes.Path;

namespace Kopikar
{
    abstract class Tool : Window
    {
        protected readonly StackPanel Body = new StackPanel { Margin = new Thickness(18) };
        protected Tool(string title, double width, bool scroll = false)
        {
            Title = title; Width = width; Background = Ui.Paper; FontFamily = Ui.Font; FlowDirection = FlowDirection.RightToLeft; Icon = App.IconSource(); WindowStartupLocation = WindowStartupLocation.CenterScreen;
            if (scroll) { Height = Math.Min(680, SystemParameters.WorkArea.Height - 20); MinWidth = 380; MinHeight = 320; Content = new ScrollViewer { Content = Body, VerticalScrollBarVisibility = ScrollBarVisibility.Auto }; }
            else { SizeToContent = SizeToContent.Height; ResizeMode = ResizeMode.CanMinimize; Content = Body; }
        }
        static readonly Dictionary<Type, Tool> Opened = new Dictionary<Type, Tool>();
        public static T Open<T>(Func<T> make) where T : Tool
        {
            if (!Opened.TryGetValue(typeof(T), out var w)) { w = make(); Opened[typeof(T)] = w; w.Closed += (s, e) => Opened.Remove(typeof(T)); w.Show(); }
            if (w.WindowState == WindowState.Minimized) w.WindowState = WindowState.Normal;
            w.Activate(); return (T)w;
        }
        protected static TextBox Field(string text = "", bool lines = false) => new TextBox { Text = text, FontSize = 15, Padding = new Thickness(9, 7, 9, 7), BorderBrush = Ui.B("#B9CBC4"), AcceptsReturn = lines,
            TextWrapping = lines ? TextWrapping.Wrap : TextWrapping.NoWrap, VerticalScrollBarVisibility = lines ? ScrollBarVisibility.Auto : ScrollBarVisibility.Disabled, Height = lines ? 130 : double.NaN };
        public static CheckBox Many(Action after = null)
        {
            var c = new CheckBox { Content = Ui.Text("سکانی بەردەوام: هەموو سکانێک بخە ناو لیستەکە", 14), IsChecked = Basket.On, VerticalContentAlignment = VerticalAlignment.Center };
            c.Click += (s, e) => { Store.Set("many", c.IsChecked == true ? "1" : "0"); after?.Invoke(); };
            return c;
        }
    }

    sealed class ListWindow : Tool
    {
        readonly StackPanel rows = new StackPanel();
        readonly TextBlock count = Ui.Text("", 14, false, Ui.Muted);
        public ListWindow() : base("لیستی سکان", 440, true)
        {
            Body.Children.Add(Ui.Text("لیستی سکان", 24, true)); Body.Add(Many(), 10); Body.Add(count, 10);
            Body.Add(Ui.Row(Ui.Button("کۆپی هەموو", true, () => { if (Basket.Items.Count > 0) count.Text = Ui.Copy(Basket.All()) ? "هەموو کۆپی کرا ✓" : "کۆپی نەکرا"; }),
                Ui.Button("کۆی ژمارەکان", false, () => new SumWindow(Basket.All()).Show()), Ui.Button("پاککردنەوە", false, () => { if (Basket.Items.Count > 0 && App.Ask("هەموو لیستەکە پاک بکرێتەوە؟")) Basket.Items.Clear(); })), 8);
            Body.Add(rows, 6);
            Basket.Items.CollectionChanged += Changed; Closed += (s, e) => Basket.Items.CollectionChanged -= Changed; Draw();
        }
        void Changed(object s, EventArgs e) => Draw();
        void Draw()
        {
            count.Text = Basket.Items.Count == 0 ? "لیستەکە بەتاڵە. سکانی بەردەوام چالاک بکە و دەست بکە بە سکان." : Basket.Items.Count + " دانە";
            rows.Children.Clear();
            foreach (var i in Basket.Items.Take(300))
            {
                var g = new DockPanel(); var x = Ui.Button("✕", false, () => Basket.Items.Remove(i), 13); x.MinHeight = 30; x.Padding = new Thickness(10, 3, 10, 4); x.ToolTip = "سڕینەوە";
                DockPanel.SetDock(x, Dock.Left); g.Children.Add(x);
                var t = Ui.Text(i.At.ToString("HH:mm"), 12, false, Ui.Muted); t.Margin = new Thickness(10, 7, 10, 0); DockPanel.SetDock(t, Dock.Left); g.Children.Add(t);
                var v = Ui.Text(i.Text, 15); v.VerticalAlignment = VerticalAlignment.Center; g.Children.Add(v);
                rows.Add(new Border { Background = Ui.Card, CornerRadius = new CornerRadius(10), Padding = new Thickness(12, 7, 8, 7), Child = g }, 6);
            }
        }
    }

    sealed class SumWindow : Tool
    {
        public SumWindow(string text) : base("کۆی ژمارەکان", 400, true)
        {
            var list = Money.Amounts(text).Select(v => (v, new CheckBox { IsChecked = true, Content = Ui.Text(Money.Show(v), 17), VerticalContentAlignment = VerticalAlignment.Center })).ToList();
            var total = Ui.Text("", 28, true, Ui.Brand); decimal sum = 0;
            void Add() { sum = list.Where(x => x.Item2.IsChecked == true).Sum(x => x.v); total.Text = "کۆ: " + Money.Show(sum); }
            Body.Children.Add(total); Body.Add(Ui.Text(list.Count == 0 ? "هیچ نرخێک نەدۆزرایەوە." : "ئەگەر ژمارەیەک نرخ نییە، وەک دانە یان کۆی کۆتایی وەسڵەکە، نیشانەکەی لابە.", 13, false, Ui.Muted), 4);
            var b = Ui.Button("کۆپیکردنی کۆ", true, () => { }); b.Click += (s, e) => b.Content = Ui.Copy(sum.ToString(System.Globalization.CultureInfo.InvariantCulture)) ? "کۆپی کرا ✓" : "کۆپی نەکرا"; Body.Add(b, 10);
            foreach (var x in list) { x.Item2.Click += (s, e) => Add(); Body.Add(new Border { Background = Ui.Card, CornerRadius = new CornerRadius(10), Padding = new Thickness(12, 8, 12, 9), Child = x.Item2 }, 6); }
            Add();
        }
    }

    sealed class CameraWindow : Tool
    {
        readonly Image view = new Image { Stretch = Stretch.UniformToFill }; readonly Path corners = new Path { StrokeThickness = 5, Stroke = Brushes.White, StrokeStartLineCap = PenLineCap.Round, StrokeEndLineCap = PenLineCap.Round, StrokeLineJoin = PenLineJoin.Round };
        readonly Line laser = new Line { Stroke = Ui.B("#FF3B30"), StrokeThickness = 2 };
        readonly TextBlock status = Ui.Text("", 14, false, Ui.Muted), found = Ui.Text("", 18, true); readonly StackPanel modes = new StackPanel(); readonly ComboBox pick = new ComboBox { FontSize = 14 };
        VideoCaptureDevice device; volatile bool reading, painting, closed; string last, shown = ""; DateTime seen, textAt;

        public CameraWindow() : base("سکانی کامێرا", 520)
        {
            Topmost = true;
            var g = new Grid { Height = 300, FlowDirection = FlowDirection.LeftToRight, Background = Brushes.Black, ClipToBounds = true }; g.Children.Add(view); g.Children.Add(corners); g.Children.Add(laser); Body.Children.Add(g);
            var q = new StreamGeometry(); double w = 484, h = 300, m = 28, n = 36;
            using (var c = q.Open()) foreach (var (x, y, dx, dy) in new[] { (m, m, n, n), (w - m, m, -n, n), (m, h - m, n, -n), (w - m, h - m, -n, -n) }) { c.BeginFigure(new Point(x + dx, y), false, false); c.LineTo(new Point(x, y), true, true); c.LineTo(new Point(x, y + dy), true, true); }
            corners.Data = q; laser.X1 = m + 12; laser.X2 = w - m - 12;
            var move = new System.Windows.Media.Animation.DoubleAnimation(50, 250, TimeSpan.FromSeconds(1.4)) { AutoReverse = true, RepeatBehavior = System.Windows.Media.Animation.RepeatBehavior.Forever };
            laser.BeginAnimation(Line.Y1Property, move); laser.BeginAnimation(Line.Y2Property, move);
            found.MaxHeight = 96; Body.Add(found, 10); Body.Add(status, 4);
            Body.Add(Ui.Row(Ui.Button("کۆپی", true, () => { if (shown.Length > 0) status.Text = Ui.Copy(shown) ? "کۆپی کرا ✓" : "کۆپی نەکرا"; }), Ui.Button("لیستی سکان", false, () => Open(() => new ListWindow()))), 10);
            Body.Add(Many(), 10); Body.Add(modes, 4); Modes(); Body.Add(pick, 10);
            FilterInfoCollection cams = null; try { cams = new FilterInfoCollection(FilterCategory.VideoInputDevice); } catch (Exception e) { App.Log(e); }
            if (cams == null || cams.Count == 0) { status.Text = "هیچ کامێرایەک نەدۆزرایەوە. وێبکامێک ببەستە، یان «مۆبایل بۆ کۆمپیوتەر» بەکاربهێنە."; pick.Visibility = Visibility.Collapsed; }
            else
            {
                status.Text = "بارکۆد یان نووسینەکە بخە ناو چوار ڕوکنەکە";
                foreach (FilterInfo f in cams) pick.Items.Add(f.Name);
                if (cams.Count == 1) pick.Visibility = Visibility.Collapsed;
                pick.SelectionChanged += (s, e) => Start(cams[pick.SelectedIndex].MonikerString); pick.SelectedIndex = 0;
            }
            Closed += (s, e) => { closed = true; Stop(); };
        }
        void Modes() { modes.Children.Clear(); modes.Add(Ui.Modes(() => { last = null; Modes(); }), 0); }

        void Start(string id)
        {
            Stop();
            try
            {
                device = new VideoCaptureDevice(id);
                var best = device.VideoCapabilities.Where(c => c.FrameSize.Width <= 1920).OrderByDescending(c => c.FrameSize.Width * c.FrameSize.Height).FirstOrDefault();
                if (best != null) device.VideoResolution = best;
                device.NewFrame += (s, e) => Frame(e.Frame);
                device.VideoSourceError += (s, e) => Dispatcher.BeginInvoke(new Action(() => status.Text = "کامێراکە وەستا. ئەپەکانی تری کامێرا دابخە و دووبارە بیکەرەوە."));
                device.Start();
            }
            catch (Exception e) { App.Log(e); status.Text = "کامێراکە نەکرایەوە. ڕەنگە بەرنامەیەکی تر بەکاری بهێنێت."; }
        }
        void Stop() { var d = device; device = null; if (d != null) d.SignalToStop(); }

        /// Called for every camera picture, on the camera's own thread.
        public void Frame(GdiBitmap frame)
        {
            if (closed) return;
            if (!painting)
            {
                painting = true;
                using (var b = frame.Clone(new System.Drawing.Rectangle(0, 0, frame.Width, frame.Height), GdiFormat.Format24bppRgb)) { var s = App.ToSource(b); Dispatcher.BeginInvoke(new Action(() => { view.Source = s; painting = false; })); }
            }
            if (reading) return;
            reading = true;
            // only the part that can be seen between the corners
            double k = Math.Min(frame.Width / 484.0, frame.Height / 300.0); int w = (int)(456 * k), h = (int)(272 * k);
            var cut = frame.Clone(new System.Drawing.Rectangle((frame.Width - w) / 2, (frame.Height - h) / 2, w, h), GdiFormat.Format24bppRgb);
            string mode = Store.Get("mode", "all"), lang = Store.Get("lang", "auto");
            Task.Run(() => { try { using (cut) Look(cut, mode, lang); } catch (Exception e) { App.Log(e); } finally { reading = false; } });
        }

        void Look(GdiBitmap b, string mode, string lang)
        {
            string now = null; bool code = false;
            if (mode == "all" || mode == "code") { now = string.Join("\r\n", Reader.QuickCodes(b)); code = now.Length > 0; }
            if (!code && mode != "code" && (DateTime.UtcNow - textAt).TotalMilliseconds > 500 && !(mode == "all" && (DateTime.UtcNow - seen).TotalSeconds < 4))
            {
                now = Reader.Read(b, mode == "num" ? "num" : "text", lang, 70); textAt = DateTime.UtcNow;
                if (mode != "num" && now.Count(char.IsLetterOrDigit) < 8) now = "";
            }
            else if (!code) return;
            if (now.Length == 0) { last = null; return; }
            bool exact = code || mode == "num", sure = last != null && (exact ? now == last : TextTools.Similar(now, last)); last = now;
            if (!sure) return;
            Dispatcher.BeginInvoke(new Action(() =>
            {
                if (closed) return;
                // the same thing counts again only after it has been away
                bool still = (exact ? now == shown : TextTools.Similar(now, shown)) && (DateTime.UtcNow - seen).TotalMilliseconds < (code ? 1500 : 5000);
                seen = DateTime.UtcNow; if (still) return;
                shown = now; found.Text = now; status.Text = Ui.Copy(now) ? "خوێنرایەوە و کۆپی کرا ✓" : "خوێنرایەوە"; Store.Remember(now); if (Basket.On) Basket.Add(now); Ui.Beep();
                corners.Stroke = Ui.B("#34C759"); var t = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(500) }; t.Tick += (s, e) => { t.Stop(); corners.Stroke = Brushes.White; }; t.Start();
            }));
        }
    }

    sealed class PhoneWindow : Tool
    {
        public readonly PhoneServer Server;
        public PhoneWindow() : base("مۆبایل بۆ کۆمپیوتەر", 440)
        {
            Body.Children.Add(Ui.Text("مۆبایل بۆ کۆمپیوتەر", 24, true));
            Body.Add(Ui.Text("1. مۆبایل و کۆمپیوتەر با لەسەر هەمان Wi-Fi بن.\n2. بە کامێرای مۆبایل ئەم QR ـە سکان بکە.\n3. وێنە بگرە، نووسین یان بارکۆدەکە لێرە دەردەکەوێت.", 15), 8);
            var status = Ui.Text("چاوەڕێی مۆبایلە…", 14, false, Ui.Muted);
            try
            {
                Server = new PhoneServer(); var qr = Codes.Shape(Server.Url, BarcodeFormat.QR_CODE); qr.Width = qr.Height = 230;
                Body.Add(new Border { Background = Brushes.White, Padding = new Thickness(18), CornerRadius = new CornerRadius(12), HorizontalAlignment = HorizontalAlignment.Center, FlowDirection = FlowDirection.LeftToRight, Child = qr }, 14);
                var link = Field(Server.Url); link.IsReadOnly = true; link.FlowDirection = FlowDirection.LeftToRight; Body.Add(link, 12);
                Server.Got += t => Dispatcher.BeginInvoke(new Action(() => { status.Text = "گەیشت و کۆپی کرا ✓"; App.Me.ShowText(t); }));
                Closed += (s, e) => Server.Dispose();
            }
            catch (Exception e) { App.Log(e); status.Text = "نەکرایەوە. ئینتەرنێت یان Wi-Fi ـەکەت بپشکنە."; }
            Body.Add(status, 10); Body.Add(Many(), 10);
            Body.Add(Ui.Text("ئەگەر Windows پرسی، Allow access دابگرە. تەنها کاتێک کار دەکات کە ئەم پەنجەرەیە کراوەیە.", 13, false, Ui.Muted), 10);
        }
    }

    static class Codes
    {
        /// Sharp at any print size, because it is drawn and not a picture.
        public static Path Shape(string text, BarcodeFormat f)
        {
            var hints = new Dictionary<EncodeHintType, object> { [EncodeHintType.CHARACTER_SET] = "UTF-8", [EncodeHintType.MARGIN] = 0 };
            var m = new MultiFormatWriter().encode(text, f, 0, f == BarcodeFormat.QR_CODE ? 0 : 1, hints);
            int x0 = m.Width, x1 = 0; for (int x = 0; x < m.Width; x++) for (int y = 0; y < m.Height; y++) if (m[x, y]) { x0 = Math.Min(x0, x); x1 = Math.Max(x1, x); }
            var g = new StreamGeometry();
            using (var c = g.Open())
                for (int y = 0; y < m.Height; y++)
                    for (int x = x0; x <= x1; x++)
                    {
                        if (!m[x, y]) continue; int e = x; while (e <= x1 && m[e, y]) e++;
                        c.BeginFigure(new Point(x, y), true, true); c.PolyLineTo(new[] { new Point(e, y), new Point(e, y + 1), new Point(x, y + 1) }, false, false); x = e;
                    }
            g.Freeze(); return new Path { Data = g, Fill = Brushes.Black, Stretch = f == BarcodeFormat.QR_CODE ? Stretch.Uniform : Stretch.Fill };
        }
        static int Check(string d) { int s = 0; for (int i = 0; i < 12; i++) s += (d[i] - '0') * (i % 2 == 0 ? 1 : 3); return (10 - s % 10) % 10; }
        public static bool Ean(string s) => s.Length == 13 && s.All(c => c >= '0' && c <= '9') && Check(s) == s[12] - '0';
        /// Numbers starting with 200 are reserved for a shop's own use.
        public static string Next() { int n = int.TryParse(Store.Get("code", "0"), out var v) ? v + 1 : 1; Store.Set("code", n.ToString()); var d = "200" + n.ToString("000000000"); return d + Check(d); }

        const double Mm = 96 / 25.4;
        public static FrameworkElement Label(string code, bool qr, string name, string price, double w, double h)
        {
            double u = h * Mm; var g = new Grid { Width = w * Mm, Height = u, Background = Brushes.White, FlowDirection = FlowDirection.LeftToRight };
            var p = new DockPanel { Margin = new Thickness(w * Mm * .07, u * .05, w * Mm * .07, u * .05) }; g.Children.Add(p);
            void Line(string s, double size, bool bold, Dock d) { if (string.IsNullOrWhiteSpace(s)) return; var t = new TextBlock { Text = s, FontFamily = Ui.Font, FontSize = u * size, FontWeight = bold ? FontWeights.Bold : FontWeights.Normal, Foreground = Brushes.Black, FlowDirection = s.Any(c => c >= '\u0600' && c <= '\u06FF') ? FlowDirection.RightToLeft : FlowDirection.LeftToRight, TextAlignment = TextAlignment.Center, TextTrimming = TextTrimming.CharacterEllipsis }; DockPanel.SetDock(t, d); p.Children.Add(t); }
            Line(name, .13, true, Dock.Top); Line(price, .15, true, Dock.Bottom); if (!qr) Line(code, .1, false, Dock.Bottom);
            var s1 = Shape(code, qr ? BarcodeFormat.QR_CODE : Ean(code) ? BarcodeFormat.EAN_13 : BarcodeFormat.CODE_128); s1.Margin = new Thickness(0, u * .02, 0, u * .02); p.Children.Add(s1); return g;
        }
        static readonly (string name, double w, double h)[] sizes = { ("لەیبڵی 40×30", 40, 30), ("لەیبڵی 50×30", 50, 30), ("لەیبڵی 58×40", 58, 40), ("لاپەڕەی A4 (24 دانە)", 70, 37.125) };
        public static string[] Sizes => sizes.Select(s => s.name).ToArray();
        public static (double w, double h) Size(int i) => (sizes[i].w, sizes[i].h);
        public static FixedDocument Pages(Func<FrameworkElement> make, int size, int copies)
        {
            bool a4 = size == 3; double pw = (a4 ? 210 : sizes[size].w) * Mm, ph = (a4 ? 297 : sizes[size].h) * Mm; int per = a4 ? 24 : 1; var doc = new FixedDocument(); doc.DocumentPaginator.PageSize = new Size(pw, ph);
            for (int i = 0; i < copies; i += per)
            {
                var page = new FixedPage { Width = pw, Height = ph, Background = Brushes.White };
                if (!a4) page.Children.Add(make());
                else { var u = new UniformGrid { Columns = 3, Rows = 8, Width = pw, Height = ph }; for (int k = 0; k < Math.Min(per, copies - i); k++) u.Children.Add(make()); page.Children.Add(u); }
                var c = new PageContent(); ((IAddChild)c).AddChild(page); doc.Pages.Add(c);
            }
            return doc;
        }
        public static RenderTargetBitmap Picture(FrameworkElement e, double k = 1)
        {
            e.Measure(new Size(double.PositiveInfinity, double.PositiveInfinity)); e.Arrange(new Rect(e.DesiredSize)); e.UpdateLayout();
            var b = new RenderTargetBitmap((int)Math.Ceiling(e.ActualWidth * k), (int)Math.Ceiling(e.ActualHeight * k), 96 * k, 96 * k, PixelFormats.Pbgra32); b.Render(e); return b;
        }
        public static void Save(BitmapSource b, string file) { var e = new PngBitmapEncoder(); e.Frames.Add(BitmapFrame.Create(b)); using (var f = File.Create(file)) e.Save(f); }
    }

    sealed class CodeWindow : Tool
    {
        readonly TextBox code = Field(), name = Field(), price = Field(), copies = Field("1"); readonly ComboBox size = new ComboBox { FontSize = 14 }; readonly Border preview = new Border { Background = Ui.B("#C9D6D1"), Padding = new Thickness(16), CornerRadius = new CornerRadius(12), FlowDirection = FlowDirection.LeftToRight };
        readonly StackPanel kind = new StackPanel(); readonly TextBlock status = Ui.Text("", 14, false, Ui.Muted);
        static bool Qr => Store.Get("codekind", "bar") == "qr";
        public CodeWindow() : base("دروستکردنی بارکۆد", 460)
        {
            code.FlowDirection = FlowDirection.LeftToRight; copies.FlowDirection = FlowDirection.LeftToRight; foreach (var s in Codes.Sizes) size.Items.Add(s); size.SelectedIndex = 0;
            Body.Children.Add(Ui.Text("دروستکردنی بارکۆد", 24, true)); Body.Add(kind, 10); Kind();
            var g = new DockPanel(); var b = Ui.Button("ژمارەی نوێ", false, () => code.Text = Codes.Next(), 13); b.Margin = new Thickness(0, 0, 8, 0); DockPanel.SetDock(b, Dock.Left); g.Children.Add(b); g.Children.Add(code);
            Body.Add(Ui.Text("ژمارە، لینک یان نووسین", 14, true), 12); Body.Add(g, 4);
            Body.Add(Ui.Row(Ui.Text("ناوی کاڵا", 14, true), Ui.Text("نرخ", 14, true)), 10); Body.Add(Ui.Row(name, price), 4);
            Body.Add(Ui.Row(Ui.Text("قەبارە", 14, true), Ui.Text("چەند دانە", 14, true)), 10); Body.Add(Ui.Row(size, copies), 4);
            Body.Add(preview, 14); Body.Add(status, 8);
            Body.Add(Ui.Row(Ui.Button("چاپکردن", true, Print), Ui.Button("پاشەکەوت", false, Save), Ui.Button("کۆپی وێنە", false, () => { if (Ready()) status.Text = Ui.CopyPicture(Codes.Picture(Make(), 3)) ? "وێنەکە کۆپی کرا ✓" : "کۆپی نەکرا"; })), 8);
            foreach (var t in new[] { code, name, price }) t.TextChanged += (s, e) => Draw(); size.SelectionChanged += (s, e) => Draw(); Draw();
        }
        public void Fill(string c, string n, string p) { code.Text = c; name.Text = n; price.Text = p; }
        void Kind() { kind.Children.Clear(); kind.Add(Ui.Choices("codekind", "bar", new[] { ("bar", "بارکۆد"), ("qr", "QR") }, () => { Kind(); Draw(); }), 0); }
        FrameworkElement Make() { var (w, h) = Codes.Size(size.SelectedIndex); return Codes.Label(code.Text.Trim(), Qr, name.Text.Trim(), price.Text.Trim(), w, h); }
        bool Ready() { if (code.Text.Trim().Length == 0) { status.Text = "سەرەتا ژمارە یان نووسینێک بنووسە"; return false; } try { Make(); return true; } catch (Exception) { status.Text = Qr ? "نووسینەکە زۆر درێژە" : "بارکۆد تەنها ژمارە و پیتی ئینگلیزی وەردەگرێت. بۆ کوردی QR هەڵبژێرە."; return false; } }
        void Draw() { if (preview == null) return; status.Text = ""; preview.Child = null; if (code.Text.Trim().Length > 0 && Ready()) { var m = Make(); m.HorizontalAlignment = HorizontalAlignment.Center; preview.Child = m; } preview.Visibility = preview.Child == null ? Visibility.Collapsed : Visibility.Visible; }
        void Save() { if (!Ready()) return; var d = new Microsoft.Win32.SaveFileDialog { Filter = "PNG|*.png", FileName = "barcode.png" }; if (d.ShowDialog() == true) { Codes.Save(Codes.Picture(Make(), 4), d.FileName); status.Text = "پاشەکەوت کرا ✓"; } }
        void Print()
        {
            if (!Ready()) return; if (!int.TryParse(TextTools.LatinDigits(copies.Text.Trim()), out int n) || n < 1 || n > 1000) { status.Text = "ژمارەی دانە لە 1 تا 1000 بنووسە"; return; }
            try
            {
                var d = new PrintDialog(); if (d.ShowDialog() != true) return; var doc = Codes.Pages(Make, size.SelectedIndex, n); var s = doc.DocumentPaginator.PageSize;
                d.PrintTicket.PageMediaSize = size.SelectedIndex == 3 ? new PageMediaSize(PageMediaSizeName.ISOA4) : new PageMediaSize(s.Width, s.Height); d.PrintDocument(doc.DocumentPaginator, "Kopikar"); status.Text = "نێردرا بۆ چاپکەر ✓";
            }
            catch (Exception e) { App.Log(e); status.Text = "چاپ نەکرا. چاپکەرەکە بپشکنە."; }
        }
    }

    sealed class TranslateWindow : Tool
    {
        readonly TextBox from = Field("", true), to = Field("", true); readonly StackPanel langs = new StackPanel(); readonly TextBlock status = Ui.Text("نووسینەکە بۆ Google دەنێردرێت، بۆیە زانیاری نهێنی مەنێرە.", 13, false, Ui.Muted); int turn;
        public TranslateWindow(string text) : base("وەرگێڕان", 500)
        {
            Body.Children.Add(Ui.Text("وەرگێڕان", 24, true)); from.Text = text ?? ""; Body.Add(from, 10); Body.Add(langs, 10); Langs(); Body.Add(Ui.Button("وەریبگێڕە", true, () => _ = Go()), 8); Body.Add(to, 10); Body.Add(status, 6);
            Body.Add(Ui.Row(Ui.Button("کۆپی", false, () => { if (to.Text.Length > 0) status.Text = Ui.Copy(to.Text) ? "کۆپی کرا ✓" : "کۆپی نەکرا"; }), Ui.Button("کردنەوە لە Google", false, () => App.Open("https://translate.google.com/?sl=auto&tl=" + Target + "&text=" + Uri.EscapeDataString(from.Text.Length > 1500 ? from.Text.Substring(0, 1500) : from.Text)))), 8);
        }
        static string Target => Store.Get("to", "ckb");
        void Langs() { langs.Children.Clear(); langs.Add(Ui.Choices("to", "ckb", new[] { ("ckb", "بۆ کوردی"), ("ar", "بۆ عەرەبی"), ("en", "بۆ ئینگلیزی") }, () => { Langs(); if (to.Text.Length > 0) _ = Go(); }), 0); }
        public void Set(string t) { from.Text = t; }
        async Task Go()
        {
            var t = from.Text.Trim(); if (t.Length == 0) return; if (t.Length > 5000) { status.Text = "زۆر درێژە، با لە 5000 پیت کەمتر بێت"; return; }
            int me = ++turn; status.Text = "وەردەگێڕدرێت…"; string r = null; try { r = await Translator.Run(t, Target); } catch (Exception e) { App.Log(e); }
            if (me != turn) return; if (r == null) status.Text = "وەرنەگێڕدرا. ئینتەرنێت بپشکنە، یان «کردنەوە لە Google» دابگرە."; else { to.Text = r; status.Text = "تەواو بوو ✓"; }
        }
    }

    sealed class BatchWindow : Tool
    {
        readonly TextBox output = Field("", true); readonly TextBlock status = Ui.Text("چەند وێنەیەک یان فۆڵدەرێک هەڵبژێرە.", 14, false, Ui.Muted); readonly ProgressBar bar = new ProgressBar { Height = 8, Foreground = Ui.Brand }; bool busy, stop;
        static readonly string[] Types = { ".png", ".jpg", ".jpeg", ".bmp", ".gif", ".tif", ".tiff" };
        public BatchWindow() : base("کۆمەڵە وێنە", 540)
        {
            output.Height = 280; Body.Children.Add(Ui.Text("سکانی کۆمەڵێک وێنە", 24, true));
            Body.Add(Ui.Row(Ui.Button("هەڵبژاردنی وێنەکان", true, () => { var d = new Microsoft.Win32.OpenFileDialog { Multiselect = true, Filter = "وێنە|" + string.Join(";", Types.Select(t => "*" + t)) }; if (d.ShowDialog() == true) _ = Go(d.FileNames); }),
                Ui.Button("هەڵبژاردنی فۆڵدەر", false, () => { using (var d = new System.Windows.Forms.FolderBrowserDialog()) if (d.ShowDialog() == System.Windows.Forms.DialogResult.OK) try { _ = Go(Directory.GetFiles(d.SelectedPath)); } catch (Exception e) when (e is IOException || e is UnauthorizedAccessException) { status.Text = "ئەم فۆڵدەرە ناکرێتەوە"; } })), 10);
            Body.Add(status, 10); Body.Add(bar, 6); Body.Add(output, 10);
            Body.Add(Ui.Row(Ui.Button("کۆپی هەموو", false, () => { if (output.Text.Length > 0) status.Text = Ui.Copy(output.Text) ? "کۆپی کرا ✓" : "کۆپی نەکرا"; }), Ui.Button("پاشەکەوت", false, () =>
            { if (output.Text.Length == 0) return; var d = new Microsoft.Win32.SaveFileDialog { Filter = "Text|*.txt", FileName = "scan.txt" }; if (d.ShowDialog() == true) { File.WriteAllText(d.FileName, output.Text, new UTF8Encoding(true)); status.Text = "پاشەکەوت کرا ✓"; } }), Ui.Button("وەستاندن", false, () => stop = true)), 8);
            Closed += (s, e) => stop = true;
        }
        public async Task<string> Go(string[] files)
        {
            if (busy) return output.Text; busy = true; stop = false; files = files.Where(f => Types.Contains(System.IO.Path.GetExtension(f).ToLowerInvariant())).OrderBy(f => f).ToArray(); bar.Maximum = Math.Max(1, files.Length); output.Clear(); int bad = 0, n = 0; string mode = Store.Get("mode", "all"), lang = Store.Get("lang", "auto");
            foreach (var f in files)
            {
                if (stop) break; bar.Value = n; status.Text = (n + 1) + " لە " + files.Length; string t = null;
                try { t = await Task.Run(() => { using (var m = new MemoryStream(File.ReadAllBytes(f))) using (var i = new GdiBitmap(m)) using (var b = new GdiBitmap(i)) return Reader.Read(b, mode, lang); }); } catch (Exception e) { App.Log(e); bad++; }
                output.AppendText("[" + System.IO.Path.GetFileName(f) + "]\r\n" + (t == null ? "نەکرایەوە" : t.Length == 0 ? "هیچ نەدۆزرایەوە" : t) + "\r\n\r\n"); n++;
            }
            bar.Value = n; busy = false; status.Text = files.Length == 0 ? "هیچ وێنەیەک نەدۆزرایەوە" : n + " وێنە خوێنرایەوە" + (bad > 0 ? "، " + bad + " نەکرایەوە" : ""); return output.Text;
        }
    }

    /// Arrows, boxes, words and solid covers on a picture.
    sealed class MarkWindow : Window
    {
        readonly Canvas canvas; readonly Grid paper; readonly StackPanel tools = new StackPanel(); readonly TextBlock status = Ui.Text("", 14, false, Ui.Muted); string tool = "arrow"; Point from; Shape now; readonly int w, h; Brush Red = Ui.B("#E11D48");
        public MarkWindow(GdiBitmap b)
        {
            w = b.Width; h = b.Height; Title = "نیشانەکردن"; Background = Ui.Paper; FontFamily = Ui.Font; FlowDirection = FlowDirection.RightToLeft; Icon = App.IconSource(); WindowStartupLocation = WindowStartupLocation.CenterScreen;
            Width = Math.Min(SystemParameters.WorkArea.Width - 40, Math.Max(700, w + 60)); Height = Math.Min(SystemParameters.WorkArea.Height - 40, Math.Max(420, h + 190)); MinWidth = 640; MinHeight = 360;
            canvas = new Canvas { Width = w, Height = h, Background = Brushes.Transparent, ClipToBounds = true, Cursor = Cursors.Cross }; paper = new Grid { Width = w, Height = h, FlowDirection = FlowDirection.LeftToRight };
            using (b) paper.Children.Add(new Image { Source = App.ToSource(b), Stretch = Stretch.Fill }); paper.Children.Add(canvas);
            var d = new DockPanel { Margin = new Thickness(14) }; DockPanel.SetDock(tools, Dock.Top); d.Children.Add(tools); DockPanel.SetDock(status, Dock.Bottom); d.Children.Add(status); d.Children.Add(new Viewbox { Child = paper, Stretch = Stretch.Uniform, StretchDirection = StretchDirection.DownOnly, Margin = new Thickness(0, 10, 0, 6) }); Content = d; Tools();
            canvas.MouseLeftButtonDown += Down; canvas.MouseMove += (s, e) => { if (now != null) Shape(from, e.GetPosition(canvas)); };
            canvas.MouseLeftButtonUp += (s, e) => { canvas.ReleaseMouseCapture(); if (now != null && (e.GetPosition(canvas) - from).Length < 4) canvas.Children.Remove(now); now = null; };
            KeyDown += (s, e) => { if (e.Key == Key.Z && Keyboard.Modifiers == ModifierKeys.Control) Undo(); };
        }
        void Tools()
        {
            tools.Children.Clear(); Button T(string id, string l) => Ui.Button(l, tool == id, () => { tool = id; Tools(); }, 13);
            tools.Add(Ui.Row(T("arrow", "تیر"), T("box", "چوارگۆشە"), T("pen", "قەڵەم"), T("text", "نووسین"), T("cover", "شاردنەوە")), 0);
            tools.Add(Ui.Row(Ui.Button("گەڕانەوە", false, Undo, 13), Ui.Button("کۆپی وێنە", true, () => status.Text = Ui.CopyPicture(Picture()) ? "وێنەکە کۆپی کرا ✓" : "کۆپی نەکرا", 13), Ui.Button("پاشەکەوت", true, () => { var d = new Microsoft.Win32.SaveFileDialog { Filter = "PNG|*.png", FileName = "screen.png" }; if (d.ShowDialog() == true) { Codes.Save(Picture(), d.FileName); status.Text = "پاشەکەوت کرا ✓"; } }, 13)), 8);
        }
        void Undo() { if (canvas.Children.Count > 0) canvas.Children.RemoveAt(canvas.Children.Count - 1); }
        void Down(object s, MouseButtonEventArgs e)
        {
            if (e.OriginalSource != canvas && !(e.OriginalSource is Shape)) return; from = e.GetPosition(canvas);
            if (tool == "text")
            {
                e.Handled = true; var t = new TextBox { FontSize = Math.Max(18, h / 28.0), FontWeight = FontWeights.Bold, Foreground = Red, Background = Ui.B("#E6FFFFFF"), BorderThickness = new Thickness(0), Padding = new Thickness(6, 2, 6, 4), MinWidth = 40, FlowDirection = FlowDirection.RightToLeft, FontFamily = Ui.Font };
                Canvas.SetLeft(t, from.X); Canvas.SetTop(t, from.Y); canvas.Children.Add(t); t.LostFocus += (x, y) => { if (t.Text.Trim().Length == 0) canvas.Children.Remove(t); }; Dispatcher.BeginInvoke(new Action(() => t.Focus())); return;
            }
            Begin(tool, from); canvas.CaptureMouse();
        }
        void Begin(string t, Point p) { tool = t; from = p; now = t == "pen" ? new Polyline { Stroke = Red, StrokeThickness = 4, StrokeLineJoin = PenLineJoin.Round, Points = { p } } : t == "cover" ? new Path { Fill = Brushes.Black } : (Shape)new Path { Stroke = Red, StrokeThickness = 4, StrokeStartLineCap = PenLineCap.Round, StrokeEndLineCap = PenLineCap.Round, StrokeLineJoin = PenLineJoin.Round }; canvas.Children.Add(now); }
        void Shape(Point a, Point b)
        {
            if (now is Polyline p) { p.Points.Add(b); return; }
            var path = (Path)now; if (tool != "arrow") { path.Data = new RectangleGeometry(new Rect(a, b)); return; }
            var v = b - a; if (v.Length < 1) return; v.Normalize(); var n = new Vector(-v.Y, v.X); double k = 20; var g = new StreamGeometry();
            using (var c = g.Open()) { c.BeginFigure(a, false, false); c.LineTo(b, true, true); c.BeginFigure(b - v * k + n * k * .6, false, false); c.LineTo(b, true, true); c.LineTo(b - v * k - n * k * .6, true, true); } path.Data = g;
        }
        public void Draw(string t, Point a, Point b) { Begin(t, a); Shape(a, b); now = null; }
        public RenderTargetBitmap Picture() { Keyboard.ClearFocus(); var v = new DrawingVisual(); using (var c = v.RenderOpen()) c.DrawRectangle(new VisualBrush(paper) { Viewbox = new Rect(0, 0, w, h), ViewboxUnits = BrushMappingMode.Absolute, Stretch = Stretch.Fill }, null, new Rect(0, 0, w, h)); var r = new RenderTargetBitmap(w, h, 96, 96, PixelFormats.Pbgra32); r.Render(v); return r; }
    }
}
