using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Runtime.InteropServices;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;
using System.Threading.Tasks;
using System.Web.Script.Serialization;
using System.Windows;
using System.Windows.Automation;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Interop;
using System.Windows.Media;
using System.Windows.Threading;
using NAudio.Wave;
using Condition = System.Windows.Automation.Condition;
using Path = System.IO.Path;

namespace Kopikar
{
    /// Keys, mouse and windows of other programs.
    static class Desk
    {
        [StructLayout(LayoutKind.Sequential)] struct KEY { public ushort vk, scan; public uint flags, time; public IntPtr extra; }
        [StructLayout(LayoutKind.Sequential)] struct MOUSE { public int dx, dy, data; public uint flags, time; public IntPtr extra; }
        [StructLayout(LayoutKind.Explicit)] struct UNION { [FieldOffset(0)] public MOUSE m; [FieldOffset(0)] public KEY k; }
        [StructLayout(LayoutKind.Sequential)] struct INPUT { public uint type; public UNION u; }
        [DllImport("user32.dll", SetLastError = true)] static extern uint SendInput(uint n, INPUT[] i, int size);
        [DllImport("user32.dll")] static extern bool SetCursorPos(int x, int y);
        [DllImport("user32.dll")] static extern IntPtr GetForegroundWindow();
        [DllImport("user32.dll")] static extern bool SetForegroundWindow(IntPtr h);
        [DllImport("user32.dll")] static extern bool IsWindow(IntPtr h);
        [DllImport("user32.dll")] static extern bool IsIconic(IntPtr h);
        [DllImport("user32.dll")] static extern bool ShowWindow(IntPtr h, int c);
        [DllImport("user32.dll")] static extern uint GetWindowThreadProcessId(IntPtr h, out uint pid);
        [DllImport("user32.dll", CharSet = CharSet.Unicode)] static extern int GetWindowText(IntPtr h, StringBuilder s, int n);
        [DllImport("user32.dll", CharSet = CharSet.Unicode)] static extern int GetClassName(IntPtr h, StringBuilder s, int n);
        [DllImport("user32.dll")] static extern bool PostMessage(IntPtr h, uint m, IntPtr w, IntPtr l);
        [DllImport("user32.dll")] static extern int GetWindowLong(IntPtr h, int i);
        [DllImport("user32.dll")] static extern int SetWindowLong(IntPtr h, int i, int v);

        static IntPtr last; static DispatcherTimer watch;
        /// Remembers the program the user was in before one of our own windows came up.
        public static void Watch() { if (watch != null) return; watch = new DispatcherTimer { Interval = TimeSpan.FromMilliseconds(250) }; watch.Tick += (s, e) => Look(); watch.Start(); Look(); }
        static void Look() { var h = GetForegroundWindow(); if (h == IntPtr.Zero) return; GetWindowThreadProcessId(h, out var pid); if (pid != Process.GetCurrentProcess().Id && !Shell(h)) last = h; }
        static string Class(IntPtr h) { var b = new StringBuilder(200); GetClassName(h, b, 200); return b.ToString(); }
        static bool Shell(IntPtr h) { var c = Class(h); return c == "Progman" || c == "WorkerW" || c == "Shell_TrayWnd" || c == "Shell_SecondaryTrayWnd"; }
        public static IntPtr Target { get { Look(); return IsWindow(last) ? last : IntPtr.Zero; } }
        public static string Title(IntPtr h) { var b = new StringBuilder(400); GetWindowText(h, b, 400); return b.ToString(); }
        public static bool Browser(IntPtr h) { var c = Class(h); return c.StartsWith("Chrome_WidgetWin") && !Title(h).EndsWith("Visual Studio Code") || c == "MozillaWindowClass"; }
        /// Brings the user's program forward; false when there is none to act on.
        public static bool Front() { var h = Target; if (h == IntPtr.Zero) return false; if (GetForegroundWindow() != h) { SetForegroundWindow(h); Thread.Sleep(120); } return GetForegroundWindow() == h; }
        public static void Quiet(Window w, bool through) { var h = new WindowInteropHelper(w).Handle; SetWindowLong(h, -20, GetWindowLong(h, -20) | 0x08000000 | 0x80 | (through ? 0x20 : 0)); }

        static void Send(params INPUT[] i) { if (SendInput((uint)i.Length, i, Marshal.SizeOf(typeof(INPUT))) != i.Length) throw new InvalidOperationException("input refused"); }
        static INPUT Vk(int k, bool up) => new INPUT { type = 1, u = new UNION { k = new KEY { vk = (ushort)k, flags = (up ? 2u : 0) | (k >= 0x21 && k <= 0x2E || k == 0x5B || k >= 0xA6 && k <= 0xB7 ? 1u : 0) } } };
        public static void Keys(params int[] k) => Send(k.Select(x => Vk(x, false)).Concat(k.Reverse().Select(x => Vk(x, true))).ToArray());
        public static void Type(string s) { foreach (var c in s) { if (c == '\n') { Keys(0x0D); continue; } if (c == '\r') continue; Send(new INPUT { type = 1, u = new UNION { k = new KEY { scan = c, flags = 4 } } }, new INPUT { type = 1, u = new UNION { k = new KEY { scan = c, flags = 6 } } }); } }
        public static void Click(Point p, int times = 1, bool right = false) { SetCursorPos((int)p.X, (int)p.Y); Thread.Sleep(40); uint d = right ? 8u : 2u; for (int i = 0; i < times; i++) Send(new INPUT { u = new UNION { m = new MOUSE { flags = d } } }, new INPUT { u = new UNION { m = new MOUSE { flags = d * 2 } } }); }
        public static void Wheel(int n) => Send(new INPUT { u = new UNION { m = new MOUSE { flags = 0x800, data = n * 120 } } });
        public static void Close(IntPtr h) => PostMessage(h, 0x10, IntPtr.Zero, IntPtr.Zero);
        public static void Size(int c) { var h = Target; if (h != IntPtr.Zero) ShowWindow(h, c); }
        public static IntPtr Find(string word) { foreach (var p in Process.GetProcesses()) try { if (p.Id != Process.GetCurrentProcess().Id && p.MainWindowHandle != IntPtr.Zero && p.MainWindowTitle.IndexOf(word, StringComparison.OrdinalIgnoreCase) >= 0) return p.MainWindowHandle; } catch (InvalidOperationException) { } return IntPtr.Zero; }
    }

