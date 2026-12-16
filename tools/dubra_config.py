"""Keeps the site settings the owner saved («دەستکاری گشتی»): newest signed "config" message → config.json."""
import base64, hashlib, json, os, sys, urllib.request
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec

topic, pub_b64 = sys.argv[1], sys.argv[2]
pub = serialization.load_der_public_key(base64.b64decode(pub_b64))
have = 0
if os.path.exists("config.json"):
    try: have = int(json.load(open("config.json")).get("ts", 0))
    except Exception: pass
raw = urllib.request.urlopen(f"https://ntfy.sh/{topic}/json?poll=1&since=all", timeout=30).read().decode()
best = None
for line in raw.splitlines():
    try:
        ev = json.loads(line); o = json.loads(ev.get("message", ""))
    except Exception:
        continue
    if o.get("k") != "config" or not ev.get("attachment"):
        continue
    payload = "\n".join(str(o.get(k, "")) for k in ("ts", "k", "t", "b", "l", "snd", "h", "p", "a")).encode()
    try:
        pub.verify(base64.b64decode(o["s"]), payload, ec.ECDSA(hashes.SHA256()))
    except Exception:
        continue
    ts = int(o.get("ts", 0))
    if ts > have and (best is None or ts > best[0]):
        best = (ts, o["h"], ev["attachment"]["url"])
if best:
    data = urllib.request.urlopen(best[2], timeout=60).read()
    if hashlib.sha256(data).hexdigest() == best[1]:
        json.loads(data)                      # must be valid JSON
        open("config.json", "wb").write(data)
        print("new settings", best[0])
else:
    print("no newer settings")
