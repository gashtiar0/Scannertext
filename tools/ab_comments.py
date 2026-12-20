"""Likes and comments of the Ahmad Burhan site.
Visitors send {k:"cm"|"lk"} messages to the comment topic; the owner sends signed "cm" (marked as the owner)
and signed "cmdel" (delete). Everything is merged into comments.json in the current folder."""
import base64, json, os, re, sys, urllib.request
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec

topic, pub_b64 = sys.argv[1], sys.argv[2]
pub = serialization.load_der_public_key(base64.b64decode(pub_b64))
D = {"c": {}, "lu": {}, "del": []}
if os.path.exists("comments.json"):
    try: D.update(json.load(open("comments.json")))
    except Exception: pass
dels = set(D["del"])
KEY = re.compile(r"^(p|tg|yt):[A-Za-z0-9_-]{1,40}$")

def signed(o):
    payload = "\n".join(str(o.get(k, "")) for k in ("ts", "k", "t", "b", "l", "snd", "h")).encode()
    try:
        pub.verify(base64.b64decode(o.get("s", "")), payload, ec.ECDSA(hashes.SHA256())); return True
    except Exception:
        return False

raw = urllib.request.urlopen(f"https://ntfy.sh/{topic}/json?poll=1&since=all", timeout=30).read().decode()
for line in raw.splitlines():
    try:
        ev = json.loads(line); o = json.loads(ev.get("message", ""))
    except Exception:
        continue
    k, t = o.get("k"), str(o.get("t", ""))
    if k == "cmdel":
        if signed(o):
            cid = str(o.get("h", ""))[:40]; dels.add(cid)
            for lst in D["c"].values(): lst[:] = [c for c in lst if c["id"] != cid]
        continue
    if not KEY.match(t):
        continue
    if k == "lk":
        u = str(o.get("u", ""))[:24]
        if not u: continue
        s = set(D["lu"].get(t, []))
        (s.add if o.get("v") else s.discard)(u)
        D["lu"][t] = sorted(s)
    elif k == "cm":
        cid = str(o.get("h", ""))[:40]; text = str(o.get("b", "")).strip()[:600]
        if not cid or not text or cid in dels: continue
        lst = D["c"].setdefault(t, [])
        if any(c["id"] == cid for c in lst): continue
        own = signed(o)
        lst.append({"id": cid, "n": "" if own else str(o.get("n", "")).strip()[:40], "c": text, "ts": int(ev.get("time", 0)), "o": 1 if own else 0})
        lst.sort(key=lambda c: c["ts"]); del lst[:-300]
D["del"] = sorted(dels)[-5000:]
D["lu"] = {t: u for t, u in D["lu"].items() if u}
json.dump(D, open("comments.json", "w", encoding="utf-8"), ensure_ascii=False, separators=(",", ":"))
print(sum(len(v) for v in D["c"].values()), "comments,", sum(len(v) for v in D["lu"].values()), "likes")
