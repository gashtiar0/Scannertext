using System;
using System.Collections.Generic;
using System.Drawing;
using System.Drawing.Drawing2D;
using System.Drawing.Imaging;
using System.IO;
using System.Linq;
using System.Runtime.InteropServices;
using Tesseract;
using ZXing;
using TRect = Tesseract.Rect;
using ImageFormat = System.Drawing.Imaging.ImageFormat;

namespace Kopikar
{
    /// Reads text, numbers and codes from a picture. Everything stays on this computer.
    static class Reader
    {
        sealed class Line { public string Text; public float Conf; public TRect Box; }

        static readonly Dictionary<string, TesseractEngine> Engines = new Dictionary<string, TesseractEngine>();
        static readonly object Gate = new object();

        static TesseractEngine Engine(string lang)
        {
            if (!Engines.TryGetValue(lang, out var e))
                Engines[lang] = e = new TesseractEngine(Path.Combine(AppDomain.CurrentDomain.BaseDirectory, "tessdata"), lang, EngineMode.LstmOnly);
            return e;
        }

        public static void Warm() { lock (Gate) { Engine("Arabic"); Engine("ckb"); Engine("eng"); } }

        /// mode: all, num, code or text. lang: auto, ku, ar or en.
        public static string Read(Bitmap picture, string mode, string lang, float sure = 35)
        {
            lock (Gate)
            {
                var parts = new List<string>();
                if (mode == "all" || mode == "code") parts.AddRange(Codes(picture));
                if (mode == "code") return string.Join("\r\n", parts);
                double k = Math.Max(1, Math.Min(3, Math.Sqrt(14e6 / ((double)picture.Width * picture.Height))));
                if (mode == "num") using (var pix = Enlarge(picture, k)) parts.AddRange(Numbers(pix));
                else parts.AddRange(Best(picture, k, lang, sure));
                return string.Join("\r\n", parts);
            }
        }

        /// Screen letters are small; the models want them about three times larger.
        static Pix Enlarge(Bitmap b, double k)
        {
            int pad = 24, w = (int)(b.Width * k), h = (int)(b.Height * k);
            using (var o = new Bitmap(w + pad * 2, h + pad * 2, PixelFormat.Format24bppRgb))
            {
            using (var g = Graphics.FromImage(o))
            {
                g.Clear(b.GetPixel(0, 0));
                g.InterpolationMode = InterpolationMode.HighQualityBicubic;
                g.PixelOffsetMode = PixelOffsetMode.HighQuality;
                g.DrawImage(b, new Rectangle(pad, pad, w, h));
            }
            o.SetResolution(300, 300);
            return ToPix(o);
            }
        }

        static Pix ToPix(Bitmap b)
        {
            using (var m = new MemoryStream()) { b.Save(m, ImageFormat.Bmp); return Pix.LoadFromMemory(m.ToArray()); }
        }

        /// Large letters read better smaller, and a single line better as one block, so a weak reading is tried again.
        static IEnumerable<string> Best(Bitmap b, double k, string lang, float sure)
        {
            List<Line> best = null; double top = -1;
            foreach (var (scale, how) in new[] { (k, PageSegMode.Auto), (k / 2, PageSegMode.Auto), (k / 2, PageSegMode.SingleBlock), (k, PageSegMode.SingleBlock) })
            {
                List<Line> now; using (var pix = Enlarge(b, scale)) now = Text(pix, lang, sure, how);
                double letters = now.Sum(l => l.Text.Count(char.IsLetterOrDigit)), score = now.Sum(l => Math.Max(0, l.Conf - 50) * l.Text.Count(char.IsLetterOrDigit));
                if (score > top) { top = score; best = now; }
                if (letters > 0 && now.Sum(l => l.Conf * l.Text.Count(char.IsLetterOrDigit)) / letters >= 82 || sure > 60) break;
            }
            return best.Select(l => l.Text);
        }

