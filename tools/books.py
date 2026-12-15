"""Keeps the book list of the Ahmad Burhan site: reads signed "book" / "bookdel" messages from the post topic,
saves each PDF (checked against its hash) as books/<id>.pdf and writes books.json (in the current folder)."""
import base64, hashlib, json, os, sys, urllib.request
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec

topic, pub_b64 = sys.argv[1], sys.argv[2]
pub = serialization.load_der_public_key(base64.b64decode(pub_b64))
data = {"books": [], "deleted": []}
if os.path.exists("books.json"):
    try: data = json.load(open("books.json"))
    except Exception: pass
books = {b["id"]: b for b in data.get("books", [])}
deleted = set(data.get("deleted", []))

raw = urllib.request.urlopen(f"https://ntfy.sh/{topic}/json?poll=1&since=all", timeout=30).read().decode()
for line in raw.splitlines():
    try:
        ev = json.loads(line); o = json.loads(ev.get("message", ""))
    except Exception:
        continue
    if o.get("k") not in ("book", "bookdel"):
        continue
    payload = "\n".join(str(o.get(k, "")) for k in ("ts", "k", "t", "b", "l", "snd", "h")).encode()
    try:
        pub.verify(base64.b64decode(o["s"]), payload, ec.ECDSA(hashes.SHA256()))
    except Exception:
        continue
    if o["k"] == "bookdel":
        bid = o.get("h", "")
        deleted.add(bid); books.pop(bid, None)
        if os.path.exists(f"books/{bid}.pdf"): os.remove(f"books/{bid}.pdf")
        continue
    bid = str(o["ts"])
    if bid in books or bid in deleted:
        continue
    book = {"id": bid, "title": o.get("t", ""), "cat": o.get("b", "written"), "link": o.get("l", ""), "file": ""}
    att = ev.get("attachment")
    if o.get("h") and att:
        try:
            pdf = urllib.request.urlopen(att["url"], timeout=120).read()
            if hashlib.sha256(pdf).hexdigest() == o["h"]:
                os.makedirs("books", exist_ok=True)
                open(f"books/{bid}.pdf", "wb").write(pdf)
                book["file"] = f"books/{bid}.pdf"
        except Exception as e:
            print("download failed", bid, e)
    if book["file"] or book["link"]:
        books[bid] = book
        print("added", bid, book["title"])

out = sorted(books.values(), key=lambda b: -int(b["id"]))
json.dump({"books": out, "deleted": sorted(deleted)[-500:]}, open("books.json", "w", encoding="utf-8"), ensure_ascii=False)
print(len(out), "books")
