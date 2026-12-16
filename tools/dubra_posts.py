"""Keeps the Dubra shop's posts forever (ntfy forgets after ~12 h).
Reads the post topic, checks each owner signature, and applies post / edit / del to posts.json;
pictures are checked against their hash and saved as img/<id>.jpg (all in the current folder)."""
import base64, hashlib, json, os, sys, urllib.request
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec

topic, pub_b64 = sys.argv[1], sys.argv[2]
pub = serialization.load_der_public_key(base64.b64decode(pub_b64))
FIELDS = ("ts", "k", "t", "b", "l", "snd", "h", "p", "a")

def ok(o):
    payload = "\n".join(str(o.get(k, "")) for k in FIELDS).encode()
    try:
        pub.verify(base64.b64decode(o["s"]), payload, ec.ECDSA(hashes.SHA256())); return True
    except Exception:
        return False

db = {"posts": [], "deleted": []}
if os.path.exists("posts.json"):
    try: db = json.load(open("posts.json"))
    except Exception: pass
posts = {p["id"]: p for p in db.get("posts", [])}
deleted = set(db.get("deleted", []))
os.makedirs("img", exist_ok=True)

raw = urllib.request.urlopen(f"https://ntfy.sh/{topic}/json?poll=1&since=all", timeout=30).read().decode()
events = []
for line in raw.splitlines():
    try:
        ev = json.loads(line); o = json.loads(ev.get("message", ""))
    except Exception:
        continue
    if ev.get("event", "message") == "message" and ok(o):
        events.append((int(o.get("ts", 0) or 0), ev, o))
changed = False
for ts, ev, o in sorted(events, key=lambda x: x[0]):
    k = o.get("k")
    if k == "post" and o.get("g") and (o["g"] in posts or o["g"] in deleted):
        continue          # already saved straight to GitHub by the owner's phone
    if k == "post" and ev["id"] not in posts and ev["id"] not in deleted:
        img = ""
        att = (ev.get("attachment") or {}).get("url")
        if att and o.get("h"):
            try:
                data = urllib.request.urlopen(att, timeout=60).read()
                if hashlib.sha256(data).hexdigest() == o["h"]:
                    open(f"img/{ev['id']}.jpg", "wb").write(data); img = f"img/{ev['id']}.jpg"
            except Exception:
                pass
        posts[ev["id"]] = {"id": ev["id"], "time": ts, "title": o.get("t", ""), "body": o.get("b", ""), "link": o.get("l", ""),
                           "price": o.get("p", ""), "align": o.get("a", "") or "r", "sound": o.get("snd", ""), "img": img}
        changed = True
    elif k == "edit" and o.get("h") in posts and ts > posts[o["h"]].get("edited", 0):
        p = posts[o["h"]]
        p.update(title=o.get("t", ""), body=o.get("b", ""), link=o.get("l", ""), price=o.get("p", ""), align=o.get("a", "") or "r", edited=ts)
        changed = True
    elif k == "del" and o.get("h"):
        if o["h"] in posts:
            posts.pop(o["h"]); changed = True
            try: os.remove(f"img/{o['h']}.jpg")
            except Exception: pass
        if o["h"] not in deleted:
            deleted.add(o["h"]); changed = True
if changed:
    out = sorted(posts.values(), key=lambda p: p["time"], reverse=True)
    json.dump({"posts": out, "deleted": sorted(deleted)[-500:]}, open("posts.json", "w"), ensure_ascii=False)
    print("posts:", len(out))
else:
    print("no change")
