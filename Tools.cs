using System;
using System.Collections.Generic;
using System.Collections.ObjectModel;
using System.IO;
using System.Linq;
using System.Net;
using System.Net.Http;
using System.Net.Sockets;
using System.Security.Cryptography;
using System.Text;
using System.Text.RegularExpressions;
using System.Threading;
using System.Threading.Tasks;
using System.Web.Script.Serialization;
using GdiBitmap = System.Drawing.Bitmap;

namespace Kopikar
{
    /// Everything scanned while "keep collecting" is on, from the screen, the camera or the phone.
    static class Basket
    {
        public sealed class Entry { public string Text; public DateTime At; }
        public static readonly ObservableCollection<Entry> Items = new ObservableCollection<Entry>();
        public static bool On => Store.On("many", false);
        public static void Add(string text)
        {
            foreach (var l in text.Split('\n').Select(x => x.Trim()).Where(x => x.Length > 0)) Items.Insert(0, new Entry { Text = l, At = DateTime.Now });
        }
        public static string All() => string.Join("\r\n", Items.Reverse().Select(i => i.Text));
    }

    static class Money
    {
        /// Numbers that can be amounts: phone, IMEI, dates and serial numbers are left out.
        public static List<decimal> Amounts(string text)
        {
            var list = new List<decimal>();
            foreach (var l in text.Split('\n'))
                foreach (var n in TextTools.Numbers(l))
                {
                    if (n.StartsWith("+") || n.StartsWith("0") && n.Length > 1 && !n.StartsWith("0.") || n.Contains("/") || n.Contains("-") || n.Count(char.IsDigit) > 10) continue;
                    if (decimal.TryParse(n.Replace(",", ""), System.Globalization.NumberStyles.AllowDecimalPoint, System.Globalization.CultureInfo.InvariantCulture, out var v)) list.Add(v);
                }
            return list;
        }
        public static string Show(decimal d) => d.ToString("#,0.##", System.Globalization.CultureInfo.InvariantCulture);
    }

    static class Net
    {
        public static readonly HttpClient Http = Make();
        static HttpClient Make()
        {
            ServicePointManager.SecurityProtocol |= SecurityProtocolType.Tls12;
            var h = new HttpClient { Timeout = TimeSpan.FromMinutes(5) };
            h.DefaultRequestHeaders.UserAgent.ParseAdd("Mozilla/5.0 Kopikar");
            return h;
        }
        public static object Json(string s) => new JavaScriptSerializer { MaxJsonLength = int.MaxValue }.DeserializeObject(s);
    }

    static class Translator
    {
        /// Sends the text to Google Translate. to: ckb, ar or en.
        public static async Task<string> Run(string text, string to)
        {
            using (var stop = new CancellationTokenSource(20000))
            using (var form = new FormUrlEncodedContent(new[] { new KeyValuePair<string, string>("q", text) }))
            using (var r = await Net.Http.PostAsync("https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=" + to + "&dt=t", form, stop.Token))
            {
                r.EnsureSuccessStatusCode();
                var o = (object[])Net.Json(await r.Content.ReadAsStringAsync());
                return string.Concat(((object[])o[0]).Cast<object[]>().Select(x => x[0] as string));
            }
        }
    }

    /// Finds a newer release, checks the file, installs it and starts again.
    static class Updater
    {
        public sealed class Release { public Version Version; public string Url, Digest; }
        const string Tag = "kopikarpc-v", Name = "KopikarSetup.exe", Home = "https://github.com/gashtiar0/Scannertext/releases/download/";
        public static Version Mine { get { var v = System.Reflection.Assembly.GetExecutingAssembly().GetName().Version; return new Version(v.Major, v.Minor, v.Build); } }

        public static async Task<Release> Newest()
        {
            var list = (object[])Net.Json(await Net.Http.GetStringAsync("https://api.github.com/repos/gashtiar0/Scannertext/releases?per_page=100"));
            Release best = null;
            foreach (Dictionary<string, object> r in list)
            {
                var tag = (string)r["tag_name"];
                if ((bool)r["draft"] || !tag.StartsWith(Tag) || !Version.TryParse(tag.Substring(Tag.Length), out var v) || best != null && v <= best.Version) continue;
                foreach (Dictionary<string, object> a in (object[])r["assets"])
                    if ((string)a["name"] == Name && ((string)a["browser_download_url"]).StartsWith(Home))
                        best = new Release { Version = v, Url = (string)a["browser_download_url"], Digest = a.TryGetValue("digest", out var d) ? d as string : null };
            }
            return best;
        }

