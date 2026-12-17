"""Build Safa's widget fonts: the app's own typefaces with the app's 'AS Num' figures (Inter digits) merged in,
so Android text looks exactly like the app's CSS stack ("AS Num", Manrope / Cormorant Garamond / Amiri).
All sources are SIL Open Font License; outputs are renamed 'Safa …' and carry the licence in their name table."""
import glob, io, re, base64, os, sys
from fontTools.ttLib import TTFont
from fontTools.merge import Merger
from fontTools.varLib import instancer
from fontTools.pens.ttGlyphPen import TTGlyphPen
from fontTools.pens.transformPen import TransformPen
from fontTools.pens.recordingPen import DecomposingRecordingPen

FS = '/tmp/fonts/node_modules/@fontsource/'
OUT = sys.argv[1]
os.makedirs(OUT, exist_ok=True)
src = open('/home/claude/safa/app/core.js').read()
ASNUM = base64.b64decode(re.search(r"atob\('([^']+)'\)", src).group(1))

def subsets(family, weight, wanted):
    fs = []
    for sub in wanted:
        p = f'{FS}{family}/files/{family}-{sub}-{weight}-normal.woff2'
        if os.path.exists(p):
            f = TTFont(p); f.flavor = None
            b = io.BytesIO(); f.save(b); b.seek(0); fs.append(b)
    return fs

def merged(family, weight, wanted):
    files = subsets(family, weight, wanted)
    tmp = []
    for i, b in enumerate(files):
        pth = f'/tmp/fonts/_{family}_{weight}_{i}.ttf'; open(pth, 'wb').write(b.read()); tmp.append(pth)
    if len(tmp) == 1: return TTFont(tmp[0])
    m = Merger()
    return m.merge(tmp)

def add_digits(font, weight):
    inter = TTFont(io.BytesIO(ASNUM))
    inter = instancer.instantiateVariableFont(inter, {'wght': weight})
    gs = inter.getGlyphSet(); icmap = inter.getBestCmap()
    scale = font['head'].unitsPerEm / inter['head'].unitsPerEm
    cmap = font.getBestCmap(); order = font.getGlyphOrder()
    for cp, gname in icmap.items():
        rec = DecomposingRecordingPen(gs); gs[gname].draw(rec)
        pen = TTGlyphPen(None); rec.replay(TransformPen(pen, (scale, 0, 0, scale, 0, 0)))
        g = pen.glyph()
        target = cmap.get(cp)
        if target is None:
            target = f'safanum{cp:04X}'; order.append(target); font.setGlyphOrder(order)
            for t in font['cmap'].tables:
                if t.isUnicode(): t.cmap[cp] = target
        font['glyf'][target] = g
        g.recalcBounds(font['glyf'])
        adv = round(inter['hmtx'][gname][0] * scale)
        font['hmtx'][target] = (adv, getattr(g, 'xMin', 0))
    for t in ('hdmx', 'LTSH', 'VDMX'):
        if t in font: del font[t]
    font['maxp'].numGlyphs = len(font.getGlyphOrder())

def rename(font, family, style, credit):
    name = font['name']
    full = f'{family} {style}'.strip()
    lic = ('This Font Software is licensed under the SIL Open Font License, Version 1.1. ' + credit +
           ' Figures from Inter (The Inter Project Authors). Modified for the Safa app.')
    for rec in list(name.names):
        if rec.nameID in (1, 2, 3, 4, 6, 16, 17, 13, 14): name.removeNames(nameID=rec.nameID)
    for nid, val in ((1, family), (2, 'Regular'), (3, full + ';Safa'), (4, full), (6, full.replace(' ', '')),
                     (16, family), (17, style or 'Regular'), (13, lic), (14, 'https://openfontlicense.org')):
        name.setName(val, nid, 3, 1, 0x409)
        name.setName(val, nid, 1, 0, 0)

LAT = ['latin', 'latin-ext']
JOBS = [
    ('safa_text_regular',   'manrope', 400, LAT + ['cyrillic', 'cyrillic-ext', 'greek', 'vietnamese'], 'Safa Text', 'Regular', 'Manrope (The Manrope Project Authors).'),
    ('safa_text_medium',    'manrope', 500, LAT + ['cyrillic', 'cyrillic-ext', 'greek', 'vietnamese'], 'Safa Text', 'Medium', 'Manrope (The Manrope Project Authors).'),
    ('safa_text_semibold',  'manrope', 600, LAT + ['cyrillic', 'cyrillic-ext', 'greek', 'vietnamese'], 'Safa Text', 'SemiBold', 'Manrope (The Manrope Project Authors).'),
    ('safa_text_bold',      'manrope', 700, LAT + ['cyrillic', 'cyrillic-ext', 'greek', 'vietnamese'], 'Safa Text', 'Bold', 'Manrope (The Manrope Project Authors).'),
    ('safa_display_semibold', 'cormorant-garamond', 600, LAT + ['cyrillic', 'cyrillic-ext', 'vietnamese'], 'Safa Display', 'SemiBold', 'Cormorant Garamond (The Cormorant Project Authors).'),
    ('safa_arabic_regular', 'amiri', 400, ['arabic'] + LAT, 'Safa Arabic', 'Regular', 'Amiri (The Amiri Project Authors).'),
    ('safa_arabic_bold',    'amiri', 700, ['arabic'] + LAT, 'Safa Arabic', 'Bold', 'Amiri (The Amiri Project Authors).'),
]
only = set(sys.argv[2:])
for out, fam, w, subs, family, style, credit in JOBS:
    if only and out not in only: continue
    f = merged(fam, w, subs)
    add_digits(f, w)
    rename(f, family, style, credit)
    p = os.path.join(OUT, out + '.ttf'); f.save(p)
    t = TTFont(p); cm = t.getBestCmap()
    print(out, os.path.getsize(p) // 1024, 'KB', len(t.getGlyphOrder()), 'glyphs', 'digits', all(c in cm for c in range(0x30, 0x3A)), 'Ж' if 0x416 in cm else '', 'ع' if 0x639 in cm else '')
