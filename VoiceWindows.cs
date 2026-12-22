using System;
using System.Collections.Generic;
using System.Linq;
using System.Threading;
using System.Threading.Tasks;
using System.Windows;
using System.Windows.Controls;
using System.Windows.Input;
using System.Windows.Media;
using System.Windows.Shapes;
using NAudio.Wave;

namespace Kopikar
{
    /// Listens until the speaker stops.
    sealed class Recorder : IDisposable
    {
        readonly WaveInEvent mic = new WaveInEvent { WaveFormat = new WaveFormat(16000, 16, 1), BufferMilliseconds = 50 }; readonly List<float> all = new List<float>(); double noise = .004; int quiet, loud; bool ended;
        public event Action<double> Level; public event Action<float[]> Done; public event Action<Exception> Failed;
        public static bool Any => WaveInEvent.DeviceCount > 0;
        public Recorder() { mic.DataAvailable += (s, e) => Take(e.Buffer, e.BytesRecorded); mic.RecordingStopped += (s, e) => { if (e.Exception != null && !ended) { ended = true; Failed?.Invoke(e.Exception); } }; }
        public void Start() => mic.StartRecording();
        public void Take(byte[] b, int n)
        {
            if (ended) return; double sum = 0; int c = n / 2; for (int i = 0; i < c; i++) { float v = BitConverter.ToInt16(b, i * 2) / 32768f; all.Add(v); sum += v * v; }
            double r = Math.Sqrt(sum / Math.Max(1, c)); Level?.Invoke(Math.Min(1, r * 9)); int ms = c / 16;
            if (r > Math.Max(.012, noise * 3)) { loud += ms; quiet = 0; } else { quiet += ms; noise = noise * .9 + r * .1; }
            if (loud > 250 && quiet > 1100 || all.Count > 16000 * 15 || loud <= 250 && all.Count > 16000 * 7) Finish();
        }
        public void Finish() { if (ended) return; ended = true; try { mic.StopRecording(); } catch (Exception e) { App.Log(e); } Done?.Invoke(loud > 250 ? all.ToArray() : new float[0]); }
        public void Dispose() { ended = true; mic.Dispose(); }
    }

    sealed class VoiceWindow : Tool
    {
        readonly Ellipse ring = new Ellipse { Width = 96, Height = 96, Fill = Ui.Soft, RenderTransformOrigin = new Point(.5, .5), RenderTransform = new ScaleTransform(1, 1) }; readonly Button mic; readonly TextBlock status = Ui.Text("", 15, false, Ui.Muted); readonly TextBox heard = Field(); readonly StackPanel card = new StackPanel(); readonly ProgressBar bar = new ProgressBar { Height = 8, Maximum = 1, Foreground = Ui.Brand, Visibility = Visibility.Collapsed };
        Recorder recorder; CancellationTokenSource fetching; int turn; bool closed; Action confirm;
        public VoiceWindow(bool listen = true) : base("فەرمان بە دەنگ", 480)
        {
            Topmost = true; status.TextAlignment = TextAlignment.Center;
            mic = new Button { Content = new TextBlock { Text = "🎙", FontSize = 34, Foreground = Brushes.White }, Width = 78, Height = 78, Cursor = Cursors.Hand, ToolTip = "قسە بکە" }; var round = new ControlTemplate(typeof(Button)); var f = new FrameworkElementFactory(typeof(Border)); f.SetValue(Border.CornerRadiusProperty, new CornerRadius(39)); f.SetValue(Border.BackgroundProperty, Ui.Brand); var cp = new FrameworkElementFactory(typeof(ContentPresenter)); cp.SetValue(HorizontalAlignmentProperty, HorizontalAlignment.Center); cp.SetValue(VerticalAlignmentProperty, VerticalAlignment.Center); f.AppendChild(cp); round.VisualTree = f; mic.Template = round; mic.Click += (s, e) => Toggle();
            var g = new Grid { Height = 124 }; g.Children.Add(ring); g.Children.Add(mic); Body.Children.Add(g); Body.Add(status, 0); Body.Add(bar, 8); Body.Add(heard, 10); Body.Add(card, 0);
            heard.ToolTip = "ئەگەر هەڵە بوو، لێرە چاکی بکە و Enter دابگرە"; heard.Visibility = Visibility.Collapsed;
            heard.KeyDown += (s, e) => { if (e.Key == Key.Enter) { e.Handled = true; Understand(heard.Text); } };
            PreviewKeyDown += (s, e) => { if (e.Key == Key.Escape) Close(); else if (e.Key == Key.Enter && !heard.IsKeyboardFocused && confirm != null) { e.Handled = true; confirm(); } };
            Body.Add(Ui.Text("نموونە:\n«ئەحمەد بیست و پێنج هەزار قەرز»   ·   «ئەحمەد دە هەزار دایەوە»\n«قەرزی ئەحمەد چەندە»   ·   «بارکۆد کەیس پێنج هەزار»\n«کامێرا بکەرەوە»   ·   «بنووسە …»   ·   «بگەڕێ …»", 13, false, Ui.Muted), 16);
            Loaded += (s, e) => { if (!listen) return; if (Listener.Ready) { Task.Run(() => { try { Listener.Warm(); } catch (Exception x) { App.Log(x); } }); Listen(); } else Offer(); };
            Closed += (s, e) => { closed = true; turn++; fetching?.Cancel(); recorder?.Dispose(); recorder = null; };
        }