    sealed class Deed { public string Say; public Action Run; public double Score; public string Phrase; public bool Ask; }

    /// Turns a spoken sentence into something the computer does.
    static class Control
    {
        const int Ctrl = 0x11, Alt = 0x12, Shift = 0x10, Win = 0x5B;
        sealed class Place { public string[] Names; public string Go, Title, Search; public bool Site => Go.StartsWith("http"); }
        public sealed class Own { public string Name { get; set; } public string Go { get; set; } }

        static readonly List<Place> Places = new List<Place>
        {
            P("https://www.youtube.com", "YouTube", "https://www.youtube.com/results?search_query=", "یوتیوب", "یوتوب", "یوتیوپ"), P("https://www.google.com", "Google", "https://www.google.com/search?q=", "گووگڵ", "گوگل"),
            P("https://www.facebook.com", "Facebook", "https://www.facebook.com/search/top?q=", "فەیسبووک", "فەیس"), P("https://web.whatsapp.com", "WhatsApp", null, "واتساپ", "واتسئەپ"), P("https://www.instagram.com", "Instagram", null, "ئینستاگرام", "ئینستا"),
            P("https://www.tiktok.com", "TikTok", "https://www.tiktok.com/search?q=", "تیکتۆک"), P("https://web.telegram.org", "Telegram", null, "تێلیگرام", "تەلەگرام"), P("https://mail.google.com", "Gmail", "https://mail.google.com/mail/u/0/#search/", "جیمەیڵ", "ئیمەیڵ"),
            P("https://maps.google.com", "Google Maps", "https://www.google.com/maps/search/", "نەخشە", "ماپ"), P("https://translate.google.com", "Google Translate", null, "گووگڵ وەرگێڕ"), P("https://claude.ai", "Claude", null, "کلاود", "کڵۆد"), P("https://gashtiar0.github.io/Quranxtm/dubra/", "Dubra", null, "دووبرا"),
            P("chrome", "Chrome", null, "کرۆم", "گووگڵ کرۆم"), P("msedge", "Edge", null, "ئێدج"), P("winword", "Word", null, "وۆرد"), P("excel", "Excel", null, "ئێکسڵ", "ئێکسێڵ"), P("powerpnt", "PowerPoint", null, "پاوەرپۆینت"), P("notepad", "Notepad", null, "نۆتپاد", "تێبینی"),
            P("calc", "Calculator", null, "ژمێرەر", "حاسیبە", "کالکولەیتەر"), P("mspaint", "Paint", null, "پەینت"), P("explorer", "Explorer", null, "فایلەکان", "فۆڵدەرەکان"), P("shell:Downloads", "Downloads", null, "داونلۆد", "دابەزێنراوەکان"), P("shell:Desktop", "Desktop", null, "فۆڵدەری دێسکتۆپ"), P("ms-settings:", "Settings", null, "ڕێکخستنەکان", "سێتینگ")
        };
        static Place P(string go, string title, string search, params string[] names) => new Place { Go = go, Title = title, Search = search, Names = names };