        public static async Task<string> Download(Release r)
        {
            var bytes = await Net.Http.GetByteArrayAsync(r.Url);
            if (string.IsNullOrEmpty(r.Digest)) throw new InvalidDataException("no checksum");
            using (var h = SHA256.Create())
                if ("sha256:" + string.Concat(h.ComputeHash(bytes).Select(b => b.ToString("x2"))) != r.Digest.ToLowerInvariant()) throw new InvalidDataException("checksum");
            var dir = Path.Combine(Path.GetTempPath(), "Kopikar-" + Guid.NewGuid().ToString("N")); Directory.CreateDirectory(dir);
            var file = Path.Combine(dir, Name); File.WriteAllBytes(file, bytes); return file;
        }
    }

    /// A tiny page for a phone on the same Wi-Fi: it sends a photo or text here. Runs only while its window is open.
    sealed class PhoneServer : IDisposable
    {
        const int MaxBody = 25 * 1024 * 1024;
        readonly TcpListener listener;
        readonly SemaphoreSlim slots = new SemaphoreSlim(4);
        readonly string key;
        public event Action<string> Got;
        volatile bool closed;
        public string Url { get; }

        public PhoneServer()
        {
            var b = new byte[9]; using (var r = RandomNumberGenerator.Create()) r.GetBytes(b);
            key = Convert.ToBase64String(b).Replace('+', 'a').Replace('/', 'b');
            listener = new TcpListener(IPAddress.Any, 8765);
            try { listener.Start(); } catch (SocketException) { listener = new TcpListener(IPAddress.Any, 0); listener.Start(); }
            Url = "http://" + Address() + ":" + ((IPEndPoint)listener.LocalEndpoint).Port + "/" + key;
            Task.Run(Loop);
        }

        /// The address other devices on this network see. Nothing is sent by this.
        static string Address()
        {
            try { using (var s = new Socket(AddressFamily.InterNetwork, SocketType.Dgram, 0)) { s.Connect("8.8.8.8", 65530); return ((IPEndPoint)s.LocalEndPoint).Address.ToString(); } }
            catch (SocketException) { return Dns.GetHostEntry(Dns.GetHostName()).AddressList.FirstOrDefault(a => a.AddressFamily == AddressFamily.InterNetwork)?.ToString() ?? "127.0.0.1"; }
        }

        async Task Loop()
        {
            while (!closed)
            {
                TcpClient c;
                try { c = await listener.AcceptTcpClientAsync(); } catch (Exception) { if (closed) return; await Task.Delay(200); continue; }
                _ = Task.Run(async () =>
                {
                    await slots.WaitAsync();
                    try { using (c) { var work = Serve(c); if (await Task.WhenAny(work, Task.Delay(90000)) == work) await work; } }
                    catch (Exception e) when (e is IOException || e is SocketException || e is ObjectDisposedException) { }
                    catch (Exception e) { App.Log(e); }
                    finally { slots.Release(); }
                });
            }
        }

        async Task Serve(TcpClient c)
        {
            var s = c.GetStream(); var head = new MemoryStream(); var buf = new byte[65536]; int end = -1;
            while (end < 0)
            {
                int n = await s.ReadAsync(buf, 0, buf.Length); if (n == 0 || head.Length > 200000) return;
                head.Write(buf, 0, n);
                end = Encoding.ASCII.GetString(head.GetBuffer(), 0, (int)Math.Min(head.Length, 32768)).IndexOf("\r\n\r\n", StringComparison.Ordinal);
                if (end < 0 && head.Length > 32768) return;
            }
            var all = head.ToArray(); var h = Encoding.ASCII.GetString(all, 0, end); var first = h.Split('\r')[0].Split(' ');
            if (first.Length < 2) return;
            var path = first[1].Split('?')[0];
            if (path != "/" + key && !path.StartsWith("/" + key + "/")) { await Reply(s, "404 Not Found", "text/plain", "404"); return; }
            if (first[0] == "GET") { await Reply(s, "200 OK", "text/html", Page.Replace("KEY", key)); return; }
            if (first[0] != "POST") { await Reply(s, "405 Method Not Allowed", "text/plain", ""); return; }
            var m = Regex.Match(h, @"\r\nContent-Length: *(\d{1,9})", RegexOptions.IgnoreCase); int size = m.Success ? int.Parse(m.Groups[1].Value) : 0;
            if (size == 0 || size > MaxBody) { await Reply(s, "413 Payload Too Large", "text/plain", "فایلەکە زۆر گەورەیە"); return; }
            var body = new byte[size]; int have = Math.Min(size, all.Length - end - 4); Array.Copy(all, end + 4, body, 0, have);
            while (have < size) { int n = await s.ReadAsync(body, have, size - have); if (n == 0) return; have += n; }
            string text;
            if (path.EndsWith("/text")) text = Encoding.UTF8.GetString(body).Trim();
            else
                try { using (var ms = new MemoryStream(body)) using (var i = new GdiBitmap(ms)) using (var b = new GdiBitmap(i)) text = Reader.Read(b, Store.Get("mode", "all"), Store.Get("lang", "auto")); }
                catch (ArgumentException) { await Reply(s, "400 Bad Request", "text/plain", "ئەمە وێنە نییە"); return; }
            if (text.Length > 0 && !closed) Got?.Invoke(text);
            await Reply(s, "200 OK", "text/plain", text.Length > 0 ? text : "هیچ نەدۆزرایەوە، نزیکتر وێنە بگرە");
        }