        void Offer() { status.Text = "یەک جار مۆدێلی دەنگی کوردی دادەبەزێت (" + Listener.Megabytes + " MB). دوای ئەوە بەبێ ئینتەرنێت کار دەکات و دەنگت لە کۆمپیوتەرەکە دەرناچێت."; card.Children.Clear(); card.Add(Ui.Button("دابەزاندن", true, () => _ = Fetch()), 12); }
        async Task Fetch()
        {
            if (fetching != null) return; fetching = new CancellationTokenSource(); card.Children.Clear(); bar.Visibility = Visibility.Visible; bool ok = false;
            try { await Listener.Fetch(new Progress<double>(v => { if (!closed && fetching != null) { bar.Value = v; status.Text = "دادەبەزێت… " + (int)(v * 100) + "%"; } }), fetching.Token); ok = true; } catch (Exception e) { App.Log(e); }
            fetching = null; if (closed) return; bar.Visibility = Visibility.Collapsed; if (ok) { await Task.Delay(50); Listen(); } else { Offer(); status.Text = "دانەبەزی. ئینتەرنێت و بۆشایی دیسک بپشکنە و دووبارە هەوڵ بدەوە."; }
        }

        void Toggle() { if (fetching != null) return; if (!Listener.Ready) { Offer(); return; } if (recorder != null) recorder.Finish(); else Listen(); }
        public void Listen()
        {
            if (recorder != null || closed || !Listener.Ready) return; if (!Recorder.Any) { status.Text = "هیچ مایکێک نەدۆزرایەوە. مایکێک ببەستە، یان فەرمانەکە لە خوارەوە بنووسە."; heard.Visibility = Visibility.Visible; return; }
            int me = ++turn; confirm = null; card.Children.Clear(); heard.Visibility = Visibility.Collapsed; status.Text = "گوێ دەگرم… قسە بکە";
            var r = new Recorder(); recorder = r;
            r.Level += v => Dispatcher.BeginInvoke(new Action(() => { if (recorder == r) { var t = (ScaleTransform)ring.RenderTransform; t.ScaleX = t.ScaleY = 1 + v * .3; } }));
            r.Done += a => Dispatcher.BeginInvoke(new Action(() => { Free(r); if (me == turn) _ = Hear(a); }));
            r.Failed += e => Dispatcher.BeginInvoke(new Action(() => { App.Log(e); Free(r); status.Text = "مایکەکە کار ناکات. لە ڕێکخستنەکانی Windows مۆڵەتی مایک بپشکنە."; }));
            try { r.Start(); } catch (Exception e) { App.Log(e); Free(r); status.Text = "مایکەکە نەکرایەوە. لە ڕێکخستنەکانی Windows مۆڵەتی مایک بپشکنە."; heard.Visibility = Visibility.Visible; }
        }
        void Free(Recorder r) { if (recorder == r) recorder = null; r.Dispose(); var t = (ScaleTransform)ring.RenderTransform; t.ScaleX = t.ScaleY = 1; }