        static List<Line> Lines(Pix pix, string lang, PageSegMode how = PageSegMode.Auto)
        {
            var list = new List<Line>();
            using (var page = Engine(lang).Process(pix, how))
            using (var it = page.GetIterator())
            {
                it.Begin();
                do
                {
                    var t = TextTools.Clean(it.GetText(PageIteratorLevel.TextLine));
                    if (t.Length > 0 && it.TryGetBoundingBox(PageIteratorLevel.TextLine, out var r))
                        list.Add(new Line { Text = t, Conf = it.GetConfidence(PageIteratorLevel.TextLine), Box = r });
                } while (it.Next(PageIteratorLevel.TextLine));
            }
            return list;
        }

        static List<Line> Text(Pix pix, string lang, float sure, PageSegMode how)
        {
            var lines = Lines(pix, lang == "en" ? "eng" : "Arabic", how);
            if (lang != "en") Reread(pix, lines, "eng", l => TextTools.MostlyLatin(l.Text), 0);
            if (lang == "ku" || lang == "auto" && lines.Any(l => TextTools.LooksKurdish(l.Text)))
                Reread(pix, lines, "ckb", l => TextTools.Latin(l.Text) <= 2, 10);
            return lines.Where(l => l.Conf >= sure && TextTools.HasContent(l.Text)).ToList();
        }

        /// The model made for a line's language reads it again; the better reading is kept.
        static void Reread(Pix pix, List<Line> lines, string lang, Func<Line, bool> pick, float slack)
        {
            foreach (var l in lines.Where(pick))
            {
                int pad = Math.Max(4, l.Box.Height / 5);
                int x = Math.Max(0, l.Box.X1 - pad), y = Math.Max(0, l.Box.Y1 - pad);
                var r = new TRect(x, y, Math.Min(pix.Width, l.Box.X2 + pad) - x, Math.Min(pix.Height, l.Box.Y2 + pad) - y);
                using (var page = Engine(lang).Process(pix, r, PageSegMode.SingleLine))
                {
                    var t = TextTools.Clean(page.GetText());
                    var c = page.GetMeanConfidence() * 100;
                    if (t.Length == 0 || c < l.Conf - slack) continue;
                    l.Text = t; l.Conf = c;
                }
            }
        }

        static IEnumerable<string> Numbers(Pix pix)
        {
            List<string> From(string lang, Func<char, bool> digit) => Lines(pix, lang).Where(l => l.Conf >= 60 && l.Text.Any(digit))
                .SelectMany(l => TextTools.Numbers(l.Text)).Distinct().ToList();
            var n = From("eng", c => c >= '0' && c <= '9');
            return n.Count > 0 ? n : From("ckb", c => c >= '\u0660' && c <= '\u0669' || c >= '\u06F0' && c <= '\u06F9');
        }

        /// One pass, for camera pictures.
        public static List<string> QuickCodes(Bitmap b) => Decode(b);

        static IEnumerable<string> Codes(Bitmap b)
        {
            var found = Decode(b);
            if (found.Count > 0) return found;
            using (var big = new Bitmap(b, b.Width * 2, b.Height * 2)) return Decode(big);
        }

        static List<string> Decode(Bitmap b)
        {
            var d = b.LockBits(new Rectangle(0, 0, b.Width, b.Height), ImageLockMode.ReadOnly, PixelFormat.Format32bppArgb);
            var bytes = new byte[d.Stride * d.Height];
            Marshal.Copy(d.Scan0, bytes, 0, bytes.Length);
            b.UnlockBits(d);
            var reader = new BarcodeReaderGeneric { AutoRotate = true };
            reader.Options.TryHarder = true;
            reader.Options.CharacterSet = "UTF-8";
            reader.Options.PossibleFormats = new List<BarcodeFormat> { BarcodeFormat.QR_CODE, BarcodeFormat.DATA_MATRIX, BarcodeFormat.AZTEC,
                BarcodeFormat.PDF_417, BarcodeFormat.EAN_13, BarcodeFormat.EAN_8, BarcodeFormat.UPC_A, BarcodeFormat.UPC_E,
                BarcodeFormat.CODE_128, BarcodeFormat.CODE_39, BarcodeFormat.CODE_93 };
            try
            {
                var r = reader.DecodeMultiple(new RGBLuminanceSource(bytes, b.Width, b.Height, RGBLuminanceSource.BitmapFormat.BGRA32));
                return r == null ? new List<string>() : r.Select(x => x.Text).Distinct().ToList();
            }
            catch (Exception) { return new List<string>(); }
        }
    }
}