        static async Task Reply(Stream s, string status, string type, string text)
        {
            var b = Encoding.UTF8.GetBytes(text);
            var h = Encoding.ASCII.GetBytes("HTTP/1.1 " + status + "\r\nContent-Type: " + type + "; charset=utf-8\r\nContent-Length: " + b.Length + "\r\nCache-Control: no-store\r\nReferrer-Policy: no-referrer\r\nX-Content-Type-Options: nosniff\r\nConnection: close\r\n\r\n");
            await s.WriteAsync(h, 0, h.Length); await s.WriteAsync(b, 0, b.Length); await s.FlushAsync();
        }

        public void Dispose() { closed = true; listener.Stop(); }

        const string Page = @"<!DOCTYPE html><html lang=ckb dir=rtl><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'><title>کۆپیکار</title>
<style>*{box-sizing:border-box}body{margin:0;padding:20px;background:#F3F6F4;color:#14231F;font:17px system-ui,sans-serif;max-width:560px;margin:auto}h1{font-size:26px;margin:4px 0 16px}
label,button{display:block;width:100%;text-align:center;border:0;border-radius:14px;padding:18px;font:600 18px system-ui;margin-top:10px;background:#DDEBE6;color:#14231F}label.p{background:#0E7C66;color:#fff;padding:26px}
input{display:none}textarea{width:100%;height:90px;margin-top:22px;border:1px solid #b9cbc4;border-radius:14px;padding:12px;font:17px system-ui}#o{white-space:pre-wrap;background:#fff;border-radius:14px;padding:14px;margin-top:16px;overflow-wrap:anywhere}#o:empty{display:none}</style>
<h1>ناردن بۆ کۆمپیوتەر</h1><label class=p>📷 وێنە بگرە<input type=file accept=image/* capture=environment></label><label>🖼 لە گالەری<input type=file accept=image/*></label>
<textarea id=t placeholder='یان نووسینێک لێرە دابنێ'></textarea><button id=b>ناردنی نووسین</button><div id=o role=status></div>
<script>const o=document.getElementById('o'),t=document.getElementById('t');
async function send(p,d){o.textContent='دەنێردرێت…';try{const r=await fetch('/KEY/'+p,{method:'POST',body:d});const x=await r.text();o.textContent=(r.ok?'گەیشت ✓\n':'')+x}catch(e){o.textContent='نەگەیشت. دڵنیا بە پەنجەرەکە لە کۆمپیوتەر کراوەیە و هەردووکیان لەسەر هەمان Wi-Fi ن.'}}
document.querySelectorAll('input').forEach(i=>i.onchange=()=>{const f=i.files[0];i.value='';if(!f)return;const g=new Image;g.onload=()=>{const k=Math.min(1,2600/Math.max(g.width,g.height)),c=document.createElement('canvas');c.width=g.width*k;c.height=g.height*k;c.getContext('2d').drawImage(g,0,0,c.width,c.height);URL.revokeObjectURL(g.src);c.toBlob(b=>send('photo',b),'image/jpeg',.92)};g.onerror=()=>o.textContent='ئەم وێنەیە ناکرێتەوە';g.src=URL.createObjectURL(f)});
document.getElementById('b').onclick=()=>{if(t.value.trim())send('text',t.value.trim())}</script></html>";
    }
}
