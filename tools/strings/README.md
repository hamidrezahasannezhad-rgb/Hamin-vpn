# HAMIN string generator

`values/strings_hamin.xml` and `values-fa/strings_hamin.xml` are **generated** — do not edit them by hand.

- `strings.py` — dict `S`: resource key → `(English, Persian)`.
- `strings_extra.py` — dict `extra`, same shape (About / What's new / Privacy texts and later additions).
- `genstrings.py` — writes both XML files (escapes `& < > ' " \ newline`, marks `%` strings without positional args `formatted="false"`).

```
python3 tools/strings/genstrings.py
```

Keys in `UNTRANSLATABLE` (genstrings.py: brand, protocol names, pure formats; en must equal fa) are written once
with `translatable="false"` and not into values-fa.

Rules: add every key in both languages; the app name stays English "HAMIN" in Persian too; run the generator and commit
the scripts and both XML files together.
