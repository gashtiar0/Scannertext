"""Keeps the Dubra shop's chats and customer list (ntfy forgets after ~12 h).
Everything stays encrypted: only the owner's key (and each customer's own thread key) can read it.
inbox.json = new-thread notices, cust.json = customer records, chat.json = {thread: [messages]}."""
import json, os, re, sys, urllib.request

topic = sys.argv[1]

def poll(t):
    try:
        raw = urllib.request.urlopen(f"https://ntfy.sh/{t}/json?poll=1&since=all", timeout=30).read().decode()
    except Exception:
        return []
    out = []
    for line in raw.splitlines():
        try:
            ev = json.loads(line)
        except Exception:
            continue
        if ev.get("event", "message") == "message":
            out.append({"id": ev["id"], "time": ev.get("time", 0), "message": ev.get("message", "")})
    return out

def merge(old, new, cap):
    have = {e["id"]: e for e in old}
    for e in new:
        have.setdefault(e["id"], e)
    return sorted(have.values(), key=lambda e: e["time"])[-cap:]

def load(name, default):
    try: return json.load(open(name))
    except Exception: return default

inbox = merge(load("inbox.json", []), poll(topic + "-in"), 5000)
cust = merge(load("cust.json", []), poll(topic + "-cu"), 20000)
chat = load("chat.json", {})
threads = set(chat.keys())
for e in inbox:
    try:
        th = json.loads(e["message"]).get("th", "")
        if re.fullmatch(r"dubra-t-[0-9a-f]{20,40}", th): threads.add(th)
    except Exception:
        pass
for th in threads:
    chat[th] = merge(chat.get(th, []), poll(th), 2000)
json.dump(inbox, open("inbox.json", "w")); json.dump(cust, open("cust.json", "w")); json.dump(chat, open("chat.json", "w"))
print("threads", len(threads), "customers", len(cust))