        static readonly (string say, string[] phrases, Action run)[] Fixed =
        {
            ("داخستنی تاب", new[] { "تابەکە دابخە", "تاب دابخە", "تابەکە قەپات بکە" }, () => In(Ctrl, 'W')), ("داخستنی پەنجەرە", new[] { "پەنجەرەکە دابخە", "بەرنامەکە دابخە", "پەنجەرەکە قەپات بکە", "بەرنامەکە قەپات بکە" }, () => { var h = Desk.Target; if (h != IntPtr.Zero) Desk.Close(h); }),
            ("داخستن", new[] { "دایبخە", "دابخە", "قەپاتی بکە", "ئەوە قەپات بکە", "ئەوە دابخە", "کڵۆزی بکە", "دایخە" }, CloseThis),
            ("تابی نوێ", new[] { "تابی نوێ", "تابێکی نوێ بکەرەوە" }, () => In(Ctrl, 'T')), ("گەڕاندنەوەی تاب", new[] { "تابەکە بگەڕێنەوە" }, () => In(Ctrl, Shift, 'T')), ("تابی دواتر", new[] { "تابی تر", "تابی دواتر" }, () => In(Ctrl, 9)), ("تابی پێشوو", new[] { "تابی پێشوو" }, () => In(Ctrl, Shift, 9)),
            ("بچووککردنەوە", new[] { "بچووکی بکەوە", "بچووکی بکەرەوە", "بیشارەوە" }, () => Desk.Size(6)), ("گەورەکردن", new[] { "گەورەی بکە", "پڕ بە شاشە" }, () => Desk.Size(3)), ("پەنجەرەی تر", new[] { "پەنجەرەی تر", "بەرنامەی تر" }, () => Desk.Keys(Alt, 9)), ("دێسکتۆپ", new[] { "دێسکتۆپ", "هەمووی بشارەوە" }, () => Desk.Keys(Win, 'D')),
            ("خوارەوە", new[] { "بڕۆ خوارەوە", "خوارەوە", "بچۆ خوارەوە" }, () => In(0x22)), ("سەرەوە", new[] { "بڕۆ سەرەوە", "سەرەوە", "بچۆ سەرەوە" }, () => In(0x21)), ("کۆتایی", new[] { "بڕۆ کۆتایی" }, () => In(Ctrl, 0x23)), ("سەرەتا", new[] { "بڕۆ سەرەتا" }, () => In(Ctrl, 0x24)),
            ("گەڕانەوە", new[] { "بگەڕێوە", "بگەڕێوە دواوە", "بڕۆ دواوە" }, () => In(Alt, 0x25)), ("پێشەوە", new[] { "بڕۆ پێشەوە" }, () => In(Alt, 0x27)), ("نوێکردنەوە", new[] { "نوێی بکەوە", "نوێی بکەرەوە", "ڕیفرێش بکە" }, () => In(0x74)), ("زووم", new[] { "گەورەتری بکە", "زووم بکە" }, () => In(Ctrl, 0xBB)), ("زووم کەمتر", new[] { "بچووکتری بکە" }, () => In(Ctrl, 0xBD)),
            ("وەستان / لێدان", new[] { "ڤیدیۆکە بوەستێنە", "بیوەستێنە", "لێی بدە", "پلەی بکە", "ستۆپی بکە" }, () => Desk.Keys(0xB3)), ("دواتر", new[] { "ئەوی دواتر", "گۆرانی دواتر", "ڤیدیۆی دواتر" }, () => Desk.Keys(0xB0)), ("پێشوو", new[] { "ئەوی پێشوو", "ڤیدیۆی پێشوو" }, () => Desk.Keys(0xB1)),
            ("دەنگ بەرزتر", new[] { "دەنگ بەرز بکە", "دەنگەکە بەرز بکەوە", "دەنگی زیاد بکە" }, () => Repeat(0xAF)), ("دەنگ نزمتر", new[] { "دەنگ نزم بکە", "دەنگەکە نزم بکەوە", "دەنگی کەم بکە" }, () => Repeat(0xAE)), ("بێدەنگ", new[] { "بێدەنگی بکە", "دەنگەکە ببڕە" }, () => Desk.Keys(0xAD)),
            ("Enter", new[] { "ئینتەر", "ئینتەر دابگرە", "بینێرە" }, () => In(0x0D)), ("Escape", new[] { "ئێسکەیپ", "دەربچۆ" }, () => In(0x1B)), ("خانەی دواتر", new[] { "خانەی دواتر" }, () => In(9)), ("کۆپی", new[] { "کۆپی بکە", "کۆپی" }, () => In(Ctrl, 'C')), ("پەیست", new[] { "پەیست بکە", "پەیستی بکە", "لێرە دایبنێ" }, () => In(Ctrl, 'V')), ("هەڵبژاردنی هەموو", new[] { "هەمووی هەڵبژێرە" }, () => In(Ctrl, 'A')),
            ("گەڕاندنەوەی گۆڕانکاری", new[] { "پەشیمان بوومەوە", "گۆڕانکارییەکە بگەڕێنەوە", "ئەندوو" }, () => In(Ctrl, 'Z')), ("پاشەکەوت", new[] { "پاشەکەوتی بکە", "سەیڤی بکە", "سەیڤ بکە" }, () => In(Ctrl, 'S')), ("چاپ", new[] { "چاپی بکە", "پرینتی بکە" }, () => In(Ctrl, 'P')),
            ("ژمارەکان", new[] { "ژمارەکان", "ژمارەکان پیشان بدە", "ژمارە دابنێ", "کلیک بکە" }, () => Marks.Buttons()), ("خانەکان", new[] { "خانەکان", "تۆڕەکە" }, () => Marks.Grid()),
            ("سکانی شاشە", new[] { "شاشەکە سکان بکە", "سکانی شاشە" }, () => App.Me.Snip()), ("قوفڵکردنی کۆمپیوتەر", new[] { "کۆمپیوتەرەکە قوفڵ بکە", "قوفڵی بکە" }, () => Process.Start(new ProcessStartInfo("rundll32.exe", "user32.dll,LockWorkStation") { UseShellExecute = false })), ("وەستانی گوێگرتن", new[] { "گوێ مەگرە", "ئیتر گوێ مەگرە", "بنوو" }, () => HandsFree.Set(false))
        };
        static readonly (string say, string[] phrases, Action run)[] Careful =
        {
            ("کوژاندنەوەی کۆمپیوتەر", new[] { "کۆمپیوتەرەکە بکوژێنەوە", "کۆمپیوتەر بکوژێنەوە" }, () => Process.Start(new ProcessStartInfo("shutdown", "/s /t 20") { UseShellExecute = false, CreateNoWindow = true })), ("داگیرساندنەوەی کۆمپیوتەر", new[] { "کۆمپیوتەرەکە ڕیستارت بکە", "ڕیستارتی بکە" }, () => Process.Start(new ProcessStartInfo("shutdown", "/r /t 20") { UseShellExecute = false, CreateNoWindow = true }))
        };
        static void In(params int[] k) { if (Desk.Front()) Desk.Keys(k); else throw new InvalidOperationException("no window"); }
        static void Repeat(int k) { for (int i = 0; i < 5; i++) Desk.Keys(k); }
        /// In a browser only the open tab goes, so the other tabs are safe.
        static void CloseThis() { var h = Desk.Target; if (h == IntPtr.Zero) return; if (Desk.Browser(h)) In(Ctrl, 'W'); else Desk.Close(h); }

        static readonly string[] OpenW = { "بکەرەوە", "بکەوە", "بیکەرەوە", "بیکەوە", "ئۆپن", "بڕۆ" }, CloseW = { "دابخە", "دایبخە", "قەپات", "کڵۆز" }, FindW = { "بگەڕێ", "سێرچ", "سێرچی", "سیرچ", "گەڕان", "بگەڕێم" },
            Fill = { "لە", "بۆ", "بکە", "ئەوە", "ئەمە", "لەسەر", "ناو", "بۆم", "تکایە", "تۆ", "پێ", "ی", "دوای", "بەدوای", "سایتی", "بەرنامەی", "ئەپی", "دا" };
        static List<string> Split(string s) => Regex.Split(s, @"[^\p{L}\p{M}0-9\u200C]+").Where(x => x.Length > 0).ToList();
        static bool Any(string w, string[] list, double min = .8) => list.Any(x => Kurdish.Like(w, x) >= min);

