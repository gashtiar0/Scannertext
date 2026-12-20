"""New Telegram posts and YouTube videos become signed full-screen posts of the Ahmad Burhan app.
Runs in the tgfeed folder after tg.json / yt.json are refreshed. The signing key comes only from the
AB_PRIV secret; without it nothing is sent. The first run only remembers what exists (no flood)."""
import base64, hashlib, json, os, sys, time, urllib.parse, urllib.request
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec

topic = sys.argv[1]
st = {"on": False, "tg": [], "yt": []}
if os.path.exists("autopost.json"):
    try: st.update(json.load(open("autopost.json")))
    except Exception: pass
raw = os.environ.get("AB_PRIV", "").strip()
key = None
if raw:
    try: key = serialization.load_der_private_key(base64.b64decode("".join(raw.split())), None)
    except Exception as e: print("bad key", e)
def load(f, k):
    try: return json.load(open(f)).get(k) or []
    except Exception: return []
tg, yt = load("tg.json", "posts"), load("yt.json", "videos")
try: tgname = json.load(open("config.json")).get("tg") or "ahmadburhan648"
except Exception: tgname = "ahmadburhan648"
first = not st["tg"] and not st["yt"]
items = []
for p in tg:
    if p.get("id") and p["id"] not in st["tg"]:
        txt = (p.get("text") or p.get("doc") or "").strip()
        items.append(("tg", p["id"], "📢 پۆستی نوێ لە تێلیگرام", txt[:900], f"https://t.me/{tgname}/{p['id']}", p.get("image", "")))
for v in yt:
    if v.get("id") and v["id"] not in st["yt"]:
        items.append(("yt", v["id"], (v.get("title") or "ڤیدیۆی نوێ")[:200], "▶ ڤیدیۆی نوێ لە یوتیوب", f"https://youtu.be/{v['id']}", v.get("thumb", "")))
sent = 0
for kind, pid, t, b, l, img in reversed(items):
    if first or key is None:
        st[kind].append(pid); continue
    if sent >= 3:                      # never more than three pop-ups in one run
        st[kind].append(pid); continue
    data = b""
    if img:
        try: data = urllib.request.urlopen(urllib.request.Request(img, headers={"User-Agent": "Mozilla/5.0"}), timeout=30).read()
        except Exception: data = b""
    o = {"k": "post", "ts": str(int(time.time() * 1000)), "t": t, "b": b, "l": l, "snd": "alarm", "h": hashlib.sha256(data).hexdigest() if data else ""}
    payload = "\n".join(str(o[k]) for k in ("ts", "k", "t", "b", "l", "snd", "h")).encode()
    o["s"] = base64.b64encode(key.sign(payload, ec.ECDSA(hashes.SHA256()))).decode(); o["a"] = "r"; o["src"] = kind
    try:
        if data:
            q = urllib.parse.urlencode({"message": json.dumps(o, ensure_ascii=False), "filename": "image.jpg"})
            urllib.request.urlopen(urllib.request.Request(f"https://ntfy.sh/{topic}?{q}", data=data, method="PUT"), timeout=60)
        else:
            body = json.dumps({"topic": topic, "message": json.dumps(o, ensure_ascii=False)}).encode()
            urllib.request.urlopen(urllib.request.Request("https://ntfy.sh/", data=body, headers={"Content-Type": "application/json"}), timeout=60)
        st[kind].append(pid); sent += 1; time.sleep(2)
    except Exception as e:
        print("send failed", kind, pid, e)
st["tg"], st["yt"] = st["tg"][-500:], st["yt"][-500:]
st["on"] = key is not None
json.dump(st, open("autopost.json", "w"), ensure_ascii=False)
print("auto posts sent:", sent, "| key:", "yes" if key else "no", "| first run" if first else "")
