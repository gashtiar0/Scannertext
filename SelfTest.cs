using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Text;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Media;
using System.Windows.Media.Imaging;
using System.Windows.Threading;
using GdiBitmap = System.Drawing.Bitmap;

namespace Kopikar
{
    /// Run by the build on a real Windows machine: reads known pictures and photographs the windows.
    static class SelfTest
    {
        static string dir;
        public static int Run(string to)
        {
            dir = to; Directory.CreateDirectory(dir);
            Store.Dir = Path.Combine(dir, "data");
            var log = new StringBuilder(); int bad = 0;
            void Check(string name, string got, params string[] want)
            {
                bool ok = want.All(got.Contains); if (!ok) bad++;
                log.AppendLine((ok ? "OK   " : "FAIL ") + name + " => " + got.Replace("\r\n", " | "));
            }
            try
            {
                System.Threading.SynchronizationContext.SetSynchronizationContext(new DispatcherSynchronizationContext(Dispatcher.CurrentDispatcher));
                App.Me = new App { ShutdownMode = ShutdownMode.OnExplicitShutdown };
                var w = Stopwatch.StartNew(); Reader.Warm(); log.AppendLine("models " + w.ElapsedMilliseconds + "ms"); w.Restart();
                using (var b = Draw(Brushes.White, Brushes.Black, 16, "گۆڕینی شاشەی ئایفۆن لە دوکانەکەمان", "نرخی مۆبایلەکە پێنج سەد هەزار دینارە", "Samsung Galaxy S24 Ultra 256GB"))
                    Check("text", Reader.Read(b, "text", "auto"), "دوکانەکەمان", "Samsung Galaxy S24 Ultra 256GB");
                log.AppendLine("text took " + w.ElapsedMilliseconds + "ms"); w.Restart();
                using (var b = Draw(Brushes.White, Brushes.Black, 16, "گۆڕینی شاشەی ئایفۆن لە دوکانەکەمان", "نرخی مۆبایلەکە پێنج سەد هەزار دینارە", "Samsung Galaxy S24 Ultra 256GB")) Reader.Read(b, "text", "auto");
                log.AppendLine("second time " + w.ElapsedMilliseconds + "ms");
                using (var b = Draw(Ui.B("#1E1E1E"), Brushes.White, 14, "هەموو ڕۆژێک کراوەین", "Order number 88213"))
                    Check("dark", Reader.Read(b, "text", "auto"), "88213");
                using (var b = Draw(Brushes.White, Brushes.Black, 16, "Price 25,000 IQD", "0750 123 4567", "IMEI: 356938035643809"))
                    Check("numbers", Reader.Read(b, "num", "auto"), "25000", "07501234567", "356938035643809");
                using (var b = Code(ZXing.BarcodeFormat.QR_CODE, "https://example.com/کوردی", 180, 180)) Check("qr", Reader.Read(b, "code", "auto"), "https://example.com/کوردی");
                using (var b = Code(ZXing.BarcodeFormat.EAN_13, "5901234123457", 260, 90)) Check("ean13", Reader.Read(b, "code", "auto"), "5901234123457");
                using (var b = Code(ZXing.BarcodeFormat.CODE_128, "IMEI-356938", 300, 80)) Check("code128", Reader.Read(b, "all", "auto"), "IMEI-356938");

                Store.Remember("0750 123 4567"); Store.Remember("گۆڕینی شاشەی ئایفۆن لە دوکانەکەمان");
                var m = new MainWindow { WindowStartupLocation = WindowStartupLocation.Manual, Left = 0, Top = 0 }; m.Show(); Shot(m, "main");
                var r = new ResultWindow(); r.Show();
                r.Load(Draw(Brushes.White, Brushes.Black, 18, "گۆڕینی شاشەی ئایفۆن لە دوکانەکەمان", "پەیوەندی 0750 123 4567")); Wait(6000); Shot(r, "result");
                var area = System.Windows.Forms.SystemInformation.VirtualScreen;
                var s = new SnipWindow(Draw(Brushes.White, Brushes.Black, 40, "تاقیکردنەوەی شاشە", "5901234123457"), area); s.Show(); s.Mark(new Rect(60, 40, 420, 160)); Shot(s, "snip");
                var u = new Bubble(); u.Show(); Shot(u, "bubble"); log.AppendLine("hotkey " + Bubble.HotKeyOk);
                Check("clipboard", Clipboard.GetText(), "دوکانەکەمان");
            }
            catch (Exception e) { bad++; log.AppendLine("CRASH " + e); }
            File.WriteAllText(Path.Combine(dir, "log.txt"), log.ToString(), Encoding.UTF8);
            return bad;
        }

        static void Wait(int ms) { var f = new DispatcherFrame(); var t = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(ms) }; t.Tick += (s, e) => { t.Stop(); f.Continue = false; }; t.Start(); Dispatcher.PushFrame(f); }

        static void Shot(Window w, string name)
        {
            Wait(700);
            var v = (FrameworkElement)w.Content; var r = new RenderTargetBitmap((int)w.ActualWidth, (int)w.ActualHeight, 96, 96, PixelFormats.Pbgra32);
            r.Render(w); var e = new PngBitmapEncoder(); e.Frames.Add(BitmapFrame.Create(r)); using (var f = File.Create(Path.Combine(dir, name + ".png"))) e.Save(f);
        }

        static GdiBitmap Draw(Brush back, Brush ink, double size, params string[] lines)
        {
            var p = new StackPanel { Background = back };
            foreach (var l in lines) p.Children.Add(new TextBlock { Text = l, FontFamily = Ui.Font, FontSize = size, Foreground = ink, Margin = new Thickness(14, 8, 14, 8),
                FlowDirection = TextTools.MostlyLatin(l) || !l.Any(char.IsLetter) ? FlowDirection.LeftToRight : FlowDirection.RightToLeft });
            p.Measure(new Size(2000, 2000)); p.Arrange(new Rect(p.DesiredSize));
            var r = new RenderTargetBitmap((int)Math.Ceiling(p.ActualWidth), (int)Math.Ceiling(p.ActualHeight), 96, 96, PixelFormats.Pbgra32); r.Render(p);
            var e = new BmpBitmapEncoder(); e.Frames.Add(BitmapFrame.Create(r));
            using (var m = new MemoryStream()) { e.Save(m); using (var g = new GdiBitmap(m)) return new GdiBitmap(g).Clone(new System.Drawing.Rectangle(0, 0, g.Width, g.Height), System.Drawing.Imaging.PixelFormat.Format24bppRgb); }
        }

        static GdiBitmap Code(ZXing.BarcodeFormat f, string text, int w, int h)
        {
            var hints = new Dictionary<ZXing.EncodeHintType, object> { [ZXing.EncodeHintType.CHARACTER_SET] = "UTF-8", [ZXing.EncodeHintType.MARGIN] = 10 };
            var m = new ZXing.MultiFormatWriter().encode(text, f, w, h, hints); var b = new GdiBitmap(m.Width, m.Height, System.Drawing.Imaging.PixelFormat.Format24bppRgb);
            for (int y = 0; y < m.Height; y++) for (int x = 0; x < m.Width; x++) b.SetPixel(x, y, m[x, y] ? System.Drawing.Color.Black : System.Drawing.Color.White);
            return b;
        }
    }
}
