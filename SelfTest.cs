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
using System.Windows.Automation;
using GdiBitmap = System.Drawing.Bitmap;
using Image = System.Windows.Controls.Image;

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
                File.WriteAllText(Path.Combine(dir, "log.txt"), log.ToString(), Encoding.UTF8);
            }
            AppDomain.CurrentDomain.UnhandledException += (x, e) => { log.AppendLine("CRASH " + e.ExceptionObject); File.WriteAllText(Path.Combine(dir, "log.txt"), log.ToString(), Encoding.UTF8); };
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
                foreach (var size in new[] { 11, 24, 36, 60 })
                    using (var b = Draw(Brushes.White, Brushes.Black, size, "نرخی مۆبایلەکە پێنج سەد هەزار دینارە")) Check("one line " + size, Reader.Read(b, "text", "auto"), "مۆبایلەکە", "سەد هەزار دینارە");
                using (var b = Draw(Brushes.White, Brushes.Black, 13, Enumerable.Range(1, 12).Select(n => n % 2 == 0 ? "گۆڕینی شاشەی ئایفۆن لە دوکانەکەمان" : "Invoice line number " + (n * 111)).ToArray())) Check("page", Reader.Read(b, "text", "auto"), "111", "1221", "گۆڕینی شاشەی");
                w.Restart();
                using (var b = Draw(Ui.B("#1E1E1E"), Brushes.White, 14, "هەموو ڕۆژێک کراوەین", "Order number 88213"))
                    Check("dark", Reader.Read(b, "text", "auto"), "88213", "کراوەین");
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
                var s = new SnipWindow(Draw(Brushes.White, Brushes.Black, 40, "تاقیکردنەوەی شاشە", "5901234123457"), area, c => { }); s.Show(); s.Mark(new Rect(60, 40, 420, 160)); Shot(s, "snip");
                var u = new Bubble(); u.Show(); Shot(u, "bubble"); log.AppendLine("hotkey " + Bubble.HotKeyOk);
                Check("clipboard", Clipboard.GetText(), "دوکانەکەمان"); s.Close(); r.Close();
                More(Check, log);
            }
            catch (Exception e) { bad++; log.AppendLine("CRASH " + e); }
            File.WriteAllText(Path.Combine(dir, "log.txt"), log.ToString(), Encoding.UTF8);
            return bad;
        }

        static void Until(Task t) { var f = new DispatcherFrame(); t.ContinueWith(x => f.Continue = false); if (!t.IsCompleted) Dispatcher.PushFrame(f); }

        delegate void Checker(string name, string got, params string[] want);
        static void More(Checker Check, StringBuilder log)
        {
            // history: search order and pins
            var h = Store.History(); h[1].Pin = true; Store.SaveHistory(h); Store.Remember("نوێ"); Check("pins", string.Join("|", Store.History().Select(x => (x.Pin ? "*" : "") + x.Text)), "*", "نوێ");
            // sums
            Check("amounts", string.Join("|", Money.Amounts("کەیس 5,000\r\nشاشە ٤٥٬٠٠٠\r\n0750 123 4567\r\n22/12/2026\r\nSN 88213-4471\r\n12.5")), "5000|45000|12.5");
            var sum = new SumWindow("5,000\n45,000\n12,500"); sum.Show(); Shot(sum, "sum"); sum.Close();
            // camera pipeline, fed with pictures as if from a webcam
            Store.Set("many", "1"); Store.Set("mode", "all"); var cam = new CameraWindow(); cam.Show(); Wait(300);
            void Feed(GdiBitmap what, int times) { using (what) using (var f = new GdiBitmap(1280, 720)) { using (var g = System.Drawing.Graphics.FromImage(f)) { g.Clear(System.Drawing.Color.White); g.DrawImageUnscaled(what, (1280 - what.Width) / 2, (720 - what.Height) / 2); } for (int i = 0; i < times; i++) { cam.Frame(f); Wait(300); } } }
            Feed(Code(ZXing.BarcodeFormat.EAN_13, "5901234123457", 380, 160), 8); Feed(Code(ZXing.BarcodeFormat.QR_CODE, "SECOND", 260, 260), 8); Shot(cam, "camera");
            Check("camera list", Basket.All().Replace("\r\n", ",") + " #" + Basket.Items.Count, "5901234123457,SECOND #2"); cam.Close();
            var lw = new ListWindow(); lw.Show(); Shot(lw, "list"); lw.Close();
            // own barcodes must be readable again
            string a = Codes.Next(), b = Codes.Next(); Check("own number", a + " " + b + " " + (Codes.Ean(a) && a != b), "True");
            foreach (var (code, qr) in new[] { (a, false), ("ABC-77", false), ("گۆشی نوێ", true) })
                using (var m = new MemoryStream()) { var e = new PngBitmapEncoder(); e.Frames.Add(BitmapFrame.Create(Codes.Picture(Codes.Label(code, qr, "کەیسی ئایفۆن", "5,000", 40, 30), 3))); e.Save(m); using (var g = new GdiBitmap(m)) Check("label", Reader.Read(g, "code", "auto"), code); }
            Check("print pages", Codes.Pages(() => Codes.Label(a, false, "x", "1", 70, 37.125), 3, 25).Pages.Count + " " + Codes.Pages(() => Codes.Label(a, false, "x", "1", 40, 30), 0, 3).Pages.Count, "2 3");
            var cw = new CodeWindow(); cw.Show(); cw.Fill(a, "کەیسی ئایفۆن", "5,000 دینار"); Shot(cw, "code"); cw.Close();
            // phone page over real network calls
            Reader.Warm(); var pw = new PhoneWindow(); pw.Show(); Shot(pw, "phone"); var url = pw.Server.Url; string page = null, sent = null, wrong = null, words = null;
            byte[] photo; using (var d = Draw(Brushes.White, Brushes.Black, 24, "نرخی مۆبایلەکە پێنج سەد هەزار دینارە")) using (var m = new MemoryStream()) { d.Save(m, System.Drawing.Imaging.ImageFormat.Jpeg); photo = m.ToArray(); }
            Until(Task.Run(async () =>
            {
                page = await Net.Http.GetStringAsync(url); sent = await (await Net.Http.PostAsync(url + "/photo", new System.Net.Http.ByteArrayContent(photo))).Content.ReadAsStringAsync();
                words = await (await Net.Http.PostAsync(url + "/text", new System.Net.Http.StringContent("سڵاو 123"))).Content.ReadAsStringAsync(); wrong = ((int)(await Net.Http.GetAsync(url.Substring(0, url.LastIndexOf('/')) + "/nokey")).StatusCode).ToString();
            }));
            Check("phone page", page.Length + page.Substring(0, 60), "ckb"); Check("phone photo", sent, "دینارە"); Check("phone text", words, "سڵاو 123"); Check("phone without key", wrong, "404"); Wait(500); Check("phone arrives", Clipboard.GetText(), "سڵاو 123"); pw.Close();
            // many pictures
            var folder = Path.Combine(dir, "data", "many"); Directory.CreateDirectory(folder); using (var d = Draw(Brushes.White, Brushes.Black, 24, "First 111")) d.Save(Path.Combine(folder, "a.png")); using (var d = Draw(Brushes.White, Brushes.Black, 24, "Second 222")) d.Save(Path.Combine(folder, "b.png")); File.WriteAllText(Path.Combine(folder, "c.png"), "broken");
            var bw = new BatchWindow(); bw.Show(); var job = bw.Go(Directory.GetFiles(folder)); Until(job); Check("batch", job.Result, "a.png", "First 111", "Second 222", "نەکرایەوە"); Shot(bw, "batch"); bw.Close();
            // marks
            var mw = new MarkWindow(Draw(Brushes.White, Brushes.Black, 30, "گۆڕینی شاشەی ئایفۆن", "نهێنی 123456")); mw.Show(); Wait(300); mw.Draw("arrow", new Point(20, 90), new Point(120, 40)); mw.Draw("box", new Point(130, 6), new Point(300, 50)); mw.Draw("cover", new Point(0, 62), new Point(200, 110)); Wait(200); Codes.Save(mw.Picture(), Path.Combine(dir, "marked.png")); Shot(mw, "mark"); mw.Close();
            Voice(Check, log); Hands(Check, log);
            // internet: reported, but an outage must not stop a build
            var tr = Task.Run(async () => await Translator.Run("The screen is broken", "ckb")); try { Until(tr); log.AppendLine("translate => " + tr.Result); } catch (Exception e) { log.AppendLine("translate failed " + e.GetBaseException().Message); }
            var up = Task.Run(async () => { var n = await Updater.Newest(); return n.Version + " " + new FileInfo(await Updater.Download(n)).Length; }); try { Until(up); log.AppendLine("update => " + up.Result + " mine " + Updater.Mine); } catch (Exception e) { log.AppendLine("update failed " + e.GetBaseException().Message); }
        }

        static void Hands(Checker Check, StringBuilder log)
        {
            string T(string t) { var d = Control.Think(t).First(); return (d.Score >= .8 ? "" : "UNSURE ") + d.Say + (d.Ask ? " (ask)" : "") + " " + d.Score.ToString("0.00"); }
            foreach (var (say, want) in new[] { ("یوتیوب بکەرەوە", "کردنەوەی YouTube"), ("یوتیوب بکەوە", "کردنەوەی YouTube"), ("يوتوب بكەرەوه", "کردنەوەی YouTube"), ("واتساپ بکەرەوە", "کردنەوەی WhatsApp"), ("ئێکسڵ بکەرەوە", "کردنەوەی Excel"), ("لە یوتیوب بگەڕێ بۆ قورئانی پیرۆز", "گەڕان لە YouTube: قورئانی پیرۆز"), ("سێرچی نرخی ئایفۆن بکە", "گەڕان لە Google: نرخی ئایفۆن"), ("لە یوتیوب سیرچی گۆرانی کوردی بکە", "گەڕان لە YouTube: گۆرانی کوردی"),
                ("دایبخە", "داخستن"), ("ئەوە قەپات بکە", "داخستن"), ("تابەکە دابخە", "داخستنی تاب"), ("پەنجەرەکە دابخە", "داخستنی پەنجەرە"), ("یوتیوب دابخە", "داخستنی YouTube"), ("بڕۆ خوارەوە", "خوارەوە"), ("برۆ خوارەوە", "خوارەوە"), ("بڕۆ سەرەوە", "سەرەوە"), ("بگەڕێوە", "گەڕانەوە"), ("دەنگ بەرز بکە", "دەنگ بەرزتر"), ("دەنگ نزم بکە", "دەنگ نزمتر"), ("بیوەستێنە", "وەستان"), ("تابی نوێ", "تابی نوێ"), ("ژمارەکان", "ژمارەکان"),
                ("بنووسە سڵاو چۆنی", "نووسین: سڵاو چۆنی"), ("کۆپی بکە", "کۆپی"), ("پەیست بکە", "پەیست"), ("سەیڤ بکە", "پاشەکەوت"), ("کۆمپیوتەرەکە بکوژێنەوە", "(ask)"), ("ئەحمەد بیست هەزار قەرز", "دوکان"), ("کامێرا بکەرەوە", "دوکان"), ("گوێ مەگرە", "وەستانی گوێگرتن") })
            { var got = T(say); Check("do " + say, got, want); if (got.StartsWith("UNSURE")) Check("do " + say, got, "SURE ENOUGH"); }
            foreach (var chat in new[] { "سڵاو چۆنی باشی کاکە", "ئەو مۆبایلە بە چەندە", "شاشەکەی شکاوە و باتریشی خراپە", "سبەی وەرەوە بۆ وەرگرتنەوەی", "نرخەکەی گرانە کاکە گیان", "دوێنێ لە بازاڕ بووم لەگەڵ هاوڕێکانم" }) { var d = Control.Think(chat).First(); Check("chat " + chat, d.Score < .8 ? "ignored " + d.Score.ToString("0.00") : "WOULD DO " + d.Say, "ignored"); }
            Check("name", HandsFree.Called("کۆپیکار یوتیوب بکەرەوە") + "|" + HandsFree.Called("كوپی کار دایبخە") + "|" + (HandsFree.Called("سڵاو چۆنی") == null), "یوتیوب بکەرەوە|دایبخە|True");
            Check("numbers", Control.Number("دوازدە") + " " + Control.Number("بیست و سێ") + " " + Control.Number("٧") + " " + Control.Number("سڵاو"), "12 23 7 0"); Check("yes no", Control.Says("بەڵێ", Control.Yes) + " " + Control.Says("ئەوە مەکە", Control.No) + " " + Control.Says("یوتیوب بکەرەوە", Control.Yes), "True True False");
            Control.Learn("یتب کەوە", "یوتیوب بکەرەوە"); Check("learned", T("یتب کەوە"), "YouTube 1.00");
            // endless microphone: two sentences with silence between
            var said = new List<int>(); using (var e = new Ears()) { e.Said += a => said.Add(a.Length); var rnd = new Random(1); byte[] Part(double v) { var b = new byte[1600]; for (int i = 0; i < 800; i++) BitConverter.GetBytes((short)((rnd.NextDouble() * 2 - 1) * v * 32767)).CopyTo(b, i * 2); return b; } for (int r = 0; r < 2; r++) { for (int i = 0; i < 30; i++) e.Take(Part(.001), 1600); for (int i = 0; i < 24; i++) e.Take(Part(.3), 1600); } for (int i = 0; i < 30; i++) e.Take(Part(.001), 1600); } Check("sentences", said.Count.ToString(), "2");
            // a real program: type, count its buttons, click by number, close
            var file = Path.Combine(dir, "data", "note.txt"); File.WriteAllText(file, ""); var np = Process.Start(new ProcessStartInfo("notepad.exe", "\"" + file + "\"") { UseShellExecute = true }); Desk.Watch(); for (int i = 0; i < 40 && Desk.Title(Desk.Target).IndexOf("note", StringComparison.OrdinalIgnoreCase) < 0; i++) Wait(300);
            log.AppendLine("front: " + Desk.Title(Desk.Target)); HandsFree.Obey("کۆپیکار بنووسە سڵاو چۆنی"); Wait(900); HandsFree.Obey("سەیڤ بکە"); Wait(1800); Check("typed and saved", File.ReadAllText(file), "سڵاو چۆنی");
            var clock = Stopwatch.StartNew(); var look = Task.Run(() => Marks.Look(Desk.Target)); try { Until(look); log.AppendLine("buttons found " + look.Result.Count + " in " + clock.ElapsedMilliseconds + "ms"); } catch (Exception e) { log.AppendLine("LOOK " + e.GetBaseException()); } Check("sees buttons", (!look.IsFaulted && look.Result.Count >= 6).ToString(), "True");
            HandsFree.Obey("کۆپیکار ژمارەکان"); for (int i = 0; i < 24 && !Marks.On; i++) Wait(300); Check("marks", (Marks.Count == look.Result.Count).ToString(), "True"); log.AppendLine("marks " + Marks.Count); Screen("marks"); HandsFree.Obey("نا"); Check("marks gone", Marks.On.ToString(), "False");
            // click the "maximise" button by saying its number
            HandsFree.Obey("کۆپیکار ژمارەکان"); for (int i = 0; i < 24 && !Marks.On; i++) Wait(300); var before = AutomationElement.FromHandle(Desk.Target).Current.BoundingRectangle; var max = AutomationElement.FromHandle(Desk.Target).FindFirst(TreeScope.Descendants, new PropertyCondition(AutomationElement.NameProperty, "Maximize")); int at = max == null ? 0 : Marks.At(max.Current.BoundingRectangle); HandsFree.Obey(at.ToString()); Wait(1200); var after = AutomationElement.FromHandle(Desk.Target).Current.BoundingRectangle; Check("click by number " + at, (after.Width > before.Width).ToString(), "True");
            HandsFree.Obey("کۆپیکار خانەکان"); HandsFree.Obey("پێنج"); Wait(300); Screen("grid"); HandsFree.Obey("کلیک"); Check("grid gone", Marks.On.ToString(), "False"); Wait(500); HandsFree.Obey("کۆپیکار دایبخە"); Wait(2500); np = null; Check("closed", (Desk.Find("note") == IntPtr.Zero).ToString(), "True");
            HandsFree.Obey("کۆپیکار کۆمپیوتەرەکە بکوژێنەوە"); Wait(300); Screen("ask"); HandsFree.Obey("نا"); var w = new ControlWindow(); w.Show(); Shot(w, "control"); w.Close();
        }
        static void Screen(string name) { Wait(300); var a = System.Windows.Forms.SystemInformation.VirtualScreen; using (var b = new GdiBitmap(a.Width, a.Height)) { using (var g = System.Drawing.Graphics.FromImage(b)) g.CopyFromScreen(a.Location, System.Drawing.Point.Empty, a.Size); b.Save(Path.Combine(dir, name + ".png")); } }

        static void Voice(Checker Check, StringBuilder log)
        {
            string P(string t) { var c = Command.Parse(t); return c.Act + " [" + c.Name + "] " + c.Amount + (c.Others.Count > 0 ? " or " + string.Join(",", c.Others) : ""); }
            foreach (var (say, want) in new[] { ("ئەحمەد بیست و پێنج هەزار قەرز", "Debt [ئەحمەد] 25000"), ("احمد بيستو پينج هزار قرز", "Debt [احمد] 25000"), ("ئەحمەد ٢٥هەزار قەرز", "Debt [ئەحمەد] 25000"), ("کاک شوان سەد و پەنجا هەزار قەرز", "Debt [کاک شوان] 150000"),
                ("سەرکەوت دوو هەزار و پێنج سەد دینار قەرز", "Debt [سەرکەوت] 2500"), ("ئەحمەد بیست و پێنج قەرز", "Debt [ئەحمەد] 25000 or"), ("ڕێبوار سێ هەزار قەرز", "Debt [ڕێبوار] 3000 or 30000"), ("ڕێبوار سی هەزار قەرز", "Debt [ڕێبوار] 30000 or 3000"), ("هێمن هەزار و نیو قەرز", "Debt [هێمن] 1500"), ("هێمن دوو سەد و پەنجا هەزار قەرز", "Debt [هێمن] 250000"),
                ("ئەحمەد دە هەزار دایەوە", "Paid [ئەحمەد] 10000"), ("ئەحمەد پەنجا هەزاری دا", "Paid [ئەحمەد] 50000"), ("یەک ملیۆن و دوو سەد هەزار قەرز بۆ کارزان", "Debt [کارزان] 1200000"), ("قەرزی ئەحمەد چەندە", "Balance [ئەحمەد]"), ("بارکۆد کەیس پێنج هەزار", "Label [کەیس] 5000"), ("کامێرا بکەرەوە", "Camera"), ("بنووسە سڵاو چۆنی", "Text [سڵاو چۆنی]"), ("سڵاو چۆنی باشی", "Text"), ("قەرزەکان", "Debts") })
                Check("say " + say, P(say), want);
            Debts.Add("ئەحمەد کەریم", 50000, ""); Debts.Add("ئاسۆ", 10000, ""); Debts.Add("ئاسۆ", 25000, "اسو"); Debts.Add("ئاسۆ", -5000, ""); Debts.Forget();
            Check("debts kept", Debts.People.Count + " " + Debts.Exact("ئاسۆ").Total + " " + Debts.Match("احمد كريم")?.Name + " " + Debts.Match("اسو")?.Name + " " + (Debts.Match("نەناسراو") == null), "2 30000 ئەحمەد کەریم ئاسۆ True");
            Check("message", Debts.Message(Debts.Exact("ئەحمەد کەریم")), "قەرزی نوێ: 50,000", "کۆی گشتی: 50,000");
            var data = Path.Combine(Store.Dir, "debts.json"); var good = File.ReadAllText(data); File.WriteAllText(data, "{broken"); Debts.Forget(); Check("backup used", Debts.People.Count + " " + Debts.Broken, "2 True"); File.WriteAllText(data, good); Debts.Forget(); Debts.Broken = false;
            Listener.Dir = Path.Combine(Path.GetTempPath(), "kopikar-voice"); double seen = 0; var get = Listener.Fetch(new Progress<double>(v => seen = v), System.Threading.CancellationToken.None); Until(get); if (get.IsFaulted) throw get.Exception; Wait(200); Check("model", Listener.Ready + " " + seen, "True 1");
            var wav = Task.Run(() => Net.Http.GetByteArrayAsync("https://github.com/gashtiar0/Scannertext/releases/download/kopikar-voice-1/voice-test.wav")); Until(wav); var b = wav.Result; float[] sound = null; var rec = new Recorder(); rec.Done += a => sound = a; var chunk = new byte[1600]; for (int i = 44; i + 1600 <= b.Length && sound == null; i += 1600) { Array.Copy(b, i, chunk, 0, 1600); rec.Take(chunk, 1600); } if (sound == null) for (int i = 0; i < 40; i++) rec.Take(new byte[1600], 1600);
            var w = Stopwatch.StartNew(); Listener.Warm(); log.AppendLine("voice model opens in " + w.ElapsedMilliseconds + "ms"); w.Restart(); var text = Listener.Hear(sound); log.AppendLine("heard " + sound.Length / 16000.0 + "s in " + w.ElapsedMilliseconds + "ms"); Check("hears Kurdish", text, "سەدەی بیستەم"); rec.Dispose();
            var v1 = new VoiceWindow(); v1.Show(); Wait(400); v1.Understand("ئەحمەد کەریم سی هەزار قەرز"); Shot(v1, "voice"); v1.Close(); var d1 = new DebtWindow(); d1.Show(); Shot(d1, "debts"); d1.Close();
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
