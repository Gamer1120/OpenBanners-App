#!/usr/bin/env python3
"""Lists the app's UI texts (t/tn/tk calls) that the website's locale files don't have.
Writes tools/i18n-app-keys.json: {"singular": [...], "plural": [{"one":..,"other":..}]}.
Usage: tools/i18n_missing.py [--check]  (--check: also report missing translations per language in assets/i18n-app)."""
import json, re, sys, glob, os
root = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
src = glob.glob(os.path.join(root, 'app/src/main/java/**/*.kt'), recursive=True)
STR = r'"((?:[^"\\\\]|\\\\.)*)"'
single, plural = set(), {}
for f in src:
    s = open(f, encoding='utf-8').read()
    for m in re.finditer(r'\btn\(\s*' + STR + r'\s*,\s*' + STR, s):
        one, other = (x.encode().decode('unicode_escape').encode('latin-1').decode('utf-8') for x in m.groups())
        plural[other] = one
    for m in re.finditer(r'\bt[k]?\(\s*' + STR, s):
        v = m.group(1).encode().decode('unicode_escape').encode('latin-1').decode('utf-8')
        if '$' in v: continue
        single.add(v)
web = json.load(open(os.path.join(root, 'app/src/main/assets/i18n/keys.json'), encoding='utf-8'))
web_single = set(web['singular']); web_plural = {p['other'] for p in web['plural']}
miss_s = sorted(k for k in single if k not in web_single and k not in web_plural and k not in plural)
miss_p = sorted(({'one': o, 'other': k} for k, o in plural.items() if k not in web_plural), key=lambda p: p['other'])
json.dump({'singular': miss_s, 'plural': miss_p}, open(os.path.join(root, 'tools/i18n-app-keys.json'), 'w', encoding='utf-8'), ensure_ascii=False, indent=1)
print(len(single), 'singular used,', len(plural), 'plural used;', len(miss_s), 'singular +', len(miss_p), 'plural not on the website')
if '--check' in sys.argv:
    for f in sorted(glob.glob(os.path.join(root, 'app/src/main/assets/i18n-app/*.json'))):
        d = json.load(open(f, encoding='utf-8'))
        missing = [k for k in miss_s if not d.get(k)] + [p['other'] for p in miss_p if not isinstance(d.get(p['other']), dict)]
        print(os.path.basename(f), 'missing', len(missing), missing[:5])
