#!/usr/bin/env python3
"""Title font of the first-start intro (app/src/main/assets/intro.html).

The intro's titles use Google Sans Medium (OFL-1.1), cut down to the letters of the titles and embedded in the page as
a data: URL (a font fetched from file:// may be refused by WebView: fonts are loaded in CORS mode). This script makes
that cut-down font and checks it. Development only; nothing here goes into the app.

  python3 subset.py --check   exit 1 and list the title letters the embedded font lacks (no change)
  python3 subset.py           make a new font from the titles' letters and write it into intro.html

Needs: pip install fonttools brotli; npm (fetches @fontsource/google-sans 5.3.2, the pin tools/readme-badges uses).
The titles are the text of every element with class "display" in intro.html, so a changed title is picked up.
"""
import base64, html, io, os, re, subprocess, sys, tarfile, tempfile

from fontTools import subset
from fontTools.ttLib import TTFont

HERE = os.path.dirname(os.path.abspath(__file__))
PAGE = os.path.normpath(os.path.join(HERE, '../../app/src/main/assets/intro.html'))
PACKAGE = '@fontsource/google-sans@5.3.2'
SOURCE = 'package/files/google-sans-latin-500-normal.woff2'
DATA = re.compile(r'(url\("data:font/woff2;base64,)([A-Za-z0-9+/=]+)("\))')


def titles(page):
    """Text of every class="display" element (tags removed, entities decoded)."""
    out = []
    for m in re.finditer(r'<(h1|h2|div|p)[^>]*class="display"[^>]*>(.*?)</\1>', page, re.S):
        out.append(html.unescape(re.sub(r'<[^>]+>', '', m.group(2))))
    return out


def letters(page):
    return sorted(set(''.join(titles(page))) | {' '})


def missing(page):
    font = TTFont(io.BytesIO(base64.b64decode(DATA.search(page).group(2))))
    cmap = font.getBestCmap()
    return [c for c in letters(page) if ord(c) not in cmap]


def make(page):
    with tempfile.TemporaryDirectory() as tmp:
        subprocess.run(['npm', 'pack', PACKAGE, '--silent'], cwd=tmp, check=True, stdout=subprocess.DEVNULL)
        tgz = next(f for f in os.listdir(tmp) if f.endswith('.tgz'))
        with tarfile.open(os.path.join(tmp, tgz)) as t:
            src = t.extractfile(SOURCE).read()
        options = subset.Options()
        options.flavor = 'woff2'
        options.layout_features = ['*']  # keep kerning and ligatures for these letters
        font = TTFont(io.BytesIO(src))
        s = subset.Subsetter(options)
        s.populate(text=''.join(letters(page)))
        s.subset(font)
        buf = io.BytesIO()
        font.flavor = 'woff2'
        font.save(buf)
    data = base64.b64encode(buf.getvalue()).decode()
    print('font: %d bytes (%d base64), letters: %s' % (len(buf.getvalue()), len(data), ''.join(letters(page))))
    return DATA.sub(lambda m: m.group(1) + data + m.group(3), page, count=1)


if __name__ == '__main__':
    page = open(PAGE, encoding='utf-8').read()
    print('titles:', titles(page))
    if '--check' not in sys.argv:
        page = make(page)
        open(PAGE, 'w', encoding='utf-8').write(page)
    gone = missing(page)
    print('missing in the font:', ' '.join(repr(c) for c in gone) if gone else 'none')
    sys.exit(1 if gone else 0)