        async Task Hear(float[] a)
        {
            if (a.Length == 0) { status.Text = "هیچم نەبیست. نزیکتر قسە بکە و دووبارە 🎙 دابگرە."; return; }
            int me = turn; status.Text = "تێدەگەم…"; string t = null; try { t = await Task.Run(() => Listener.Hear(a)); } catch (Exception e) { App.Log(e); }
            if (me != turn || closed) return; if (t == null) { status.Text = "هەڵەیەک ڕوویدا، دووبارە هەوڵ بدەوە."; return; } if (t.Length == 0) { status.Text = "تێنەگەیشتم، دووبارە بیڵێوە."; return; }
            heard.Text = t; Understand(t);
        }

        /// Amounts are never written down before the user has seen and accepted them.
        public void Understand(string text, bool shop = false)
        {
            if (!shop) { var d = Control.Think(text).FirstOrDefault(); if (d != null && d.Score >= .85 && !d.Say.StartsWith("دوکان")) { if (d.Ask && !App.Ask(d.Say + "؟")) return; Close(); HandsFree.Do(d); return; } }
            heard.Visibility = Visibility.Visible; if (heard.Text != text) heard.Text = text; card.Children.Clear(); confirm = null; var c = Command.Parse(text); status.Text = "ئەمەم بیست:";
            switch (c.Act)
            {
                case Act.Debt: case Act.Paid: Money1(c); break;
                case Act.Balance: Balance(c); break;
                case Act.Debts: Open(() => new DebtWindow()); status.Text = "لیستی قەرزەکان کرایەوە ✓"; break;
                case Act.Label: Open(() => new CodeWindow()).Fill(Codes.Next(), c.Name, c.Amount > 0 ? Money.Show(c.Amount) + " دینار" : ""); status.Text = "بارکۆدەکە ئامادەیە ✓"; break;
                case Act.Camera: Open(() => new CameraWindow()); Close(); break;
                case Act.Screen: Close(); App.Me.Snip(); break;
                case Act.List: Open(() => new ListWindow()); Close(); break;
                case Act.Find: App.Me.Find(c.Name); status.Text = "گەڕام بۆ «" + c.Name + "»"; break;
                default: Words(c.Name.Length > 0 ? c.Name : text); break;
            }
        }

        void Words(string t) { card.Add(Ui.Text("فەرمان نەبوو، وەک نووسین دامنا:", 13, false, Ui.Muted), 8); confirm = () => { status.Text = Ui.Copy(t) ? "کۆپی کرا ✓  ئێستا Ctrl + V دابگرە" : "کۆپی نەکرا"; Store.Remember(t); }; card.Add(Ui.Row(Ui.Button("کۆپی", true, confirm), Ui.Button("دووبارە", false, Listen)), 6); }

