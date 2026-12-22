using System.Collections.Generic;
using System.Linq;
using System.Text;
using System.Text.RegularExpressions;

namespace Kopikar
{
    /// Text helpers, the same rules as the phone app.
    static class TextTools
    {
        static readonly Regex Kurdish = new Regex("[ەڕڵۆێڤپچژگټھ]");
        static readonly Regex Number = new Regex(@"(?<![\p{L}0-9.,/\-])\+?[0-9](?:[.,\u066B\u066C/\-]?[0-9])*(?![\p{L}0-9])");
        static readonly Regex Spaced = new Regex(@"(?<![\p{L}0-9.,/\-])(?:[+0][0-9]*(?: [0-9]{2,4}){2,5}|[0-9]{2}(?: [0-9]{6}){2} [0-9])(?![\p{L}0-9])");
        static readonly Regex Phone = new Regex(@"(?<![0-9+])(?:\+|0)(?:[ \-]?[0-9]){9,14}(?![0-9])");
        static readonly Regex Link = new Regex(@"(?:https?://|www\.)[^\s\u0600-\u06FF]+", RegexOptions.IgnoreCase);

        public static string LatinDigits(string s)
        {
            var b = new StringBuilder(s.Length);
            foreach (var c in s)
                b.Append(c >= '\u0660' && c <= '\u0669' ? (char)('0' + c - '\u0660') : c >= '\u06F0' && c <= '\u06F9' ? (char)('0' + c - '\u06F0') : c);
            return b.ToString();
        }

        public static bool LooksKurdish(string s) => Kurdish.IsMatch(s);

        public static string FixKurdish(string s)
        {
            s = s.Replace("\u0647\u200C", "\u06D5").Replace('\u0643', '\u06A9').Replace('\u064A', '\u06CC').Replace('\u0649', '\u06CC');
            s = Regex.Replace(s, @"(?<=\p{L})\u0647(?!\p{L})", "\u06D5");
            return Regex.Replace(s, "\u06D5\u200C(?=\\p{L})", "\u06D5");
        }

        public static string Clean(string s) => Regex.Replace(s ?? "", "[\u200E\u200F\u202A-\u202E\u2066-\u2069]", "").Trim();
        public static int Latin(string s) => s.Count(c => c >= 'A' && c <= 'Z' || c >= 'a' && c <= 'z');
        public static bool MostlyLatin(string s) => Latin(s) > s.Count(c => c >= '\u0600' && c <= '\u06FF' && char.IsLetter(c));
        /// Mostly the same words, as with two camera pictures of one page.
        public static bool Similar(string a, string b)
        {
            var x = new HashSet<string>(Regex.Split(a.Trim(), @"\s+")); var y = new HashSet<string>(Regex.Split(b.Trim(), @"\s+"));
            int small = System.Math.Min(x.Count, y.Count); x.IntersectWith(y); return x.Count * 2 >= small;
        }
        public static bool HasContent(string s) => s.Count(char.IsLetterOrDigit) >= 2;

        /// Prices without thousand marks; spaced phone and IMEI numbers in one piece.
        public static List<string> Numbers(string line)
        {
            var s = Spaced.Replace(LatinDigits(line), m =>
            {
                var v = m.Value.Replace(" ", "");
                return v.Length >= 10 && v.Length <= 16 ? v : m.Value;
            });
            var list = new List<string>();
            foreach (Match m in Number.Matches(s))
            {
                var v = m.Value;
                if (Regex.IsMatch(v, @"^[0-9]{1,3}(?:[.,\u066B\u066C][0-9]{3})+$")) v = Regex.Replace(v, "[^0-9]", "");
                v = v.Replace('\u066B', '.');
                if (v.Count(char.IsDigit) >= 2) list.Add(v);
            }
            return list;
        }

        public static string FindLink(string s) { var m = Link.Match(s); return m.Success ? m.Value.TrimEnd('.', ',', ')', ';') : null; }

        /// First phone number in wa.me form; a local 07xx number becomes 9647xx.
        public static string FindPhone(string s)
        {
            var m = Phone.Match(LatinDigits(Link.Replace(s, " ")));
            if (!m.Success) return null;
            var v = Regex.Replace(m.Value, @"[ \-]", "");
            return v.StartsWith("+") ? v.Substring(1) : v.StartsWith("00") ? v.Substring(2) : "964" + v.Substring(1);
        }
    }
}
