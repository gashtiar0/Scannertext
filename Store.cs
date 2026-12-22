using System;
using System.Collections.Generic;
using System.IO;
using System.Linq;
using System.Text;
using Microsoft.Win32;

namespace Kopikar
{
    /// Settings and history, kept only on this computer.
    static class Store
    {
        public static string Dir = Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.ApplicationData), "Kopikar");
        static Dictionary<string, string> values;
        static Dictionary<string, string> Values => values ?? (values = Load());
        static string SettingsFile => Path.Combine(Dir, "settings.txt");
        static string HistoryFile => Path.Combine(Dir, "history.txt");

        static Dictionary<string, string> Load()
        {
            var d = new Dictionary<string, string>();
            try { foreach (var l in File.ReadAllLines(SettingsFile)) { int i = l.IndexOf('='); if (i > 0) d[l.Substring(0, i)] = l.Substring(i + 1); } }
            catch (IOException) { }
            return d;
        }

        public static string Get(string k, string def) => Values.TryGetValue(k, out var v) ? v : def;
        public static bool On(string k, bool def = true) => Get(k, def ? "1" : "0") == "1";
        public static void Set(string k, string v)
        {
            Values[k] = v;
            try { Directory.CreateDirectory(Dir); File.WriteAllLines(SettingsFile, Values.Select(p => p.Key + "=" + p.Value)); }
            catch (IOException) { }
        }

        public sealed class Past { public string Text; public bool Pin; }
        /// A line starting with * is pinned.
        public static List<Past> History()
        {
            try { return File.ReadAllLines(HistoryFile).Where(l => l.Length > 1).Select(l => new Past { Pin = l[0] == '*', Text = Encoding.UTF8.GetString(Convert.FromBase64String(l.TrimStart('*'))) }).ToList(); }
            catch (Exception e) when (e is IOException || e is FormatException) { return new List<Past>(); }
        }
        public static void SaveHistory(IEnumerable<Past> h)
        {
            try { Directory.CreateDirectory(Dir); File.WriteAllLines(HistoryFile, h.Where(p => p.Pin).Concat(h.Where(p => !p.Pin).Take(500)).Select(p => (p.Pin ? "*" : "") + Convert.ToBase64String(Encoding.UTF8.GetBytes(p.Text)))); }
            catch (IOException) { }
        }
        public static void Remember(string t)
        {
            if (!On("keep")) return;
            var h = History(); var old = h.FirstOrDefault(p => p.Text == t); if (old != null) h.Remove(old); h.Insert(0, new Past { Text = t, Pin = old?.Pin == true }); SaveHistory(h);
        }

        const string RunKey = @"Software\Microsoft\Windows\CurrentVersion\Run";
        public static bool Startup
        {
            get { using (var k = Registry.CurrentUser.OpenSubKey(RunKey)) return k?.GetValue("Kopikar") != null; }
            set
            {
                using (var k = Registry.CurrentUser.CreateSubKey(RunKey))
                    if (value) k.SetValue("Kopikar", "\"" + System.Reflection.Assembly.GetExecutingAssembly().Location + "\" --quiet");
                    else k.DeleteValue("Kopikar", false);
            }
        }
    }
}
