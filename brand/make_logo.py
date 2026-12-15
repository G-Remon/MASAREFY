"""Builds Masarefy logo SVGs with text converted to outlines (no font needed to view)."""
import io
import sys
from pathlib import Path

import uharfbuzz as hb
from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen
from fontTools.ttLib import TTFont

FONTS = Path(sys.argv[1])
OUT = Path(sys.argv[2])
OUT.mkdir(parents=True, exist_ok=True)

TEAL = "#0B6B5C"
TEAL_DARK = "#0A4D43"
GOLD = "#E8A33D"
INK = "#12201D"
PAPER = "#F7F5EE"
WHITE = "#FFFFFF"


def load(name):
    f = TTFont(FONTS / name)
    buf = io.BytesIO()
    f.flavor = None
    f.save(buf)
    return f, buf.getvalue()


def text_path(text, fontfile, size, x, baseline, rtl=False, anchor="start"):
    """Shape text and return (svg path d, width)."""
    tt, data = load(fontfile)
    face = hb.Face(data)
    font = hb.Font(face)
    upem = face.upem
    buf = hb.Buffer()
    buf.add_str(text)
    buf.guess_segment_properties()
    if rtl:
        buf.direction = "rtl"
    hb.shape(font, buf, {"kern": True, "liga": True})
    scale = size / upem
    width = sum(p.x_advance for p in buf.glyph_positions) * scale
    if anchor == "end":
        x -= width
    elif anchor == "middle":
        x -= width / 2
    gs = tt.getGlyphSet()
    order = tt.getGlyphOrder()
    pen = SVGPathPen(gs)
    cx = 0
    for info, pos in zip(buf.glyph_infos, buf.glyph_positions):
        g = order[info.codepoint]
        tp = TransformPen(pen, (scale, 0, 0, -scale, x + (cx + pos.x_offset) * scale, baseline - pos.y_offset * scale))
        gs[g].draw(tp)
        cx += pos.x_advance
    return pen.getCommands(), width


AR_BOLD = "ibm-plex-sans-arabic-arabic-700-normal.woff2"
LAT_MED = "ibm-plex-sans-arabic-latin-500-normal.woff2"
LAT_BOLD = "ibm-plex-sans-arabic-latin-700-normal.woff2"


def mark(x=0, y=0, s=1.0, bg=TEAL, coin=GOLD, line=WHITE, rounded=True):
    """The symbol: a coin (the loop of the letter meem) whose tail dips then rises as a growth line.
    Drawn on a 120x120 grid."""
    t = f'transform="translate({x} {y}) scale({s})"'
    bgel = f'<rect width="120" height="120" rx="30" fill="{bg}"/>' if rounded else ""
    return f'''<g {t}>{bgel}
  <circle cx="42" cy="50" r="17" fill="{coin}"/>
  <path d="M56 62 L68 82 L93 37" fill="none" stroke="{line}" stroke-width="11" stroke-linecap="round" stroke-linejoin="round"/>
  <path d="M78 36 L94 34 L95 50" fill="none" stroke="{line}" stroke-width="9" stroke-linecap="round" stroke-linejoin="round"/>
</g>'''


def svg(w, h, body, bg=None):
    b = f'<rect width="{w}" height="{h}" fill="{bg}"/>' if bg else ""
    return f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {w} {h}" width="{w}" height="{h}">{b}{body}</svg>\n'


# 1) App icon / mark
(OUT / "masarefy-mark.svg").write_text(svg(120, 120, mark()))
# mark on dark ground variant: teal-dark bg kept, works on any ground
(OUT / "masarefy-mark-mono-white.svg").write_text(svg(120, 120, mark(bg="none", coin=WHITE, line=WHITE, rounded=False)))

# 2) Horizontal lockup: mark on the right (Arabic reading start), Arabic name, latin under it
def lockup(ink, sub, fname, bg=None):
    W, H = 540, 140
    ar_d, ar_w = text_path("مصاريفي", AR_BOLD, 64, 392, 78, rtl=True, anchor="end")
    la_d, la_w = text_path("MASAREFY", LAT_MED, 19, 392, 116, anchor="end")
    body = mark(400, 10, 1.0) + f'<path d="{ar_d}" fill="{ink}"/><path d="{la_d}" fill="{sub}"/>'
    (OUT / fname).write_text(svg(W, H, body, bg))
    return ar_w

lockup(INK, TEAL, "masarefy-logo-horizontal.svg")
lockup(PAPER, GOLD, "masarefy-logo-horizontal-dark.svg", bg=TEAL_DARK)

# 3) Stacked lockup (splash screen)
W, H = 320, 300
ar_d, _ = text_path("مصاريفي", AR_BOLD, 60, 160, 222, rtl=True, anchor="middle")
la_d, _ = text_path("MASAREFY", LAT_MED, 18, 160, 262, anchor="middle")
(OUT / "masarefy-logo-stacked.svg").write_text(svg(W, H, mark(100, 20, 1.0) + f'<path d="{ar_d}" fill="{INK}"/><path d="{la_d}" fill="{TEAL}"/>'))

# 4) Wordmark only
ar_d, ar_w = text_path("مصاريفي", AR_BOLD, 72, 8, 84, rtl=True)
(OUT / "masarefy-wordmark-ar.svg").write_text(svg(int(ar_w + 16), 110, f'<path d="{ar_d}" fill="{INK}"/>'))
print("ok")