        /// Word by word, and once with the spaces taken out because the model often joins or cuts words.
        public static double Match(List<string> w, string phrase)
        {
            var p = Split(phrase); double all = p.Sum(x => x.Length), got = p.Sum(x => x.Length * w.Max(y => Kurdish.Like(x, y))) / all; int extra = w.Count(y => !Any(y, Fill, .95) && p.Max(x => Kurdish.Like(x, y)) < .6);
            double whole = Kurdish.Like(string.Concat(w), string.Concat(p)); return Math.Max(got - extra * .2 - (w.Count < p.Count ? .05 : 0), whole);
        }

        static string OwnFile => Path.Combine(Store.Dir, "voice-own.json"); static string LearnFile => Path.Combine(Store.Dir, "voice-learned.json");
        static T Read<T>(string f) where T : new() { try { if (File.Exists(f)) return new JavaScriptSerializer().Deserialize<T>(File.ReadAllText(f, Encoding.UTF8)); } catch (Exception e) { App.Log(e); } return new T(); }
        static void Write(string f, object o) { Directory.CreateDirectory(Store.Dir); File.WriteAllText(f, new JavaScriptSerializer().Serialize(o), new UTF8Encoding(false)); }
        static List<Own> owns; static Dictionary<string, string> learned;
        public static List<Own> Owns => owns ?? (owns = Read<List<Own>>(OwnFile)); public static void SaveOwns() => Write(OwnFile, Owns);
        static Dictionary<string, string> Learned => learned ?? (learned = Read<Dictionary<string, string>>(LearnFile));
        /// Next time this sound means that command.
        public static void Learn(string heard, string phrase) { if (Learned.Count < 500) { Learned[Kurdish.Fold(heard)] = phrase; try { Write(LearnFile, Learned); } catch (IOException e) { App.Log(e); } } }

        static (Place place, double like, string name) Where(List<string> w)
        {
            Place best = null; double top = 0; string said = ""; var all = Places.Concat(Owns.Select(o => new Place { Names = new[] { o.Name }, Go = o.Go, Title = o.Name }));
            foreach (var p in all) foreach (var n in p.Names) { int c = Split(n).Count; for (int i = 0; i + c <= w.Count; i++) { var piece = string.Join(" ", w.Skip(i).Take(c)); var l = Kurdish.Like(piece.Replace(" ", ""), n.Replace(" ", "")) + c * .001; if (l > top) { top = l; best = p; said = piece; } } }
            return (best, top, said);
        }
        /// A program in the Start menu whose name sounds like this.
        static string Installed(string name)
        {
            string best = null; double top = .78;
            foreach (var d in new[] { Environment.SpecialFolder.CommonPrograms, Environment.SpecialFolder.Programs }) try { foreach (var f in Directory.EnumerateFiles(Environment.GetFolderPath(d), "*.lnk", SearchOption.AllDirectories)) { var n = Path.GetFileNameWithoutExtension(f); if (n.IndexOf("uninstall", StringComparison.OrdinalIgnoreCase) >= 0) continue; var l = Kurdish.Like(n, name); if (l > top) { top = l; best = f; } } } catch (Exception e) when (e is IOException || e is UnauthorizedAccessException) { }
            return best;
        }
        static void Start(string go) { try { Process.Start(new ProcessStartInfo(go) { UseShellExecute = true }); } catch (System.ComponentModel.Win32Exception) { throw new InvalidOperationException("not installed"); } }

        /// Best meaning first. The caller decides how sure it wants to be.
        public static List<Deed> Think(string text)
        {
            var list = new List<Deed>(); if (Learned.TryGetValue(Kurdish.Fold(text), out var known)) { var d = Think0(known).FirstOrDefault(); if (d != null) { d.Score = 1; list.Add(d); return list; } }
            return Think0(text);
        }
        static List<Deed> Think0(string text)
        {
            var w = Split(text); var o = new List<Deed>(); if (w.Count == 0) return o;
            // typing takes the rest of the sentence as it is
            if (Kurdish.Like(w[0], "بنووسە") >= .8 && w.Count > 1) { var t = string.Join(" ", w.Skip(1)); o.Add(new Deed { Say = "نووسین: " + t, Phrase = text, Score = 1, Run = () => { if (!Desk.Front()) throw new InvalidOperationException("no window"); Desk.Type(t); } }); return o; }
            foreach (var (say, phrases, run) in Fixed) { var b = phrases.Select(p => (p, s: Match(w, p))).OrderByDescending(x => x.s).First(); o.Add(new Deed { Say = say, Phrase = b.p, Score = b.s, Run = run }); }
            foreach (var (say, phrases, run) in Careful) { var b = phrases.Select(p => (p, s: Match(w, p))).OrderByDescending(x => x.s).First(); o.Add(new Deed { Say = say, Phrase = b.p, Score = b.s, Run = run, Ask = true }); }
            var (place, like, name) = Where(w); bool there = place != null && like >= .76; bool find = w.Any(x => Any(x, FindW)), open = w.Any(x => Any(x, OpenW)), close = w.Any(x => Any(x, CloseW));
            if (find)
            {
                var names = there ? Split(name) : new List<string>(); var q = w.Where(x => !Any(x, FindW) && !names.Contains(x)).ToList(); while (q.Count > 0 && Any(q[0], Fill, .95)) q.RemoveAt(0); while (q.Count > 0 && Any(q[q.Count - 1], Fill, .95)) q.RemoveAt(q.Count - 1);
                if (q.Count > 0) { var s = string.Join(" ", q); var p = there && place.Search != null ? place : Places.First(x => x.Title == "Google"); o.Add(new Deed { Say = "گەڕان لە " + p.Title + ": " + s, Phrase = text, Score = .95, Run = () => Start(p.Search + Uri.EscapeDataString(s)) }); }
            }
            else if (close && there) o.Add(new Deed { Say = "داخستنی " + place.Title, Phrase = place.Names[0] + " دابخە", Score = Math.Min(.99, like), Run = () => Shut(place) });
            else if (there && (open || w.Count == 1)) o.Add(new Deed { Say = "کردنەوەی " + place.Title, Phrase = place.Names[0] + " بکەرەوە", Score = Math.Min(.99, like) - (open ? 0 : .06), Run = () => Start(place.Go) });
            else if (open) { var n = string.Join(" ", w.Where(x => !Any(x, OpenW) && !Any(x, Fill, .95))); if (n.Length > 1) { var f = Installed(n); if (f != null) o.Add(new Deed { Say = "کردنەوەی " + Path.GetFileNameWithoutExtension(f), Phrase = text, Score = .86, Run = () => Start(f) }); } }
            // the shop commands from before
            var c = Command.Parse(text); if (c.Act == Act.Debt || c.Act == Act.Paid || c.Act == Act.Balance || c.Act == Act.Debts || c.Act == Act.Label || c.Act == Act.Camera || c.Act == Act.List) o.Add(new Deed { Say = "دوکان: " + text, Phrase = text, Score = c.Act == Act.Debt && c.Name.Length == 0 ? .5 : .84, Run = () => App.VoiceText(text) });
            return o.OrderByDescending(x => x.Score).ToList();
        }
        static void Shut(Place p)
        {
            var h = Desk.Target;
            if (h != IntPtr.Zero && Desk.Title(h).IndexOf(p.Title, StringComparison.OrdinalIgnoreCase) >= 0) { if (Desk.Browser(h) && p.Site) In(Ctrl, 'W'); else Desk.Close(h); return; }
            var f = p.Site ? IntPtr.Zero : Desk.Find(p.Title); if (f == IntPtr.Zero) throw new InvalidOperationException("not open"); Desk.Close(f);
        }
        public static readonly string[] Yes = { "بەڵێ", "بەلێ", "ئا", "ئەرێ", "باشە" }, No = { "نا", "نەخێر", "مەکە", "ئەوە مەکە", "پاشگەزبوونەوە", "بوەستە", "لابە" };
        public static bool Says(string text, string[] what) { var w = Split(text); return w.Count > 0 && w.Count <= 3 && what.Any(x => Kurdish.Like(string.Concat(w), x.Replace(" ", "")) >= .8 || w.Any(y => y.Length > 1 && Kurdish.Like(y, x) >= .9)); }
        /// A plain number, for the marks on the screen.
        public static int Number(string text) { var v = Kurdish.Words(text).Select(Kurdish.Word).Where(x => x > 0 && x <= 100).ToList(); return v.Count == 0 || v.Count > 3 ? 0 : (int)Kurdish.Value(v); }
    }

