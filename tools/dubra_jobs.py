"""Keeps the Dubra repair queue (jobs.json). Only messages signed by the owner count.
job = new phone (h=id, t=customer, l=phone model, b=problem, a=status), jobst = status change, jobdel = remove."""
import base64, json, os, sys, urllib.request
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec

topic, pub_b64 = sys.argv[1], sys.argv[2]
pub = serialization.load_der_public_key(base64.b64decode(pub_b64))
FIELDS = ("ts", "k", "t", "b", "l", "snd", "h", "p", "a")
def ok(o):
    try:
        pub.verify(base64.b64decode(o["s"]), "\n".join(str(o.get(k, "")) for k in FIELDS).encode(), ec.ECDSA(hashes.SHA256())); return True
    except Exception:
        return False
db = {"jobs": [], "gone": []}
if os.path.exists("jobs.json"):
    try: db = json.load(open("jobs.json"))
    except Exception: pass
jobs = {j["id"]: j for j in db.get("jobs", [])}; gone = set(db.get("gone", []))
raw = urllib.request.urlopen(f"https://ntfy.sh/{topic}/json?poll=1&since=all", timeout=30).read().decode()
evs = []
for line in raw.splitlines():
    try:
        ev = json.loads(line); o = json.loads(ev.get("message", ""))
    except Exception:
        continue
    if o.get("k") in ("job", "jobst", "jobdel") and ok(o):
        evs.append((int(o.get("ts", 0) or 0), o))
changed = False
for ts, o in sorted(evs, key=lambda x: x[0]):
    jid, k = o.get("h", ""), o["k"]
    if not jid or jid in gone: continue
    if k == "job" and jid not in jobs:
        jobs[jid] = {"id": jid, "added": ts, "name": o.get("t", ""), "model": o.get("l", ""), "problem": o.get("b", ""), "status": o.get("a", "") or "w", "changed": ts, "done": 0}
        changed = True
    elif k == "jobst" and jid in jobs and ts > jobs[jid].get("changed", 0):
        j = jobs[jid]; j["status"] = o.get("a", "") or j["status"]; j["changed"] = ts
        if o.get("t"): j["name"] = o["t"]
        if o.get("l"): j["model"] = o["l"]
        if o.get("b"): j["problem"] = o["b"]
        j["done"] = ts if j["status"] == "d" else 0
        changed = True
    elif k == "jobdel":
        jobs.pop(jid, None); gone.add(jid); changed = True
if changed:
    json.dump({"jobs": sorted(jobs.values(), key=lambda j: j["added"]), "gone": sorted(gone)[-1000:]}, open("jobs.json", "w"), ensure_ascii=False)
print("jobs", len(jobs))
