"""Collect the day each version was uploaded to APKPure.
Only versions that patches ever supported are looked up (APKPure slows down after a few dozen pages); the others
are left out of the replay, which only affects the "latest available" shown for an app.
Usage: python3 -I prepare.py <dir> <apkeep> <package>...   (after run.ts has created <dir>/index)"""
import glob, json, os, re, subprocess, sys, time, urllib.request
out, apkeep, *pkgs = sys.argv[1:]
OLD = re.compile(r'^(19|20|2024|2025)\.')  # numbered before 2026: older than any replay, no need to look them up
UA = {'User-Agent': 'Mozilla/5.0 (X11; Linux x86_64; rv:140.0) Gecko/20100101 Firefox/140.0'}
def get(u, headers=UA):
    for i in range(4):
        try:
            with urllib.request.urlopen(urllib.request.Request(u, headers=headers), timeout=60) as f: return f.read()
        except urllib.error.HTTPError as e:
            if e.code != 429 or i == 3: raise
            time.sleep(60 * (i + 1))
os.makedirs(f'{out}/apkpure', exist_ok=True)
supported = {}
for f in glob.glob(f'{out}/index/*/*.json'):
    for x in json.load(open(f))['patches']:
        for c in x['packages'] or []: supported.setdefault(c['packageName'], set()).update(c['versions'] or [])
for p in pkgs:
    f = f'{out}/apkpure/{p}.json'
    known = json.load(open(f)) if os.path.exists(f) else {}
    j = json.loads(next(l for l in subprocess.run([apkeep, '-l', '-a', p, '-d', 'apk-pure', '-o', 'output_format=json'], capture_output=True, text=True).stdout.splitlines() if l.startswith('{')))
    for v in [x['version'] for x in j['apps'][p]['available_versions']]:
        if v in known or v not in supported.get(p, ()): continue
        if OLD.match(v): known[v] = '2025-12-31'; continue
        h = get(f'https://apkpure.net/x/{p}/download/{v}').decode('utf8', 'replace')
        m = re.search(r'"datePublished":"(\d{4}-\d\d-\d\d)', h)
        if not m or v not in h: print('no date for', p, v, flush=True); continue
        known[v] = m.group(1)
        json.dump(known, open(f, 'w'), indent=1); time.sleep(4)
    json.dump(known, open(f, 'w'), indent=1)
    print(p, len(known), 'versions')
