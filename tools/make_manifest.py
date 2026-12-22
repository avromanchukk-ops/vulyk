"""Складає vulyk/web/manifest.json: версія + sha1 кожного файлу гри. Застосунок качає по повітрю лише змінені файли."""
import hashlib, json, os, sys
web = os.path.join(os.path.dirname(__file__), '..', 'web')
version = int(sys.argv[1]) if len(sys.argv) > 1 else 1
files = {}
for root, _, names in os.walk(web):
    for n in sorted(names):
        p = os.path.join(root, n); rel = os.path.relpath(p, web).replace(os.sep, '/')
        if rel == 'manifest.json': continue
        files[rel] = hashlib.sha1(open(p, 'rb').read()).hexdigest()
old = {}
mp = os.path.join(web, 'manifest.json')
if os.path.exists(mp): old = json.load(open(mp))
if old.get('files') == files:  # нічого не змінилось — версію не чіпаємо
    print('unchanged', old.get('version')); sys.exit(0)
json.dump({'version': version, 'files': files}, open(mp, 'w'), ensure_ascii=False, indent=0, sort_keys=True)
print('manifest', version, len(files), 'files')