    /// Numbers on everything that can be clicked, or a grid when a program does not tell what it has.
    static class Marks
    {
        sealed class Sheet : Window
        {
            public Sheet() { WindowStyle = WindowStyle.None; AllowsTransparency = true; Background = Brushes.Transparent; Topmost = true; ShowInTaskbar = false; ShowActivated = false; IsHitTestVisible = false; Title = "کۆپیکار"; Left = SystemParameters.VirtualScreenLeft; Top = SystemParameters.VirtualScreenTop; Width = SystemParameters.VirtualScreenWidth; Height = SystemParameters.VirtualScreenHeight; }
            protected override void OnSourceInitialized(EventArgs e) { base.OnSourceInitialized(e); Desk.Quiet(this, true); }
        }
        static Sheet sheet; static Dictionary<int, Rect> spots = new Dictionary<int, Rect>(); static bool grid; static Rect cell; static int turn;
        public static int At(Rect r) => spots.FirstOrDefault(p => p.Value.Contains(new Point(r.X + r.Width / 2, r.Y + r.Height / 2))).Key;
        public static bool On => sheet != null; public static int Count => spots.Count;
        public static void Clear() { turn++; sheet?.Close(); sheet = null; spots.Clear(); grid = false; }
        static double Scale => System.Windows.Forms.SystemInformation.VirtualScreen.Width / SystemParameters.VirtualScreenWidth;

        /// Numbers that sound alike, such as 3 and 30, are not used together.
        public static IEnumerable<int> Names() => Enumerable.Range(1, 99).Where(n => n != 16 && !(n >= 30 && n % 10 == 0));

