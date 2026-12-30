#!/usr/bin/env python3
"""Generate the HAMIN UI string resources (values/strings_hamin.xml and values-fa/strings_hamin.xml).

Usage (from anywhere):  python3 tools/strings/genstrings.py
The source of truth is strings.py (dict S, key -> (en, fa)) plus strings_extra.py (dict extra, same shape).
"""
import os

here = os.path.dirname(os.path.abspath(__file__))
repo = os.path.dirname(os.path.dirname(here))
S = {}
exec(open(os.path.join(here, 'strings.py'), encoding='utf-8').read())
extra = {}
extra_path = os.path.join(here, 'strings_extra.py')
if os.path.exists(extra_path):
    exec(open(extra_path, encoding='utf-8').read())
    S.update(extra)

# Keys whose text is the same in every language (brand, protocol names, pure number/symbol formats). They are
# written once, in values/, with translatable="false", and left out of values-fa/, so no locale reports them as
# missing (lint MissingTranslation) and none can drift. Their English and Persian entries above must be equal.
UNTRANSLATABLE = {
    "hamin_ai_title",       # "HAMIN AI" (brand)
    "hamin_lab_var_dns",    # "DNS"
    "hamin_lab_var_mux",    # "Mux" (Xray setting name)
    "hamin_stats_up_down",  # "↑ %1$s · ↓ %2$s"
    "hamin_test_progress",  # "%1$d / %2$d"
}
for _k in UNTRANSLATABLE:
    assert S[_k][0] == S[_k][1], f"{_k}: untranslatable keys must have the same en and fa text"


def esc(t):
    t = t.replace('&', '&amp;').replace('<', '&lt;').replace('>', '&gt;')
    t = t.replace("\\", "\\\\").replace("'", "\\'").replace('"', '\\"').replace("\n", "\\n")
    if t.startswith('@') or t.startswith('?'):
        t = '\\' + t
    return t


base = os.path.join(repo, 'V2rayNG', 'app', 'src', 'main', 'res')
for idx, folder in ((0, 'values'), (1, 'values-fa')):
    lines = ['<?xml version="1.0" encoding="utf-8"?>',
             '<!-- HAMIN Aurora UI strings (Phase 1). Generated from tools/strings/strings.py; keep en and fa in step. -->',
             '<resources>']
    for k in sorted(S):
        if k in UNTRANSLATABLE and idx == 1:
            continue
        v = S[k][idx]
        fmt = '' if '%' in v and '$' in v else (' formatted="false"' if '%' in v else '')
        tr = ' translatable="false"' if k in UNTRANSLATABLE else ''
        lines.append(f'    <string name="{k}"{tr}{fmt}>{esc(v)}</string>')
    lines.append('</resources>')
    with open(os.path.join(base, folder, 'strings_hamin.xml'), 'w', encoding='utf-8') as f:
        f.write('\n'.join(lines) + '\n')
print(len(S), 'strings written')
