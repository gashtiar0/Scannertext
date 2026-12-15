"""Reads the public preview of a Telegram channel (t.me/s/<name>) and writes its latest posts as JSON."""
import html, json, re, sys, urllib.request

name = sys.argv[1]
out = sys.argv[2]
posts, before = [], None
for _ in range(3):                       # ~60 newest posts
    url = f"https://t.me/s/{name}" + (f"?before={before}" if before else "")
    req = urllib.request.Request(url, headers={"User-Agent": "Mozilla/5.0 (Linux; Android 13) Chrome/120 Mobile Safari/537.36"})
    page = urllib.request.urlopen(req, timeout=30).read().decode("utf-8", "replace")
    chunk = []
    for part in page.split(f'data-post="{name}/')[1:]:
        pid = part.split('"', 1)[0]
        if not pid.isdigit():
            continue
        m = re.search(r'class="tgme_widget_message_text[^"]*"[^>]*>(.*?)</div>', part, re.S)
        text = m.group(1) if m else ""
        text = re.sub(r"<br\s*/?>", "\n", text)
        text = html.unescape(re.sub(r"<[^>]+>", "", text)).strip()
        m = re.search(r"(?:tgme_widget_message_photo_wrap|tgme_widget_message_video_thumb|link_preview_image)[^>]*?background-image:url\('([^']+)'\)", part)
        img = m.group(1) if m else ""
        m = re.search(r'<time datetime="([^"]+)"', part)
        t = m.group(1) if m else ""
        m = re.search(r'tgme_widget_message_views">([^<]*)<', part)
        views = m.group(1) if m else ""
        if text or img:
            chunk.append({"id": pid, "text": text, "image": img, "time": t, "views": views})
    if not chunk:
        break
    posts += chunk
    before = min(int(p["id"]) for p in chunk)
posts = sorted({p["id"]: p for p in posts}.values(), key=lambda p: -int(p["id"]))
m = re.search(r'tgme_channel_info_counter"><span class="counter_value">([^<]+)</span> <span class="counter_type">subscribers', page)
json.dump({"channel": name, "subscribers": m.group(1) if m else "", "posts": posts}, open(out, "w", encoding="utf-8"), ensure_ascii=False)
print(len(posts), "posts")