        public static async void Buttons()
        {
            Clear(); int me = turn; var h = Desk.Target; if (h == IntPtr.Zero) { HandsFree.Tell("هیچ بەرنامەیەک لە پێشەوە نییە"); return; }
            HandsFree.Tell("دەگەڕێم بۆ دوگمەکان…"); var work = Task.Run(() => Look(h)); var done = await Task.WhenAny(work, Task.Delay(6000)); if (me != turn) return;
            var r = done == work && !work.IsFaulted ? work.Result : new List<Rect>(); if (work.IsFaulted) App.Log(work.Exception); if (r.Count == 0) { Grid(); return; }
            foreach (var (n, b) in Names().Zip(r, (n, b) => (n, b))) spots[n] = b; Draw(); HandsFree.Tell("ژمارەکە بڵێ" + (r.Count > spots.Count ? "  ·  بۆ ئەوانی تر «خانەکان» بڵێ" : ""));
        }
        public static List<Rect> Look(IntPtr h)
        {
            var kinds = new[] { ControlType.Button, ControlType.Hyperlink, ControlType.MenuItem, ControlType.TabItem, ControlType.Edit, ControlType.CheckBox, ControlType.ComboBox, ControlType.RadioButton, ControlType.ListItem, ControlType.SplitButton, ControlType.TreeItem };
            var want = new AndCondition(new PropertyCondition(AutomationElement.IsOffscreenProperty, false), new PropertyCondition(AutomationElement.IsEnabledProperty, true), new OrCondition(kinds.Select(k => (Condition)new PropertyCondition(AutomationElement.ControlTypeProperty, k)).ToArray()));
            var cache = new CacheRequest { AutomationElementMode = AutomationElementMode.None }; cache.Add(AutomationElement.BoundingRectangleProperty); var o = new List<Rect>();
            // the window frame is asked for on its own: Windows refuses it together with the search
            var frame = AutomationElement.FromHandle(h).Current.BoundingRectangle;
            using (cache.Activate()) { var root = AutomationElement.FromHandle(h); var all = root.FindAll(TreeScope.Descendants, want); foreach (AutomationElement e in all) { var b = e.Cached.BoundingRectangle; if (b.IsEmpty || b.Width < 6 || b.Height < 6) continue; b.Intersect(frame); if (b.IsEmpty || b.Width < 6 || b.Height < 6 || o.Any(x => Math.Abs(x.X + x.Width / 2 - b.X - b.Width / 2) + Math.Abs(x.Y + x.Height / 2 - b.Y - b.Height / 2) < 10)) continue; o.Add(b); } }
            return o.OrderBy(b => Math.Round(b.Y / 24)).ThenBy(b => b.X).ToList();
        }
        public static void Grid() { Clear(); grid = true; var s = System.Windows.Forms.Screen.PrimaryScreen.Bounds; cell = new Rect(s.X, s.Y, s.Width, s.Height); Cells(); HandsFree.Tell("خانەیەک بڵێ (1 تا 9)، ئینجا «کلیک»"); }
        static void Cells() { spots.Clear(); for (int i = 0; i < 9; i++) spots[i + 1] = new Rect(cell.X + i % 3 * cell.Width / 3, cell.Y + i / 3 * cell.Height / 3, cell.Width / 3, cell.Height / 3); Draw(); }
        static void Draw()
        {
            sheet?.Close(); var c = new Canvas(); double k = Scale; var v = System.Windows.Forms.SystemInformation.VirtualScreen;
            foreach (var p in spots)
            {
                double x = (p.Value.X - v.X) / k, y = (p.Value.Y - v.Y) / k, w = p.Value.Width / k, h = p.Value.Height / k;
                if (grid) { var b = new Border { Width = w, Height = h, BorderBrush = Ui.B("#CC0E7C66"), BorderThickness = new Thickness(1.5) }; Canvas.SetLeft(b, x); Canvas.SetTop(b, y); c.Children.Add(b); }
                var t = new Border { Background = Ui.B("#F2FFC857"), CornerRadius = new CornerRadius(5), Padding = new Thickness(5, 0, 5, 1), BorderBrush = Ui.Ink, BorderThickness = new Thickness(1), Child = new TextBlock { Text = p.Key.ToString(), FontFamily = Ui.Font, FontSize = grid ? Math.Max(9, Math.Min(26, h * .3)) : 13, FontWeight = FontWeights.Bold, Foreground = Ui.Ink } }; t.Measure(new Size(200, 200));
                Canvas.SetLeft(t, grid ? x + w / 2 - t.DesiredSize.Width / 2 : Math.Max(0, x - 4)); Canvas.SetTop(t, grid ? y + h / 2 - t.DesiredSize.Height / 2 : Math.Max(0, y - 7)); c.Children.Add(t);
            }
            sheet = new Sheet { Content = c }; sheet.Show();
        }
        /// True when the sentence was meant for the marks.
        public static bool Take(string text)
        {
            if (!On) return false; if (Control.Says(text, Control.No)) { Clear(); HandsFree.Tell("لابرا"); return true; }
            int n = Control.Number(text); bool twice = text.Contains("دووجار") || text.Contains("دوو جار"), click = Kurdish.Fold(text).Contains("کلیک") || Kurdish.Like(text, "کلیک") >= .7;
            if (grid && click && n == 0) { var m = cell; Clear(); Press(m, twice); return true; } if (n == 0 || !spots.TryGetValue(n, out var r)) return false;
            if (grid) { cell = r; if (cell.Width < 40) { var m = cell; Clear(); Press(m, twice); } else { Cells(); HandsFree.Tell("خانەیەکی تر بڵێ، یان «کلیک»"); } return true; } Clear(); Press(r, twice); HandsFree.Tell("کلیک لەسەر " + n); return true;
        }
        static void Press(Rect r, bool twice) { Desk.Front(); Desk.Click(new Point(r.X + r.Width / 2, r.Y + r.Height / 2), twice ? 2 : 1); }
    }

    /// Cuts an endless microphone into sentences.
    sealed class Ears : IDisposable
    {
        readonly WaveInEvent mic = new WaveInEvent { WaveFormat = new WaveFormat(16000, 16, 1), BufferMilliseconds = 50 }; readonly List<float> now = new List<float>(); double noise = .004; int quiet, loud; bool off; public event Action<float[]> Said; public event Action<Exception> Broke;
        public Ears() { mic.DataAvailable += (s, e) => Take(e.Buffer, e.BytesRecorded); mic.RecordingStopped += (s, e) => { if (!off && e.Exception != null) { off = true; Broke?.Invoke(e.Exception); } }; }
        public void Start() => mic.StartRecording();
        public void Take(byte[] b, int n)
        {
            if (off) return; int c = n / 2; double sum = 0; for (int i = 0; i < c; i++) { float v = BitConverter.ToInt16(b, i * 2) / 32768f; now.Add(v); sum += v * v; } double r = Math.Sqrt(sum / Math.Max(1, c)); int ms = c / 16;
            if (r > Math.Max(.012, noise * 3)) { loud += ms; quiet = 0; } else { quiet += ms; noise = noise * .95 + r * .05; if (loud == 0 && now.Count > 6400) now.RemoveRange(0, now.Count - 6400); }
            if (loud > 0 && quiet >= 700) { if (loud >= 250 && now.Count < 16000 * 12) Said?.Invoke(now.ToArray()); Reset(); } else if (now.Count >= 16000 * 12) { noise = Math.Max(noise, r * .5); Reset(); }
        }
        void Reset() { now.Clear(); loud = quiet = 0; }
        public void Dispose() { off = true; mic.Dispose(); }
    }