        void Money1(Command c)
        {
            bool paid = c.Act == Act.Paid; var known = Debts.Match(c.Name); var name = new ComboBox { IsEditable = true, FontSize = 17, Padding = new Thickness(8, 6, 8, 6), Text = known?.Name ?? c.Name, IsTextSearchEnabled = false }; foreach (var p in Debts.People.OrderBy(p => p.Name)) name.Items.Add(p.Name); name.Text = known?.Name ?? c.Name;
            var amount = Field(Money.Show(c.Amount)); amount.FontSize = 26; amount.FontWeight = FontWeights.Bold; amount.FlowDirection = FlowDirection.LeftToRight; amount.TextAlignment = TextAlignment.Center;
            var kind = new StackPanel(); var info = Ui.Text("", 13, false, Ui.Muted); long Sum() => long.TryParse(System.Text.RegularExpressions.Regex.Replace(TextTools.LatinDigits(amount.Text), "[^0-9]", ""), out var v) ? v : 0;
            void Info() { var p = Debts.Exact(name.Text); info.Text = p == null ? "کڕیاری نوێ" : "ئێستا: " + Money.Show(p.Total) + "  ←  دوای ئەمە: " + Money.Show(p.Total + (paid ? -Sum() : Sum())); }
            void Kind() { kind.Children.Clear(); kind.Children.Add(Ui.Row(Ui.Button("قەرزی نوێ", !paid, () => { paid = false; Kind(); }), Ui.Button("گەڕاندنەوە", paid, () => { paid = true; Kind(); }))); Info(); }
            card.Add(kind, 10); card.Add(Ui.Text("ناو", 13, true), 10); card.Add(name, 3); card.Add(Ui.Text("بڕ (دینار)", 13, true), 8); card.Add(amount, 3);
            if (c.Others.Count > 0) { card.Add(Ui.Text("یان مەبەستت ئەمە بوو؟", 13, false, Ui.Muted), 6); card.Add(Ui.Row(c.Others.Select(o => (UIElement)Ui.Button(Money.Show(o), false, () => amount.Text = Money.Show(o), 13)).ToArray()), 4); }
            card.Add(info, 8); Kind(); amount.TextChanged += (s, e) => Info(); name.AddHandler(System.Windows.Controls.Primitives.TextBoxBase.TextChangedEvent, new TextChangedEventHandler((s, e) => Info())); name.SelectionChanged += (s, e) => Dispatcher.BeginInvoke(new Action(Info));
            confirm = () =>
            {
                var n = name.Text.Trim(); long v = Sum(); if (n.Length == 0) { status.Text = "ناوەکە بنووسە"; return; } if (v <= 0 || v > 1000000000) { status.Text = "بڕەکە دروست نییە"; return; }
                try { confirm = null; var p = Debts.Add(n, paid ? -v : v, c.Name); Ui.Beep(); card.Children.Clear(); status.Text = "تۆمار کرا ✓"; Show(p); } catch (Exception e) { App.Log(e); status.Text = "تۆمار نەکرا! بۆشایی دیسک بپشکنە."; }
            };
            card.Add(Ui.Row(Ui.Button("تۆماری بکە (Enter)", true, () => confirm?.Invoke()), Ui.Button("دووبارە", false, Listen)), 10); mic.Focus();
        }

        void Show(Debts.Person p) { card.Add(Ui.Text(p.Name, 18, true), 10); card.Add(Ui.Text("کۆی قەرز: " + Money.Show(p.Total) + " دینار", 22, true, Ui.Brand), 2); card.Add(Ui.Row(Ui.Button("ناردن بە واتساپ", false, () => DebtWindow.Send(p)), Ui.Button("هەموو قەرزەکان", false, () => Open(() => new DebtWindow())), Ui.Button("🎙 تر", true, Listen)), 10); }
        void Balance(Command c)
        {
            var p = Debts.Match(c.Name); if (p != null) { Show(p); return; }
            var near = Debts.People.OrderByDescending(x => Kurdish.Like(x.Name, c.Name)).Take(3).ToList(); card.Add(Ui.Text(near.Count == 0 ? "هێشتا هیچ قەرزێک تۆمار نەکراوە." : "«" + c.Name + "» نەدۆزرایەوە. مەبەستت کێیە؟", 15), 10); if (near.Count > 0) card.Add(Ui.Row(near.Select(x => (UIElement)Ui.Button(x.Name, false, () => { card.Children.Clear(); Show(x); })).ToArray()), 8);
        }
    }

