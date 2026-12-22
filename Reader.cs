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
                using (var look = new ImageAttributes())
                {
                    if (Dark(b))
                    {
                        // the models were made for dark letters on a light page
                        var c = b.GetPixel(0, 0); g.Clear(Color.FromArgb(255 - c.R, 255 - c.G, 255 - c.B));
                        look.SetColorMatrix(new ColorMatrix(new[] { new float[] { -1, 0, 0, 0, 0 }, new float[] { 0, -1, 0, 0, 0 }, new float[] { 0, 0, -1, 0, 0 }, new float[] { 0, 0, 0, 1, 0 }, new float[] { 1, 1, 1, 0, 1 } }));
                    }
                    look.SetWrapMode(WrapMode.TileFlipXY);
                    g.DrawImage(b, new Rectangle(pad, pad, w, h), 0, 0, b.Width, b.Height, GraphicsUnit.Pixel, look);
                }
            }
            o.SetResolution(300, 300);
            return ToPix(o);
            }
        }

        static bool Dark(Bitmap b)
        {
            double sum = 0; int n = 0;
            for (int y = 0; y < b.Height; y += Math.Max(1, b.Height / 40)) for (int x = 0; x < b.Width; x += Math.Max(1, b.Width / 40)) { sum += b.GetPixel(x, y).GetBrightness(); n++; }
            return sum / n < .4;
        }

        static Pix ToPix(Bitmap b)
        {
            using (var m = new MemoryStream()) { b.Save(m, ImageFormat.Bmp); return Pix.LoadFromMemory(m.ToArray()); }
        }

        static int Letters(Line l) => l.Text.Count(char.IsLetterOrDigit);

        /// The engine's own page layout breaks up a picture that holds only a line or two, so those are cut into lines here.
        static IEnumerable<string> Best(Bitmap b, double k, string lang, float sure)
        {
            var bands = Bands(b);
            List<Line> byLine = bands.Count > 0 && bands.Count <= 3 ? ByLine(b, bands, lang, sure) : null, page = null;
            if (byLine != null && Sure(byLine) >= 75) return byLine.Select(l => l.Text);
            using (var pix = Enlarge(b, k)) page = Text(pix, lang, sure);
            if (byLine == null && Sure(page) < 75 && bands.Count > 0 && bands.Count <= 60 && sure < 60) byLine = ByLine(b, bands, lang, sure);
            double Score(List<Line> x) => x == null ? -1 : x.Sum(l => Math.Max(0, l.Conf - 50) * Letters(l));
            return (Score(byLine) > Score(page) ? byLine : page).Select(l => l.Text);
        }

        static double Sure(List<Line> x) { double n = x.Sum(Letters); return n == 0 ? 0 : x.Sum(l => l.Conf * Letters(l)) / n; }

        static List<Line> ByLine(Bitmap b, List<Rectangle> bands, string lang, float sure)
        {
            var all = new List<Line>();
            foreach (var r in bands)
                using (var cut = b.Clone(r, PixelFormat.Format24bppRgb))
                using (var pix = Enlarge(cut, Math.Max(.2, Math.Min(4, 52.0 / r.Height))))
                    all.AddRange(Text(pix, lang, sure, PageSegMode.SingleLine));
            return all;
        }

        /// Rows of ink, top to bottom, on an even background.
        static List<Rectangle> Bands(Bitmap b)
        {
            int w = b.Width, h = b.Height; var d = b.LockBits(new Rectangle(0, 0, w, h), ImageLockMode.ReadOnly, PixelFormat.Format24bppRgb);
            var p = new byte[d.Stride * h]; Marshal.Copy(d.Scan0, p, 0, p.Length); int stride = d.Stride; b.UnlockBits(d);
            var gray = new byte[w * h]; var count = new int[256];
            for (int y = 0, i = 0; y < h; y++) for (int x = 0, o = y * stride; x < w; x++, o += 3, i++) { byte v = (byte)((p[o] * 29 + p[o + 1] * 150 + p[o + 2] * 77) >> 8); gray[i] = v; count[v]++; }
            int back = 0, best = -1; for (int v = 0; v < 256; v++) { int n = 0; for (int q = Math.Max(0, v - 6); q <= Math.Min(255, v + 6); q++) n += count[q]; if (n > best) { best = n; back = v; } }
            var list = new List<Rectangle>(); if (best < w * h * .5) return list;
            var rows = new List<int[]>(); int[] now = null;
            for (int y = 0; y < h; y++)
            {
                int l = -1, r = -1; for (int x = 0, i = y * w; x < w; x++, i++) if (Math.Abs(gray[i] - back) > 60) { if (l < 0) l = x; r = x; }
                if (l < 0) { now = null; continue; }
                if (now == null) rows.Add(now = new[] { y, y, l, r }); else { now[1] = y; now[2] = Math.Min(now[2], l); now[3] = Math.Max(now[3], r); }
            }
            if (rows.Count == 0) return list;
            int tall = rows.Max(r => r[1] - r[0] + 1);
            // dots and accents belong to the nearest line
            for (int i = 0; i < rows.Count; i++)
            {
                if (rows.Count == 1 || rows[i][1] - rows[i][0] + 1 >= tall * .4) continue;
                int up = i > 0 ? rows[i][0] - rows[i - 1][1] : int.MaxValue, down = i < rows.Count - 1 ? rows[i + 1][0] - rows[i][1] : int.MaxValue;
                if (Math.Min(up, down) > tall * .5) continue;
                var to = rows[up < down ? i - 1 : i + 1]; to[0] = Math.Min(to[0], rows[i][0]); to[1] = Math.Max(to[1], rows[i][1]); to[2] = Math.Min(to[2], rows[i][2]); to[3] = Math.Max(to[3], rows[i][3]);
                rows.RemoveAt(i); i = Math.Max(-1, i - 2);
            }
            foreach (var r in rows)
            {
                int high = r[1] - r[0] + 1; if (high < 6) continue; int pad = Math.Max(2, high / 6);
                list.Add(Rectangle.FromLTRB(Math.Max(0, r[2] - pad * 2), Math.Max(0, r[0] - pad), Math.Min(w, r[3] + 1 + pad * 2), Math.Min(h, r[1] + 1 + pad)));
            }
            return list;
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

        static List<Line> Text(Pix pix, string lang, float sure, PageSegMode how = PageSegMode.Auto)
        {
            var lines = Lines(pix, lang == "en" ? "eng" : "Arabic", how);
            if (lang != "en") Reread(pix, lines, "eng", l => TextTools.MostlyLatin(l.Text), 0);
            if (lang == "ku" || lang == "auto" && lines.Any(l => TextTools.LooksKurdish(l.Text)))
                Reread(pix, lines, "ckb", l => TextTools.Latin(l.Text) <= 2, 25);
            if (lang != "ar") foreach (var l in lines) if (TextTools.LooksKurdish(l.Text)) l.Text = TextTools.FixKurdish(l.Text);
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
