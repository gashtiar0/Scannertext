"""Keeps the fonts the owner uploaded for the site: signed "font" messages → fonts/<sha256>.<ext>."""
import base64, hashlib, json, os, re, sys, urllib.request
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec

topic, pub_b64 = sys.argv[1], sys.argv[2]
pub = serialization.load_der_public_key(base64.b64decode(pub_b64))
raw = urllib.request.urlopen(f"https://ntfy.sh/{topic}/json?poll=1&since=all", timeout=30).read().decode()
for line in raw.splitlines():
    try:
        ev = json.loads(line); o = json.loads(ev.get("message", ""))
    except Exception:
        continue
    if o.get("k") != "font" or not ev.get("attachment"):
        continue
    payload = "\n".join(str(o.get(k, "")) for k in ("ts", "k", "t", "b", "l", "snd", "h")).encode()
    try:
        pub.verify(base64.b64decode(o["s"]), payload, ec.ECDSA(hashes.SHA256()))
    except Exception:
        continue
    ext = o.get("b", "ttf").lower()
    if not re.fullmatch(r"ttf|otf|woff2?", ext) or not re.fullmatch(r"[0-9a-f]{64}", o.get("h", "")):
        continue
    path = f"fonts/{o['h']}.{ext}"
    if os.path.exists(path):
        continue
    data = urllib.request.urlopen(ev["attachment"]["url"], timeout=60).read()
    if hashlib.sha256(data).hexdigest() == o["h"]:
        os.makedirs("fonts", exist_ok=True)
        open(path, "wb").write(data)
        print("saved", path)