    sealed class DebtWindow : Tool
    {
        readonly TextBox search = Field(); readonly StackPanel rows = new StackPanel(); readonly TextBlock total = Ui.Text("", 15, false, Ui.Muted);
        public DebtWindow() : base("قەرزەکان", 480, true)
        {
            Body.Children.Add(Ui.Text("قەرزەکان", 24, true)); Body.Add(total, 4); Body.Add(Ui.Row(Ui.Button("🎙 بە دەنگ", true, App.Voice), Ui.Button("کۆپی لیست", false, () => { if (Debts.People.Count > 0) total.Text = Ui.Copy(string.Join("\r\n", Debts.People.Where(p => p.Total != 0).Select(p => p.Name + "\t" + p.Total))) ? "کۆپی کرا ✓ دەتوانیت لە Excel دایبنێیت" : "کۆپی نەکرا"; })), 10);
            Body.Add(Ui.Text("گەڕان بە ناو", 13, false, Ui.Muted), 10); Body.Add(search, 3); Body.Add(rows, 4); search.TextChanged += (s, e) => Draw(); Activated += (s, e) => { if (!search.IsKeyboardFocused) Draw(); }; Draw();
        }
        void Draw()
        {
            rows.Children.Clear(); total.Text = (Debts.Broken ? "⚠ فایلی قەرزەکان کێشەی هەبوو، کۆپی پێشوو بەکارهاتووە. بپشکنە.\n" : "") + "کۆی گشتی: " + Money.Show(Debts.People.Sum(p => p.Total)) + " دینار"; var q = Kurdish.Fold(search.Text.Trim());
            var list = Debts.People.Where(p => q.Length == 0 || Kurdish.Fold(p.Name).Contains(q)).OrderByDescending(p => p.Total).ToList(); if (list.Count == 0) rows.Add(Ui.Text("هیچ نییە. بڵێ: «ئەحمەد بیست و پێنج هەزار قەرز»", 14, false, Ui.Muted), 8);
            foreach (var p in list.Take(200))
            {
                var s = new StackPanel(); var top = new DockPanel(); var sum = Ui.Text(Money.Show(p.Total), 18, true, p.Total > 0 ? Ui.B("#B42318") : Ui.Brand); DockPanel.SetDock(sum, Dock.Right); top.Children.Add(sum); top.Children.Add(Ui.Text(p.Name, 17, true)); s.Children.Add(top);
                foreach (var e in p.Entries.AsEnumerable().Reverse().Take(4))
                {
                    var l = new DockPanel(); var x = Ui.Button("✕", false, () => { if (!App.Ask("«" + Money.Show(e.Amount) + "» ی " + p.Name + " بسڕدرێتەوە؟")) return; int i = p.Entries.IndexOf(e); p.Entries.Remove(e); try { Debts.Save(); } catch (Exception ex) { App.Log(ex); p.Entries.Insert(i, e); } Draw(); }, 11); x.MinHeight = 22; x.Padding = new Thickness(7, 0, 7, 2); x.ToolTip = "سڕینەوە"; DockPanel.SetDock(x, Dock.Right); l.Children.Add(x);
                    l.Children.Add(Ui.Text((e.Amount > 0 ? "قەرز " : "گەڕایەوە ") + Money.Show(Math.Abs(e.Amount)) + "   ·   " + e.At, 13, false, Ui.Muted)); s.Add(l, 4);
                }
                var phone = Field(p.Phone); phone.FlowDirection = FlowDirection.LeftToRight; phone.ToolTip = "ژمارەی واتساپ"; phone.LostFocus += (a, b) => Keep(p, phone.Text); s.Add(Ui.Text("ژمارەی واتساپ", 12, false, Ui.Muted), 8); s.Add(Ui.Row(phone, Ui.Button("ناردن بە واتساپ", false, () => { Keep(p, phone.Text); Send(p); }, 13)), 3);
                rows.Add(new Border { Background = Ui.Card, CornerRadius = new CornerRadius(12), Padding = new Thickness(14), Child = s }, 8);
            }
        }
        static void Keep(Debts.Person p, string v) { v = v.Trim(); if (v == p.Phone) return; var old = p.Phone; p.Phone = v; try { Debts.Save(); } catch (Exception e) { App.Log(e); p.Phone = old; } }
        /// Opens WhatsApp with the message ready; the user sends it.
        public static void Send(Debts.Person p) { var n = TextTools.FindPhone(p.Phone ?? ""); App.Open("https://wa.me/" + n + "?text=" + Uri.EscapeDataString(Debts.Message(p))); }
    }
}
