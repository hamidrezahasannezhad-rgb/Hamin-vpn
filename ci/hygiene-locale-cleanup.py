#!/usr/bin/env python3
# Remove HAMIN-hygiene-removed promotional strings that P85 re-added to locale files.
import glob, re
names = ['summary_pref_tg_group', 'toast_tg_app_not_found', 'title_tg_channel', 'title_donate', 'title_pref_promotion']
changed = False
for f in glob.glob('V2rayNG/app/src/main/res/values-*/strings.xml'):
    s = open(f, encoding='utf-8').read()
    o = s
    for n in names:
        s = re.sub(r'^[ \t]*<string name="' + n + r'">.*?</string>\r?\n', '', s, flags=re.M)
    if s != o:
        open(f, 'w', encoding='utf-8').write(s)
        print('cleaned', f)
        changed = True
print('locale cleanup changed=' + str(changed))