    /// Always listening, but it only obeys after its name, or shortly after a command.
    static class HandsFree
    {
        sealed class Bar : Window
        {
            public readonly TextBlock Text = Ui.Text("", 15, true, Brushes.White); public readonly StackPanel More = new StackPanel { Orientation = Orientation.Horizontal };
            public Bar()
            {
                WindowStyle = WindowStyle.None; AllowsTransparency = true; Background = Brushes.Transparent; Topmost = true; ShowInTaskbar = false; ShowActivated = false; SizeToContent = SizeToContent.WidthAndHeight; Title = "کۆپیکار دەنگ"; FlowDirection = FlowDirection.RightToLeft; FontFamily = Ui.Font; Text.MaxWidth = 560; Text.VerticalAlignment = VerticalAlignment.Center;
                var x = Ui.Button("وەستان", false, () => Set(false), 12); x.MinHeight = 28; x.Padding = new Thickness(10, 3, 10, 4); x.Margin = new Thickness(14, 0, 0, 0); var p = new StackPanel { Orientation = Orientation.Horizontal }; p.Children.Add(new TextBlock { Text = "🎙", FontSize = 17, Foreground = Ui.B("#5EEAD4"), Margin = new Thickness(0, 0, 10, 0), VerticalAlignment = VerticalAlignment.Center }); p.Children.Add(Text); p.Children.Add(More); p.Children.Add(x);
                Content = new Border { Background = Ui.B("#F014231F"), CornerRadius = new CornerRadius(16), Padding = new Thickness(16, 9, 12, 10), Child = p }; SizeChanged += (s, e) => { var a = SystemParameters.WorkArea; Left = a.Left + (a.Width - ActualWidth) / 2; Top = a.Bottom - ActualHeight - 14; };
            }
            protected override void OnSourceInitialized(EventArgs e) { base.OnSourceInitialized(e); Desk.Quiet(this, false); }
        }
        static Bar bar; static Ears ears; static DateTime until; static Deed waiting; static DispatcherTimer idle; static readonly SemaphoreSlim one = new SemaphoreSlim(1);
        public static bool On => ears != null; const string Idle = "بڵێ «کۆپیکار …»";
        public static void Set(bool on)
        {
            if (on == On) return;
            if (!on) { ears.Dispose(); ears = null; waiting = null; Marks.Clear(); bar?.Close(); bar = null; Store.Set("hands", "0"); return; }
            if (!Listener.Ready) { App.Voice(); return; } if (!Recorder.Any) { App.Tell("هیچ مایکێک نەدۆزرایەوە."); return; }
            var e = new Ears(); e.Said += a => App.Me.Dispatcher.BeginInvoke(new Action(() => _ = Hear(a))); e.Broke += x => App.Me.Dispatcher.BeginInvoke(new Action(() => { App.Log(x); Set(false); App.Tell("مایکەکە پچڕا."); }));
            try { e.Start(); } catch (Exception x) { App.Log(x); e.Dispose(); App.Tell("مایکەکە نەکرایەوە. لە ڕێکخستنەکانی Windows مۆڵەتی مایک بپشکنە."); return; }
            ears = e; Desk.Watch(); Show(Idle); Store.Set("hands", "1"); Task.Run(() => { try { Listener.Warm(); } catch (Exception x) { App.Log(x); } });
        }
        static void Show(string s) { if (bar == null) { bar = new Bar(); bar.Show(); } bar.More.Children.Clear(); bar.Text.Text = s; }
        public static void Tell(string s)
        {
            Show(s); bar.Topmost = false; bar.Topmost = true; if (idle == null) { idle = new DispatcherTimer { Interval = TimeSpan.FromSeconds(7) }; idle.Tick += (a, b) => { idle.Stop(); if (waiting != null || Marks.On) return; if (On) Show(Idle); else { bar?.Close(); bar = null; } }; } idle.Stop(); idle.Start();
        }
        static async Task Hear(float[] a)
        {
            if (!await one.WaitAsync(0)) return; string t = null; try { t = await Task.Run(() => Listener.Hear(a)); } catch (Exception e) { App.Log(e); } finally { one.Release(); } if (t != null && On) Obey(t);
        }
        /// The part after the name, or null when the name was not said.
        public static string Called(string t)
        {
            var w = t.Split(new[] { ' ' }, StringSplitOptions.RemoveEmptyEntries); for (int i = 0; i < Math.Min(2, w.Length); i++) for (int c = 3; c >= 1; c--) if (i + c <= w.Length && Kurdish.Like(string.Concat(w.Skip(i).Take(c)), "کۆپیکار") >= .72) return string.Join(" ", w.Skip(i + c)); return null;
        }
        public static void Obey(string t)
        {
            var rest = Called(t); bool open = DateTime.UtcNow < until; if (rest == null && !open) return; if (rest == "") { until = DateTime.UtcNow.AddSeconds(8); Tell("گوێم لێیە…"); return; } var s = rest ?? t;
            if (waiting != null) { var d = waiting; if (Control.Says(s, Control.Yes)) { waiting = null; Do(d); return; } if (Control.Says(s, Control.No)) { waiting = null; Tell("باشە، نەمکرد"); return; } }
            if (Marks.Take(s)) { until = DateTime.UtcNow.AddSeconds(Marks.On ? 20 : 8); return; } if (Control.Says(s, Control.No)) { waiting = null; Tell("باشە"); return; }
            var all = Control.Think(s); var best = all.FirstOrDefault(); double need = rest != null ? .8 : .86;
            if (best != null && best.Score >= need) { if (best.Ask) { waiting = best; until = DateTime.UtcNow.AddSeconds(10); Tell(best.Say + "؟  بڵێ «بەڵێ» یان «نا»"); } else Do(best); return; }
            if (rest == null) return; until = DateTime.UtcNow.AddSeconds(8); Tell("«" + s + "»  تێنەگەیشتم. مەبەستت:"); foreach (var g in all.Where(x => x.Score >= .5).GroupBy(x => x.Say).Select(x => x.First()).Take(3)) { var b = Ui.Button(g.Say, false, () => { Control.Learn(s, g.Phrase); if (g.Ask) { waiting = g; Tell(g.Say + "؟  بڵێ «بەڵێ» یان «نا»"); } else Do(g); }, 12); b.MinHeight = 28; b.Padding = new Thickness(10, 3, 10, 4); b.Margin = new Thickness(8, 0, 0, 0); bar.More.Children.Add(b); }
        }
        public static void Do(Deed d)
        {
            until = DateTime.UtcNow.AddSeconds(8); if (!Marks.On) Marks.Clear(); Tell("✓ " + d.Say);
            try { d.Run(); if (Marks.On) until = DateTime.UtcNow.AddSeconds(20); } catch (InvalidOperationException e) { Tell(e.Message == "no window" ? "سەرەتا بەرنامەیەک بکەرەوە" : e.Message == "not open" ? "ئەوە کراوە نییە" : e.Message == "not installed" ? "ئەم بەرنامەیە لەم کۆمپیوتەرە نییە" : "Windows ڕێگەی نەدا"); App.Log(e); } catch (Exception e) { App.Log(e); Tell("نەکرا"); }
        }
    }

