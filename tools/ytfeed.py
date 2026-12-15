"""Latest videos of a YouTube channel (by @handle) as JSON, via the channel's public RSS feed."""
import json, re, sys, urllib.request
import xml.etree.ElementTree as ET

handle, out = sys.argv[1], sys.argv[2]
UA = {"User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/120 Safari/537.36", "Accept-Language": "en"}
page = urllib.request.urlopen(urllib.request.Request(f"https://www.youtube.com/@{handle}", headers=UA), timeout=30).read().decode("utf-8", "replace")
m = re.search(r'"(?:externalId|channelId)":"(UC[\w-]{22})"', page) or re.search(r'channel/(UC[\w-]{22})', page)
cid = m.group(1)
title = (re.search(r'<meta property="og:title" content="([^"]*)"', page) or [None, ""])[1]
subs = (re.search(r'"subscriberCountText":\{[^}]*?"simpleText":"([^"]+)"', page) or re.search(r'([\d.,]+[KM]?) subscribers', page) or [None, ""])[1]
xml = urllib.request.urlopen(urllib.request.Request(f"https://www.youtube.com/feeds/videos.xml?channel_id={cid}", headers=UA), timeout=30).read()
ns = {"a": "http://www.w3.org/2005/Atom", "yt": "http://www.youtube.com/xml/schemas/2015", "media": "http://search.yahoo.com/mrss/"}
vids = []
for e in ET.fromstring(xml).findall("a:entry", ns):
    vid = e.find("yt:videoId", ns).text
    views = e.find("media:group/media:community/media:statistics", ns)
    vids.append({
        "id": vid,
        "title": e.find("a:title", ns).text or "",
        "time": e.find("a:published", ns).text or "",
        "views": views.get("views") if views is not None else "",
        "thumb": f"https://i.ytimg.com/vi/{vid}/hqdefault.jpg",
        "short": "/shorts/" in (e.find("a:link", ns).get("href") or ""),
    })
json.dump({"handle": handle, "channelId": cid, "title": title, "subscribers": subs, "videos": vids},
          open(out, "w", encoding="utf-8"), ensure_ascii=False)
print(cid, len(vids), "videos")
