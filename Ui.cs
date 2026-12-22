using System;
using System.Collections.Generic;
using System.IO;
using System.Media;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Data;
using System.Windows.Input;
using System.Windows.Media;

namespace Kopikar
{
    static class Ui
    {
        public static Brush B(string hex) { var b = (SolidColorBrush)new BrushConverter().ConvertFromString(hex); b.Freeze(); return b; }
        public static readonly Brush Brand = B("#0E7C66"), Ink = B("#14231F"), Muted = B("#5B6B66"), Soft = B("#DDEBE6"), Paper = B("#F3F6F4"), Card = B("#FFFFFF");
        public static readonly FontFamily Font = new FontFamily("Segoe UI");

        public static TextBlock Text(string s, double size = 14, bool bold = false, Brush color = null) => new TextBlock
        { Text = s, FontSize = size, FontWeight = bold ? FontWeights.SemiBold : FontWeights.Normal, Foreground = color ?? Ink, TextWrapping = TextWrapping.Wrap };

        static ControlTemplate template;
        static ControlTemplate Template()
        {
            if (template != null) return template;
            var border = new FrameworkElementFactory(typeof(Border));
            border.SetValue(Border.CornerRadiusProperty, new CornerRadius(9));
            border.SetBinding(Border.BackgroundProperty, new Binding("Background") { RelativeSource = RelativeSource.TemplatedParent });
            border.SetBinding(Border.PaddingProperty, new Binding("Padding") { RelativeSource = RelativeSource.TemplatedParent });
            var c = new FrameworkElementFactory(typeof(ContentPresenter));
            c.SetValue(FrameworkElement.HorizontalAlignmentProperty, HorizontalAlignment.Center);
            c.SetValue(FrameworkElement.VerticalAlignmentProperty, VerticalAlignment.Center);
            border.AppendChild(c);
            template = new ControlTemplate(typeof(Button)) { VisualTree = border };
            foreach (var (p, o) in new[] { (UIElement.IsMouseOverProperty, 0.88), (UIElement.IsKeyboardFocusedProperty, 0.88), (System.Windows.Controls.Primitives.ButtonBase.IsPressedProperty, 0.7), })
            {
                var t = new Trigger { Property = p, Value = true };
                t.Setters.Add(new Setter(UIElement.OpacityProperty, o));
                template.Triggers.Add(t);
            }
            return template;
        }

        public static Button Button(string s, bool primary, Action click, double size = 14)
        {
            var b = new Button { Content = s, FontSize = size, FontWeight = FontWeights.SemiBold, Background = primary ? Brand : Soft, Foreground = primary ? Brushes.White : Ink,
                Padding = new Thickness(12, 8, 12, 9), Cursor = Cursors.Hand, Template = Template(), MinHeight = 38 };
            b.Click += (x, e) => click();
            return b;
        }

        public static Grid Row(params UIElement[] items)
        {
            var g = new Grid();
            for (int i = 0; i < items.Length; i++)
            {
                g.ColumnDefinitions.Add(new ColumnDefinition());
                if (items[i] is FrameworkElement f) f.Margin = new Thickness(i == 0 ? 0 : 4, 0, i == items.Length - 1 ? 0 : 4, 0);
                Grid.SetColumn(items[i], i);
                g.Children.Add(items[i]);
            }
            return g;
        }

        public static UIElement Choices(string key, string def, (string id, string label)[] options, Action changed)
        {
            var now = Store.Get(key, def);
            var list = new List<UIElement>();
            foreach (var (id, label) in options)
                list.Add(Button(label, id == now, () => { Store.Set(key, id); changed(); }, 13));
            return Row(list.ToArray());
        }
        public static UIElement Modes(Action changed) => Choices("mode", "all", new[] { ("all", "هەموو"), ("num", "ژمارە"), ("code", "بارکۆد"), ("text", "نووسین") }, changed);
        public static UIElement Langs(Action changed) => Choices("lang", "auto", new[] { ("auto", "خۆکار"), ("ku", "کوردی"), ("ar", "عەرەبی"), ("en", "English") }, changed);

        public static T Gap<T>(this T e, double top) where T : FrameworkElement { e.Margin = new Thickness(0, top, 0, 0); return e; }
        public static void Add(this Panel p, UIElement e, double top) { if (e is FrameworkElement f) f.Gap(top); p.Children.Add(e); }

        public static bool Copy(string s)
        {
            for (int i = 0; i < 8; i++)
                try { Clipboard.SetDataObject(s, true); return true; }
                catch (System.Runtime.InteropServices.COMException) { System.Threading.Thread.Sleep(40); }
            return false;
        }

        public static bool CopyPicture(System.Windows.Media.Imaging.BitmapSource b)
        {
            for (int i = 0; i < 8; i++)
                try { Clipboard.SetImage(b); return true; }
                catch (System.Runtime.InteropServices.COMException) { System.Threading.Thread.Sleep(40); }
            return false;
        }

        static SoundPlayer player;
        /// The double "toot toot" of a shop scanner.
        public static void Beep()
        {
            if (!Store.On("beep")) return;
            try
            {
                if (player == null)
                {
                    const int rate = 44100; int on = rate * 75 / 1000, gap = rate * 55 / 1000, fade = rate * 4 / 1000, n = on * 2 + gap;
                    var m = new MemoryStream(); var w = new BinaryWriter(m);
                    w.Write("RIFF".ToCharArray()); w.Write(36 + n * 2); w.Write("WAVEfmt ".ToCharArray()); w.Write(16); w.Write((short)1); w.Write((short)1);
                    w.Write(rate); w.Write(rate * 2); w.Write((short)2); w.Write((short)16); w.Write("data".ToCharArray()); w.Write(n * 2);
                    for (int i = 0; i < n; i++)
                    {
                        int k = i < on ? i : i - on - gap;
                        double env = k < 0 ? 0 : Math.Min(1, Math.Min(k, on - 1 - k) / (double)fade);
                        w.Write((short)(Math.Sin(2 * Math.PI * 2730 * k / rate) * env * 12000));
                    }
                    m.Position = 0; player = new SoundPlayer(m); player.Load();
                }
                player.Play();
            }
            catch (Exception e) when (e is InvalidOperationException || e is TimeoutException) { }
        }
    }
}