    sealed class ControlWindow : Tool
    {
        readonly StackPanel mine = new StackPanel(), now = new StackPanel();
        public ControlWindow() : base("کۆنترۆڵ بە دەنگ", 500, true)
        {
            Body.Children.Add(Ui.Text("کۆنترۆڵ بە دەنگ", 24, true)); Body.Add(now, 10); Draw(); Activated += (s, e) => Draw();
            Body.Add(Ui.Text("سەرەتا ناوی بڵێ، ئینجا فەرمانەکە: «کۆپیکار یوتیوب بکەرەوە». دوای هەر فەرمانێک 8 چرکە گوێ دەگرێت بەبێ ناو.", 14), 10);
            void H(string t, string x) { Body.Add(Ui.Text(t, 15, true), 14); Body.Add(Ui.Text(x, 14, false, Ui.Muted), 3); }
            H("کردنەوە و داخستن", "یوتیوب بکەرەوە  ·  واتساپ بکەرەوە  ·  ئێکسڵ بکەرەوە  ·  دایبخە  ·  پەنجەرەکە دابخە"); H("گەڕان", "لە یوتیوب بگەڕێ بۆ قورئان  ·  سێرچی نرخی ئایفۆن بکە"); H("کلیک بەبێ ماوس", "ژمارەکان  ←  «دوازدە»\nخانەکان  ←  «پێنج»  ←  «کلیک»"); H("پەڕە", "بڕۆ خوارەوە  ·  بڕۆ سەرەوە  ·  بگەڕێوە  ·  تابی نوێ  ·  نوێی بکەوە"); H("نووسین", "بنووسە سڵاو چۆنی  ·  ئینتەر  ·  کۆپی بکە  ·  پەیست بکە  ·  سەیڤ بکە"); H("دەنگ و ڤیدیۆ", "بیوەستێنە  ·  دەنگ بەرز بکە  ·  بێدەنگی بکە"); H("پەشیمانبوونەوە", "مەکە  ·  نا  ·  گوێ مەگرە");
            Body.Add(Ui.Text("ناوی خۆم", 18, true), 20); Body.Add(Ui.Text("ناوێک بۆ بەرنامە یان سایتێک دابنێ، ئینجا بڵێ «… بکەرەوە».", 13, false, Ui.Muted), 3); var n = Field(); var g = Field(); g.FlowDirection = FlowDirection.LeftToRight;
            Body.Add(Ui.Row(Ui.Text("ناو", 13, true), Ui.Text("لینک یان فایلی بەرنامە", 13, true)), 8); Body.Add(Ui.Row(n, g), 3); var msg = Ui.Text("", 13, false, Ui.Muted);
            Body.Add(Ui.Row(Ui.Button("هەڵبژاردنی بەرنامە", false, () => { var d = new Microsoft.Win32.OpenFileDialog { Filter = "بەرنامە|*.exe;*.lnk|هەموو|*.*", DereferenceLinks = false }; if (d.ShowDialog() == true) g.Text = d.FileName; }), Ui.Button("زیادکردن", true, () =>
            { var go = g.Text.Trim(); if (Regex.IsMatch(go, @"^[\w-]+(\.[\w-]+)+(/|$)") && !File.Exists(go)) go = "https://" + go; if (n.Text.Trim().Length < 2 || !(File.Exists(go) || Directory.Exists(go) || Uri.TryCreate(go, UriKind.Absolute, out var u) && (u.Scheme == "https" || u.Scheme == "http"))) { msg.Text = "ناو و لینک یان فایلێکی دروست بنووسە"; return; } Control.Owns.RemoveAll(o => o.Name == n.Text.Trim()); Control.Owns.Add(new Control.Own { Name = n.Text.Trim(), Go = go }); try { Control.SaveOwns(); msg.Text = "زیاد کرا ✓"; } catch (Exception e) { App.Log(e); msg.Text = "پاشەکەوت نەکرا"; } n.Clear(); g.Clear(); Mine(); })), 8); Body.Add(msg, 4); Body.Add(mine, 4); Mine();
        }
        void Draw() { now.Children.Clear(); now.Children.Add(Ui.Button(HandsFree.On ? "وەستاندنی گوێگرتن" : "دەستپێکردنی گوێگرتن", !HandsFree.On, () => { HandsFree.Set(!HandsFree.On); Draw(); }, 17)); }
        void Mine() { mine.Children.Clear(); foreach (var o in Control.Owns.ToList()) { var d = new DockPanel(); var x = Ui.Button("✕", false, () => { Control.Owns.Remove(o); try { Control.SaveOwns(); } catch (Exception e) { App.Log(e); } Mine(); }, 12); x.MinHeight = 26; x.Padding = new Thickness(9, 2, 9, 3); DockPanel.SetDock(x, Dock.Right); d.Children.Add(x); d.Children.Add(Ui.Text(o.Name + "  ←  " + o.Go, 14)); mine.Add(d, 6); } }
    }
}
