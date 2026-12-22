using System;
using System.Collections.Generic;
using System.Globalization;
using System.IO;
using System.Linq;
using System.Net.Http;
using System.Security.Cryptography;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;
using System.Threading.Tasks;
using System.Web.Script.Serialization;

namespace Kopikar
{
    /// Kurdish speech to text on this computer. The model is fetched once, when the user first wants it.
    static class Listener
    {
        public static string Dir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData), "Kopikar", "voice");
        const string Home = "https://github.com/gashtiar0/Scannertext/releases/download/kopikar-voice-1/";
        static readonly (string name, long size, string sum)[] Files = { ("voice-tokens.txt", 86423, "a7a044c52cb29cbe8b0dc1953e92cefd4ca16b0ed968177b6beab21f9a7d0b31"), ("voice-LICENSE.txt", 11358, "cfc7749b96f63bd31c3c42b5c471bf756814053e847c10f3eb003417bc523d30"), ("voice-model.onnx", 365352120, "e7c4e54ee4c4c47829cc6667d5d00ed8ea7bef1dcfeef0fce766f77752a2726c") };
        static SherpaOnnx.OfflineRecognizer engine;
        static readonly object Gate = new object();
        public static int Megabytes => (int)(Files.Sum(f => f.size) / 1000000);
        public static bool Ready => Files.All(f => { var i = new FileInfo(Path.Combine(Dir, f.name)); return i.Exists && i.Length == f.size; });

        public static async Task Fetch(IProgress<double> progress, CancellationToken stop)
        {
            Directory.CreateDirectory(Dir); long all = Files.Sum(f => f.size), done = 0;
            foreach (var f in Files)
            {
                var path = Path.Combine(Dir, f.name); var part = path + ".part";
                if (File.Exists(path) && new FileInfo(path).Length == f.size) { done += f.size; continue; }
                using (var r = await Net.Http.GetAsync(Home + f.name, HttpCompletionOption.ResponseHeadersRead, stop))
                {
                    r.EnsureSuccessStatusCode();
                    using (var h = SHA256.Create())
                    {
                        using (var from = await r.Content.ReadAsStreamAsync()) using (var to = File.Create(part))
                        {
                            var b = new byte[1 << 17]; int n; long have = 0;
                            while ((n = await from.ReadAsync(b, 0, b.Length, stop)) > 0)
                            {
                                have += n; if (have > f.size) throw new InvalidDataException("size");
                                h.TransformBlock(b, 0, n, null, 0); await to.WriteAsync(b, 0, n, stop); done += n; progress.Report((double)done / all);
                            }
                        }
                        h.TransformFinalBlock(new byte[0], 0, 0);
                        if (string.Concat(h.Hash.Select(x => x.ToString("x2"))) != f.sum) { File.Delete(part); throw new InvalidDataException("checksum"); }
                    }
                }
                if (File.Exists(path)) File.Delete(path); File.Move(part, path);
            }
        }

        public static void Warm() { lock (Gate) Engine(); }
        static SherpaOnnx.OfflineRecognizer Engine()
        {
            if (engine != null) return engine;
            var c = new SherpaOnnx.OfflineRecognizerConfig();
            c.FeatConfig.SampleRate = 16000; c.FeatConfig.FeatureDim = 80; c.DecodingMethod = "greedy_search";
            c.ModelConfig.Omnilingual.Model = Path.Combine(Dir, "voice-model.onnx"); c.ModelConfig.Tokens = Path.Combine(Dir, "voice-tokens.txt");
            c.ModelConfig.NumThreads = Math.Max(1, Math.Min(4, Environment.ProcessorCount / 2)); c.ModelConfig.Provider = "cpu"; c.ModelConfig.Debug = 0;
            return engine = new SherpaOnnx.OfflineRecognizer(c);
        }

        /// samples: 16 kHz, -1 to 1.
        public static string Hear(float[] samples)
        {
            float top = samples.Length == 0 ? 0 : samples.Max(x => Math.Abs(x)); if (top < .004f) return "";
            // quiet microphones are raised, and a little silence keeps the first and last words whole
            var a = new float[samples.Length + 9600]; for (int i = 0; i < samples.Length; i++) a[i + 4800] = samples[i] * (.8f / top);
            lock (Gate) using (var s = Engine().CreateStream()) { s.AcceptWaveform(16000, a); Engine().Decode(s); return TextTools.FixKurdish(Kurdish.Script(s.Result.Text)).Trim(); }
        }
    }

    /// Letters, numbers and sound-alike comparison for Sorani.
    static class Kurdish
    {
        const string From = "abcdefghijklmnopqrstuvwxyz", To = "ەبکدێفگهیجکلمنۆپقرستوڤوخیز";
        /// The model now and then writes a word in Latin letters.
        public static string Script(string s) { var b = new StringBuilder(); foreach (var c in s.ToLowerInvariant()) { int i = From.IndexOf(c); b.Append(i < 0 ? c : To[i]); } return b.ToString(); }

        public static string Fold(string s)
        {
            s = Script(TextTools.LatinDigits(TextTools.FixKurdish(s)));
            s = Regex.Replace(s, "[\\u0640\\u064B-\\u0652\\u200B-\\u200F]", "");
            var b = new StringBuilder(); foreach (var c in s) b.Append(c == 'ص' || c == 'ث' ? 'س' : c == 'ط' ? 'ت' : c == 'ذ' || c == 'ظ' || c == 'ض' ? 'ز' : c == 'آ' || c == 'أ' || c == 'إ' ? 'ا' : c == 'ؤ' ? 'و' : c == 'ة' ? 'ە' : c);
            return b.ToString();
        }

        static readonly Dictionary<string, double> Near = Pairs("ێی.3 ۆو.3 ڕر.2 ڵل.2 ەه.3 ەا.5 پب.5 چج.5 گک.5 جژ.5 چش.5 ژش.5 قک.5 غخ.4 غق.5 حه.3 زس.6 تد.5 عا.4 عئ.3 عه.6 ئا.4 ڤف.4 ڤو.5 نم.6 یئ.6 خه.6 خح.5 گغ.6 زژ.6 سش.6 لر.7 وف.7");
        static Dictionary<string, double> Pairs(string s) { var d = new Dictionary<string, double>(); foreach (var p in s.Split(' ')) { var v = double.Parse("0" + p.Substring(2), CultureInfo.InvariantCulture); d["" + p[0] + p[1]] = v; d["" + p[1] + p[0]] = v; } return d; }
        static double Drop(char c) => c == 'ە' || c == 'ه' || c == 'ئ' ? .5 : c == 'ی' || c == 'و' || c == 'ا' ? .8 : 1;

        /// 1 is the same, 0 is nothing alike. Letters that sound close cost less.
        public static double Like(string a, string b)
        {
            a = Fold(a); b = Fold(b); if (a.Length == 0 || b.Length == 0) return 0; if (a == b) return 1;
            var d = new double[a.Length + 1, b.Length + 1];
            for (int i = 1; i <= a.Length; i++) d[i, 0] = d[i - 1, 0] + Drop(a[i - 1]); for (int j = 1; j <= b.Length; j++) d[0, j] = d[0, j - 1] + Drop(b[j - 1]);
            for (int i = 1; i <= a.Length; i++) for (int j = 1; j <= b.Length; j++)
            {
                double sub = a[i - 1] == b[j - 1] ? 0 : Near.TryGetValue("" + a[i - 1] + b[j - 1], out var v) ? v : 1;
                d[i, j] = Math.Min(d[i - 1, j - 1] + sub, Math.Min(d[i - 1, j] + Drop(a[i - 1]), d[i, j - 1] + Drop(b[j - 1])));
            }
            return Math.Max(0, 1 - d[a.Length, b.Length] / Math.Max(a.Length, b.Length));
        }

        static readonly (string word, long value)[] Numbers = { ("یەک", 1), ("دوو", 2), ("سێ", 3), ("چوار", 4), ("پێنج", 5), ("شەش", 6), ("حەوت", 7), ("هەشت", 8), ("نۆ", 9), ("دە", 10), ("یازدە", 11), ("یانزە", 11), ("دوازدە", 12), ("دوانزە", 12), ("سیازدە", 13), ("سیانزە", 13),
            ("چواردە", 14), ("پازدە", 15), ("پانزە", 15), ("شازدە", 16), ("شانزە", 16), ("حەڤدە", 17), ("هەژدە", 18), ("نۆزدە", 19), ("بیست", 20), ("سی", 30), ("چل", 40), ("پەنجا", 50), ("شەست", 60), ("حەفتا", 70), ("هەشتا", 80), ("نەوەد", 90), ("سەد", 100), ("هەزار", 1000), ("ملیۆن", 1000000), ("نیو", -1) };
        static readonly long[][] Mix = { new long[] { 3, 30 }, new long[] { 5, 50 }, new long[] { 6, 60 }, new long[] { 7, 70 }, new long[] { 8, 80 }, new long[] { 15, 16 }, new long[] { 4, 40 }, new long[] { 9, 90 } };

        /// The number a word stands for, or 0.
        public static long Word(string w)
        {
            if (Regex.IsMatch(w, "^[0-9]+$")) return long.TryParse(w, out var n) ? n : 0;
            var f = Fold(w); if (f.Length < 2) return 0; var best = Numbers.Select(x => (x.value, like: Like(f, x.word), x.word)).OrderByDescending(x => x.like).First();
            return best.like >= (Math.Min(f.Length, best.word.Length) <= 3 ? .84 : .72) ? best.value : 0;
        }

        /// Splits "بیستوپێنج", "٢٥هەزار" and "وپێنج" into their words.
        public static List<string> Words(string s)
        {
            s = Regex.Replace(TextTools.LatinDigits(s), @"(?<=[0-9])[,٬](?=[0-9]{3})", ""); s = Regex.Replace(s, @"(?<=[0-9])(?=\p{L})|(?<=\p{L})(?=[0-9])", " ");
            var o = new List<string>();
            foreach (var w in Regex.Split(s, @"[^\p{L}\p{M}0-9\u200C]+").Where(x => x.Length > 0))
            {
                if (Word(w) != 0) { o.Add(w); continue; }
                bool cut = false;
                for (int i = 0; i < w.Length - 1 && !cut; i++)
                {
                    if (w[i] != 'و') continue; var l = w.Substring(0, i); var r = w.Substring(i + 1);
                    if (r.Length > 1 && Word(r) != 0 && (l.Length == 0 || Word(l) != 0)) { if (l.Length > 0) o.Add(l); o.Add("و"); o.Add(r); cut = true; }
                }
                for (int i = 2; i < w.Length - 2 && !cut; i++) if (Word(w.Substring(0, i)) != 0 && Word(w.Substring(i)) >= 100) { o.Add(w.Substring(0, i)); o.Add(w.Substring(i)); cut = true; }
                if (!cut) o.Add(w);
            }
            return o;
        }

        public static long Value(IEnumerable<long> parts)
        {
            long total = 0, now = 0, last = 1;
            foreach (var v in parts)
                if (v == -1) { if (now == 0) total += last / 2; else now += 0; }
                else if (v == 100) { now = Math.Max(1, now % 100) * 100 + now / 100 * 100 * (now % 100 == 0 ? 0 : 1); last = 100; }
                else if (v == 1000 || v == 1000000) { total += Math.Max(1, now) * v; now = 0; last = v; }
                else now += v;
            return total + now;
        }

        /// The first run of number words, its place, and other amounts it is easily mistaken for.
        public static (int at, int count, long value, List<long> others) Amount(List<string> w)
        {
            for (int i = 0; i < w.Count; i++)
            {
                if (Word(w[i]) <= 0) continue; var parts = new List<long>(); int j = i, end = i;
                while (j < w.Count) { var v = Word(w[j]); if (v != 0) { parts.Add(v); j++; end = j; } else if (Fold(w[j]) == "و" && j + 1 < w.Count && Word(w[j + 1]) != 0) j++; else break; }
                long value = Value(parts); var others = new List<long>();
                for (int k = 0; k < parts.Count; k++) foreach (var m in Mix) { int q = Array.IndexOf(m, parts[k]); if (q >= 0) { var p = parts.ToList(); p[k] = m[1 - q]; others.Add(Value(p)); } }
                // in a shop "twenty five" means twenty five thousand
                if (value < 250) { others = others.Select(x => x * 1000).Concat(new[] { value }).ToList(); value *= 1000; }
                return (i, end - i, value, others.Where(x => x != value).Distinct().Take(3).ToList());
            }
            return (-1, 0, 0, new List<long>());
        }
    }

    enum Act { Text, Debt, Paid, Balance, Label, Camera, Screen, List, Find, Debts }

    sealed class Command
    {
        public Act Act; public string Name = "", Heard = ""; public long Amount; public List<long> Others = new List<long>();

        static readonly (string word, Act act)[] Verbs = { ("قەرز", Act.Debt), ("قەرزە", Act.Debt), ("قەرزی", Act.Debt), ("قەرزدارە", Act.Debt), ("قەرزەکان", Act.Debts), ("دایەوە", Act.Paid), ("دایەوه", Act.Paid), ("گەڕاندەوە", Act.Paid), ("گەڕاندیەوە", Act.Paid), ("واسڵ", Act.Paid), ("واسڵی", Act.Paid), ("هێنایەوە", Act.Paid),
            ("بارکۆد", Act.Label), ("لەیبڵ", Act.Label), ("کامێرا", Act.Camera), ("شاشە", Act.Screen), ("سکان", Act.Screen), ("لیست", Act.List), ("بگەڕێ", Act.Find), ("بنووسە", Act.Text) };
        static readonly string[] Ask = { "چەندە", "چەند", "چەندی", "چەنە" }, Skip = { "دینار", "دینارە", "دیناری", "بۆ", "لە", "لای", "ناو", "تۆمار", "بکە", "بکەوە", "کرد", "کردەوە", "ئەمڕۆ", "و", "بەڕێز", "بکەرەوە", "بنێ", "دابنێ", "هەیە", "نرخ", "نرخی" };

        public static Command Parse(string text)
        {
            var c = new Command { Heard = text.Trim() }; var w = Kurdish.Words(text); if (w.Count == 0) return c;
            int at = -1; double top = .74; bool ask = w.Any(x => Ask.Any(a => Kurdish.Like(x, a) >= .85));
            for (int i = 0; i < w.Count; i++)
            {
                if (Kurdish.Word(w[i]) != 0) continue;
                foreach (var (word, act) in Verbs) { var l = Kurdish.Like(w[i], word); if (l > top) { top = l; at = i; c.Act = act; } }
            }
            var (n, count, value, others) = Kurdish.Amount(w);
            // the short word for "gave" sounds like "ten", so it counts only at the end
            if ((at < 0 || c.Act == Act.Text) && n >= 0 && new[] { "دا", "داوە", "دای" }.Contains(Kurdish.Fold(w[w.Count - 1]))) { c.Act = Act.Paid; at = w.Count - 1; }
            if (at < 0) return c;
            if (c.Act == Act.Debt && ask) c.Act = Act.Balance;
            if (c.Act == Act.Text || c.Act == Act.Find) { c.Name = string.Join(" ", w.Skip(at + 1)); if (c.Name.Length == 0) c.Name = string.Join(" ", w.Take(at)); return c; }
            c.Amount = value; c.Others = others;
            c.Name = string.Join(" ", w.Where((x, i) => i != at && !(n >= 0 && i >= n && i < n + count) && !Skip.Contains(Kurdish.Fold(x)) && !Skip.Contains(x) && !Ask.Any(a => Kurdish.Like(x, a) >= .85)));
            if ((c.Act == Act.Debt || c.Act == Act.Paid) && value == 0) c.Act = Act.Balance;
            if (c.Act == Act.Balance && c.Name.Length == 0) c.Act = Act.Debts;
            return c;
        }
    }

    /// Who owes what. Kept in one file on this computer, with a copy of the version before.
    static class Debts
    {
        public sealed class Entry { public long Amount { get; set; } public string Note { get; set; } public string At { get; set; } }
        public sealed class Person { public string Name { get; set; } public string Phone { get; set; } = ""; public List<string> Sounds { get; set; } = new List<string>(); public List<Entry> Entries { get; set; } = new List<Entry>(); [ScriptIgnore] public long Total => Entries.Sum(e => e.Amount); }
        static List<Person> people;
        static string Path1 => Path.Combine(Store.Dir, "debts.json");
        public static bool Broken;
        public static List<Person> People { get { if (people == null) people = Load(); return people; } }
        public static void Forget() => people = null;

        static List<Person> Load()
        {
            foreach (var f in new[] { Path1, Path1 + ".bak" })
            {
                if (!File.Exists(f)) continue;
                try { return new JavaScriptSerializer { MaxJsonLength = int.MaxValue }.Deserialize<List<Person>>(File.ReadAllText(f, Encoding.UTF8)) ?? throw new InvalidDataException(); }
                catch (Exception e) { App.Log(e); Broken = true; try { File.Copy(f, f + ".broken-" + DateTime.Now.ToString("yyyyMMddHHmmss"), true); } catch (IOException) { } }
            }
            return new List<Person>();
        }
        /// Throws when it cannot be written, so nothing is reported as saved that is not.
        public static void Save()
        {
            Directory.CreateDirectory(Store.Dir); var tmp = Path1 + ".tmp"; File.WriteAllText(tmp, new JavaScriptSerializer { MaxJsonLength = int.MaxValue }.Serialize(People), new UTF8Encoding(false));
            if (File.Exists(Path1)) File.Replace(tmp, Path1, Path1 + ".bak"); else File.Move(tmp, Path1);
        }

        public static Person Exact(string name) => People.FirstOrDefault(p => Kurdish.Fold(p.Name) == Kurdish.Fold(name.Trim()));
        /// The customer a spoken name most sounds like, with corrections learned from earlier.
        public static Person Match(string heard)
        {
            if (heard.Trim().Length == 0) return null;
            var best = People.Select(p => (p, like: new[] { p.Name }.Concat(p.Sounds).Max(n => Kurdish.Like(n, heard)))).OrderByDescending(x => x.like).ToList();
            if (best.Count == 0 || best[0].like < .7 || best.Count > 1 && best[0].like < .999 && best[0].like - best[1].like < .06) return null; return best[0].p;
        }
        public static Person Add(string name, long amount, string heard, string note = "")
        {
            var p = Exact(name); bool made = p == null; if (made) { p = new Person { Name = name.Trim() }; People.Add(p); }
            var e = new Entry { Amount = amount, Note = note, At = DateTime.Now.ToString("yyyy-MM-dd HH:mm") }; p.Entries.Add(e); bool learned = false;
            if (!string.IsNullOrWhiteSpace(heard) && Kurdish.Fold(heard) != Kurdish.Fold(p.Name) && !p.Sounds.Contains(heard) && p.Sounds.Count < 12) { p.Sounds.Add(heard); learned = true; }
            try { Save(); } catch { p.Entries.Remove(e); if (learned) p.Sounds.Remove(heard); if (made) People.Remove(p); throw; }
            return p;
        }
        public static string Message(Person p)
        {
            var last = p.Entries.LastOrDefault(); var s = "سڵاو بەڕێز " + p.Name + "\n";
            if (last != null && last.Amount > 0) s += "قەرزی نوێ: " + Money.Show(last.Amount) + " دینار\nقەرزی پێشوو: " + Money.Show(p.Total - last.Amount) + " دینار\n";
            else if (last != null) s += "گەیشت: " + Money.Show(-last.Amount) + " دینار، سوپاس\n";
            return s + "کۆی گشتی: " + Money.Show(p.Total) + " دینار";
        }
    }
}
