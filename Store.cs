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

        public static List<string> History()
        {
            try { return File.ReadAllLines(HistoryFile).Where(l => l.Length > 0).Select(l => Encoding.UTF8.GetString(Convert.FromBase64String(l))).ToList(); }
            catch (Exception e) when (e is IOException || e is FormatException) { return new List<string>(); }
        }
        public static void SaveHistory(IEnumerable<string> h)
        {
            try { Directory.CreateDirectory(Dir); File.WriteAllLines(HistoryFile, h.Take(200).Select(t => Convert.ToBase64String(Encoding.UTF8.GetBytes(t)))); }
            catch (IOException) { }
        }
        public static void Remember(string t)
        {
            if (!On("keep")) return;
            var h = History(); h.Remove(t); h.Insert(0, t); SaveHistory(h);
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
