#!/bin/bash
# 小满实时聊天同步：手机 prefs(chat.messages) → static/xiaoman-live.json
set -u
ADB=/srv/aicode/android-sdk/platform-tools/adb
OUT=/srv/aihub/crates/hub/static/xiaoman-live.json
TMP=/tmp/xm-prefs-raw.xml

$ADB shell "su -c 'cat /data/data/com.xiaoman.app/shared_prefs/xiaoman.xml 2>/dev/null'" > "$TMP" 2>/dev/null

python3 - "$TMP" "$OUT" <<'PY'
import sys, re, json, time, html

raw_path, out_path = sys.argv[1], sys.argv[2]
try:
    raw = open(raw_path, encoding='utf-8', errors='replace').read()
except Exception:
    raw = ''

m = re.search(r'chat\.messages\.v1">(.*?)</string>', raw, re.S)
msgs = []
if m:
    try:
        arr = json.loads(html.unescape(m.group(1)))
        for x in arr[-80:]:
            t = (x.get('text') or '').strip()
            if not t or (x.get('kind') or 'text') not in ('text', ''):
                continue
            msgs.append({
                'fromMe': bool(x.get('fromMe')),
                'text': t[:1000],
                'time': x.get('time') or '',
                'error': bool(x.get('error')),
                'kind': x.get('kind') or 'text',
                'hasImage': bool(x.get('image')),
            })
    except Exception as e:
        print('parse error:', e)

out = {'updated': time.strftime('%Y-%m-%d %H:%M:%S'), 'count': len(msgs), 'messages': msgs}
open(out_path, 'w', encoding='utf-8').write(json.dumps(out, ensure_ascii=False, indent=1))
print('synced:', len(msgs), 'messages at', out['updated'])
PY
