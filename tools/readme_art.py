"""Hand-drawn, animated SVG illustrations for the README.

Usage: python3 tools/readme_art.py [out_dir]   (default docs/assets/readme)

Every line is jittered so it looks drawn by hand, and the pictures move with SMIL (dots travelling along arrows)
and CSS (marching dashes, bobbing, twinkling). GitHub shows animated SVGs in <img> tags. The handwriting font is
Kalam (SIL OFL 1.1, from @fontsource/kalam 5.2.5), embedded as a data URL from docs/assets/readme/fonts/.
"""
import base64
import math
import os
import random
import sys

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
FONT_DIR = os.path.join(ROOT, "docs", "assets", "readme", "fonts")

INK = "#141413"
BG = "#faf9f5"
OAT = "#e8e6dc"
MUTE = "#6b6a64"
FAINT = "#b0aea5"
CLAY = "#d97757"
CLAY_L = "#f5d9cc"
OLIVE = "#788c5d"
OLIVE_L = "#dfe5d3"
SKY = "#6a9bcc"
SKY_L = "#d9e6f3"
FIG = "#c46686"
FIG_L = "#f1d8e1"
KRAFT = "#d4a27f"
KRAFT_L = "#f3e3d3"
HEATHER_L = "#e6e5ee"


def font_css():
    parts = []
    for w in (400, 700):
        with open(os.path.join(FONT_DIR, f"kalam-{w}.woff2"), "rb") as f:
            b = base64.b64encode(f.read()).decode()
        parts.append(f"@font-face{{font-family:'Kalam';font-weight:{w};"
                     f"src:url(data:font/woff2;base64,{b}) format('woff2')}}")
    return "".join(parts)


BASE_CSS = """
text{font-family:'Kalam','Segoe Print','Bradley Hand','Comic Sans MS',cursive;fill:#141413}
.b{font-weight:700}.m{fill:#6b6a64}
.march{stroke-dasharray:7 9;animation:march 1.1s linear infinite}
.march-slow{stroke-dasharray:5 10;animation:march 2.2s linear infinite}
@keyframes march{to{stroke-dashoffset:-32}}
.bob{animation:bob 3.2s ease-in-out infinite}
.bob2{animation:bob 3.8s ease-in-out .6s infinite}
.bob3{animation:bob 4.4s ease-in-out 1.1s infinite}
@keyframes bob{0%,100%{transform:translate(0,0)}50%{transform:translate(0,-7px)}}
.twinkle{transform-box:fill-box;transform-origin:center;animation:tw 2.4s ease-in-out infinite}
@keyframes tw{0%,100%{opacity:.25;transform:scale(.6)}50%{opacity:1;transform:scale(1.1)}}
.draw{stroke-dasharray:1;stroke-dashoffset:1;animation:draw 5s ease-in-out infinite}
@keyframes draw{0%{stroke-dashoffset:1}25%,85%{stroke-dashoffset:0}100%{stroke-dashoffset:-1}}
.pulse{transform-box:fill-box;transform-origin:center;animation:pulse 2.6s ease-in-out infinite}
@keyframes pulse{0%,100%{opacity:.15;transform:scale(.97)}50%{opacity:.5;transform:scale(1.03)}}
.wiggle{transform-box:fill-box;transform-origin:center;animation:wig 3s ease-in-out infinite}
@keyframes wig{0%,100%{transform:rotate(-2deg)}50%{transform:rotate(2deg)}}
.spin{transform-box:fill-box;transform-origin:0% 100%;animation:spin 4s linear infinite}
@keyframes spin{to{transform:rotate(360deg)}}
@media (prefers-reduced-motion:reduce){*{animation:none!important}}
"""


class Svg:
    def __init__(self, w, h, seed, title, desc):
        self.w, self.h = w, h
        self.r = random.Random(seed)
        self.title, self.desc = title, desc
        self.items = []
        self.css = ""
        self.uid = 0

    # ------------------------------------------------------------ primitives
    def j(self, a=1.6):
        return self.r.uniform(-a, a)

    def add(self, s):
        self.items.append(s)

    def nid(self, p="i"):
        self.uid += 1
        return f"{p}{self.uid}"

    @staticmethod
    def smooth(pts, closed=False):
        """Catmull-Rom through points, as a cubic Bezier path."""
        if len(pts) < 3:
            (x1, y1), (x2, y2) = pts[0], pts[-1]
            return f"M{x1:.1f} {y1:.1f}L{x2:.1f} {y2:.1f}"
        p = pts + pts[:3] if closed else [pts[0]] + pts + [pts[-1]]
        d = f"M{p[1][0]:.1f} {p[1][1]:.1f}"
        n = len(pts) if closed else len(pts) - 1
        for i in range(1, n + 1):
            p0, p1, p2, p3 = p[i - 1], p[i], p[i + 1], p[i + 2]
            c1 = (p1[0] + (p2[0] - p0[0]) / 6, p1[1] + (p2[1] - p0[1]) / 6)
            c2 = (p2[0] - (p3[0] - p1[0]) / 6, p2[1] - (p3[1] - p1[1]) / 6)
            d += f"C{c1[0]:.1f} {c1[1]:.1f} {c2[0]:.1f} {c2[1]:.1f} {p2[0]:.1f} {p2[1]:.1f}"
        return d + ("Z" if closed else "")

    def line_d(self, x1, y1, x2, y2, a=1.4):
        mx, my = (x1 + x2) / 2 + self.j(a * 1.4), (y1 + y2) / 2 + self.j(a * 1.4)
        return (f"M{x1 + self.j(a):.1f} {y1 + self.j(a):.1f}Q{mx:.1f} {my:.1f} "
                f"{x2 + self.j(a):.1f} {y2 + self.j(a):.1f}")

    def stroke(self, d, color=INK, w=2.4, cls="", extra=""):
        c = f' class="{cls}"' if cls else ""
        self.add(f'<path d="{d}" fill="none" stroke="{color}" stroke-width="{w}" stroke-linecap="round" '
                 f'stroke-linejoin="round"{c}{extra}/>')

    def rline(self, x1, y1, x2, y2, color=INK, w=2.4, passes=2):
        for _ in range(passes):
            self.stroke(self.line_d(x1, y1, x2, y2), color, w if _ == 0 else w * 0.6)

    def rrect_pts(self, x, y, w, h, r=14, a=1.8):
        pts = []
        steps = 4
        corners = [(x + r, y), (x + w - r, y), (x + w, y + r), (x + w, y + h - r),
                   (x + w - r, y + h), (x + r, y + h), (x, y + h - r), (x, y + r)]
        for i in range(0, 8, 2):
            (sx, sy), (ex, ey) = corners[i], corners[i + 1]
            for k in range(steps + 1):
                t = k / steps
                pts.append((sx + (ex - sx) * t + self.j(a), sy + (ey - sy) * t + self.j(a)))
        return pts

    def rrect(self, x, y, w, h, fill=None, color=INK, sw=2.4, r=14, hatch=None, dashed=False, cls=""):
        g = f'<g class="{cls}">' if cls else "<g>"
        self.add(g)
        if fill:
            self.add(f'<path d="{self.smooth(self.rrect_pts(x + 3, y + 3, w, h, r, 1), True)}" fill="{OAT}" '
                     f'opacity=".55"/>')
            self.add(f'<path d="{self.smooth(self.rrect_pts(x, y, w, h, r, 1), True)}" fill="{fill}"/>')
        if hatch:
            self.hatch(x + 4, y + 4, w - 8, h - 8, hatch)
        for k in range(1 if dashed else 2):
            d = self.smooth(self.rrect_pts(x, y, w, h, r), True)
            extra = ' stroke-dasharray="9 8"' if dashed else ""
            self.stroke(d, color, sw if k == 0 else sw * 0.55, extra=extra)
        self.add("</g>")

    def hatch(self, x, y, w, h, color, gap=9, op=0.5):
        cid = self.nid("c")
        self.add(f'<clipPath id="{cid}"><rect x="{x}" y="{y}" width="{w}" height="{h}" rx="10"/></clipPath>')
        self.add(f'<g clip-path="url(#{cid})" opacity="{op}">')
        t = -h
        while t < w:
            self.stroke(self.line_d(x + t, y + h, x + t + h, y, 1), color, 1.6)
            t += gap
        self.add("</g>")

    def ellipse_d(self, cx, cy, rx, ry, a=1.6, turns=1.08, n=14):
        pts = []
        start = self.r.uniform(0, 2 * math.pi)
        for k in range(int(n * turns) + 1):
            t = start + 2 * math.pi * k / n
            pts.append((cx + (rx + self.j(a)) * math.cos(t), cy + (ry + self.j(a)) * math.sin(t)))
        return self.smooth(pts)

    def rellipse(self, cx, cy, rx, ry, fill=None, color=INK, sw=2.4, cls=""):
        g = f'<g class="{cls}">' if cls else "<g>"
        self.add(g)
        if fill:
            self.add(f'<ellipse cx="{cx}" cy="{cy}" rx="{rx}" ry="{ry}" fill="{fill}"/>')
        self.stroke(self.ellipse_d(cx, cy, rx, ry), color, sw)
        self.add("</g>")

    def arrow(self, pts, color=INK, w=2.4, dashed=False, head=True, cls=None):
        d = self.smooth([(x + self.j(1), y + self.j(1)) for x, y in pts])
        if dashed:
            self.stroke(d, color, w, cls=cls or "march")
        else:
            self.stroke(d, color, w)
        if head:
            (x1, y1), (x2, y2) = pts[-2], pts[-1]
            ang = math.atan2(y2 - y1, x2 - x1)
            for s in (-1, 1):
                a = ang + math.pi + s * 0.45
                self.stroke(self.line_d(x2, y2, x2 + 13 * math.cos(a), y2 + 13 * math.sin(a), 0.8), color, w)
        return d

    def dot(self, path_d, color=CLAY, r=6.5, dur=3, begin=0, back=False, ring=True):
        kp = ' keyPoints="0;1;0" keyTimes="0;0.5;1" calcMode="linear"' if back else ""
        anim = (f'<animateMotion dur="{dur}s" begin="{-begin - 0.01:.2f}s" repeatCount="indefinite" path="{path_d}"'
                f'{kp}/>')
        ring_s = (f'<circle r="{r + 4}" fill="none" stroke="{color}" stroke-width="1.5" opacity=".45">{anim}'
                  f'</circle>') if ring else ""
        self.add(f'{ring_s}<circle r="{r}" fill="{color}" stroke="{INK}" stroke-width="1.6">{anim}</circle>')

    def text(self, x, y, s, size=22, bold=False, muted=False, anchor="middle", color=None, rot=0, cls=""):
        s = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        c = " ".join(filter(None, ["b" if bold else "", "m" if muted else "", cls]))
        st = f' style="fill:{color}"' if color else ""
        tr = f' transform="rotate({rot} {x} {y})"' if rot else ""
        self.add(f'<text x="{x}" y="{y}" font-size="{size}" text-anchor="{anchor}" class="{c}"{st}{tr}>{s}</text>')

    def sparkle(self, x, y, s=10, color=CLAY, delay=0):
        d = (f"M{x} {y - s}Q{x + s * .15} {y - s * .15} {x + s} {y}Q{x + s * .15} {y + s * .15} {x} {y + s}"
             f"Q{x - s * .15} {y + s * .15} {x - s} {y}Q{x - s * .15} {y - s * .15} {x} {y - s}Z")
        self.add(f'<path d="{d}" fill="{color}" class="twinkle" style="animation-delay:{delay}s"/>')

    def squiggle(self, x, y, w, color=CLAY, sw=3.5, cls="draw"):
        pts = []
        n = int(w / 14)
        for k in range(n + 1):
            pts.append((x + k * w / n, y + (4 if k % 2 else -4) + self.j(0.8)))
        self.add(f'<path d="{self.smooth(pts)}" fill="none" stroke="{color}" stroke-width="{sw}" '
                 f'stroke-linecap="round" pathLength="1" class="{cls}"/>')

    # ------------------------------------------------------------ icons (centered at cx, cy, size ~ s)
    def icon(self, kind, cx, cy, s=1.0, color=INK, accent=CLAY):
        k = s
        L = lambda x1, y1, x2, y2, c=color, w=2.3: self.rline(cx + x1 * k, cy + y1 * k, cx + x2 * k, cy + y2 * k, c, w, 1)
        if kind == "doc":
            self.rrect(cx - 16 * k, cy - 21 * k, 32 * k, 42 * k, "#fff", color, 2.3, 4)
            for i, wl in enumerate((20, 20, 13)):
                L(-9, -9 + i * 9, -9 + wl, -9 + i * 9, MUTE, 2)
            L(-9, 14, 4, 14, accent, 3)
        elif kind == "docs":
            self.rrect(cx - 8 * k, cy - 26 * k, 30 * k, 40 * k, "#fff", color, 2.2, 4)
            self.icon("doc", cx - 5 * k, cy + 4 * k, s, color, accent)
        elif kind == "book":
            self.stroke(self.smooth([(cx - 26 * k, cy - 14 * k), (cx - 12 * k, cy - 20 * k), (cx, cy - 13 * k)]), color)
            self.stroke(self.smooth([(cx, cy - 13 * k), (cx + 12 * k, cy - 20 * k), (cx + 26 * k, cy - 14 * k)]), color)
            self.stroke(self.smooth([(cx - 26 * k, cy + 14 * k), (cx - 12 * k, cy + 8 * k), (cx, cy + 15 * k)]), color)
            self.stroke(self.smooth([(cx, cy + 15 * k), (cx + 12 * k, cy + 8 * k), (cx + 26 * k, cy + 14 * k)]), color)
            L(-26, -14, -26, 14); L(26, -14, 26, 14); L(0, -13, 0, 15)
            for i in range(3):
                L(-20, -7 + i * 7, -6, -9 + i * 7, MUTE, 1.6)
                L(6, -9 + i * 7, 20, -7 + i * 7, accent if i == 2 else MUTE, 1.6)
        elif kind == "lens":
            self.rellipse(cx - 5 * k, cy - 5 * k, 15 * k, 15 * k, "#fff", color)
            self.stroke(self.ellipse_d(cx - 9 * k, cy - 9 * k, 5 * k, 5 * k, 0.5, 0.35, 8), accent, 2.4)
            L(6, 6, 20, 20, color, 5)
        elif kind == "clip":
            self.rrect(cx - 18 * k, cy - 20 * k, 36 * k, 44 * k, "#fff", color, 2.3, 5)
            self.rrect(cx - 8 * k, cy - 25 * k, 16 * k, 9 * k, OAT, color, 2, 3)
            for i in range(2):
                y = -5 + i * 14
                self.stroke(self.smooth([(cx - 11 * k, cy + y * k), (cx - 7 * k, cy + (y + 4) * k),
                                         (cx - 1 * k, cy + (y - 5) * k)]), OLIVE, 2.6)
                L(4, y, 12, y, MUTE, 2)
        elif kind == "shield":
            pts = [(0, -24), (18, -16), (16, 6), (0, 22), (-16, 6), (-18, -16)]
            self.add(f'<path d="{self.smooth([(cx + x * k, cy + y * k) for x, y in pts], True)}" fill="#fff"/>')
            self.stroke(self.smooth([(cx + x * k + self.j(), cy + y * k + self.j()) for x, y in pts], True), color)
            self.stroke(self.smooth([(cx - 8 * k, cy), (cx - 2 * k, cy + 7 * k), (cx + 9 * k, cy - 8 * k)]), accent, 3)
        elif kind == "person":
            self.rellipse(cx, cy - 12 * k, 9 * k, 9 * k, "#fff", color)
            self.add(f'<path d="M{cx - 20 * k} {cy + 22 * k}Q{cx} {cy - 8 * k} {cx + 20 * k} {cy + 22 * k}Z" '
                     f'fill="{accent}" opacity=".35"/>')
            self.stroke(self.smooth([(cx - 20 * k, cy + 22 * k), (cx - 12 * k, cy + 4 * k), (cx, cy + 1 * k),
                                     (cx + 12 * k, cy + 4 * k), (cx + 20 * k, cy + 22 * k)]), color)
        elif kind == "mail":
            self.rrect(cx - 24 * k, cy - 16 * k, 48 * k, 32 * k, "#fff", color, 2.3, 4)
            self.stroke(self.smooth([(cx - 22 * k, cy - 13 * k), (cx, cy + 3 * k), (cx + 22 * k, cy - 13 * k)]), color)
            self.add(f'<rect x="{cx + 10 * k}" y="{cy + 4 * k}" width="{9 * k}" height="{7 * k}" fill="{accent}"/>')
        elif kind == "browser":
            self.rrect(cx - 26 * k, cy - 19 * k, 52 * k, 38 * k, "#fff", color, 2.3, 5)
            L(-26, -9, 26, -9)
            for i in range(3):
                self.add(f'<circle cx="{cx + (-20 + i * 6) * k}" cy="{cy - 14 * k}" r="{1.8 * k}" fill="{INK}"/>')
            L(-18, 0, 8, 0, MUTE, 2); L(-18, 8, 16, 8, accent, 2.6)
        elif kind == "terminal":
            self.rrect(cx - 26 * k, cy - 19 * k, 52 * k, 38 * k, INK, color, 2.3, 5)
            self.stroke(self.smooth([(cx - 16 * k, cy - 8 * k), (cx - 9 * k, cy - 2 * k), (cx - 16 * k, cy + 4 * k)]),
                        "#fff", 2.4)
            L(-5, 6, 8, 6, accent, 3)
        elif kind == "db":
            self.add(f'<rect x="{cx - 22 * k}" y="{cy - 16 * k}" width="{44 * k}" height="{32 * k}" fill="#fff"/>')
            self.rellipse(cx, cy - 16 * k, 22 * k, 7 * k, "#fff", color)
            L(-22, -16, -22, 16); L(22, -16, 22, 16)
            self.stroke(self.smooth([(cx - 22 * k, cy + 16 * k), (cx, cy + 23 * k), (cx + 22 * k, cy + 16 * k)]), color)
            self.stroke(self.smooth([(cx - 22 * k, cy), (cx, cy + 7 * k), (cx + 22 * k, cy)]), accent, 2)
        elif kind == "graph":
            nodes = [(-16, -12), (14, -16), (18, 12), (-12, 16), (2, 0)]
            for a, b in [(0, 4), (1, 4), (2, 4), (3, 4), (0, 1), (2, 3)]:
                L(*nodes[a], *nodes[b], MUTE, 1.8)
            for i, (x, y) in enumerate(nodes):
                self.rellipse(cx + x * k, cy + y * k, 6 * k, 6 * k, accent if i == 4 else "#fff", color, 2)
        elif kind == "cloud":
            pts = [(-26, 10), (-28, -2), (-16, -10), (-8, -20), (8, -20), (16, -10), (28, -6), (30, 8), (18, 14),
                   (-14, 14)]
            self.add(f'<path d="{self.smooth([(cx + x * k, cy + y * k) for x, y in pts], True)}" fill="#fff"/>')
            self.stroke(self.smooth([(cx + x * k + self.j(), cy + y * k + self.j()) for x, y in pts], True), color)
            self.sparkle(cx + 2 * k, cy - 2 * k, 7 * k, accent)
        elif kind == "puzzle":
            d = (f"M{cx - 18 * k} {cy - 18 * k}h{12 * k}q{0} {-10 * k} {6 * k} {-10 * k}q{6 * k} 0 {6 * k} {10 * k}"
                 f"h{12 * k}v{12 * k}q{10 * k} 0 {10 * k} {6 * k}q0 {6 * k} {-10 * k} {6 * k}v{12 * k}h{-36 * k}z")
            self.add(f'<path d="{d}" fill="{accent}" opacity=".35"/>')
            self.stroke(d, color)
        elif kind == "crown":
            d = (f"M{cx - 20 * k} {cy + 12 * k}L{cx - 22 * k} {cy - 12 * k}L{cx - 8 * k} {cy}L{cx} {cy - 18 * k}"
                 f"L{cx + 8 * k} {cy}L{cx + 22 * k} {cy - 12 * k}L{cx + 20 * k} {cy + 12 * k}Z")
            self.add(f'<path d="{d}" fill="{accent}" opacity=".4"/>')
            self.stroke(d, color)
        elif kind == "scroll":
            self.rrect(cx - 18 * k, cy - 20 * k, 36 * k, 40 * k, "#fff", color, 2.3, 4)
            for i in range(4):
                L(-10, -10 + i * 7, 10 - (i % 2) * 6, -10 + i * 7, accent if i == 3 else MUTE, 1.8)
            self.rellipse(cx, cy - 20 * k, 20 * k, 4 * k, OAT, color, 2)
            self.rellipse(cx, cy + 20 * k, 20 * k, 4 * k, OAT, color, 2)
        elif kind == "house":
            pts = [(-30, -4), (0, -30), (30, -4), (30, 28), (-30, 28)]
            self.add(f'<path d="{self.smooth([(cx + x * k, cy + y * k) for x, y in pts], True)}" fill="#fff"/>')
            for a in range(5):
                L(*pts[a], *pts[(a + 1) % 5])
            self.rrect(cx - 8 * k, cy + 8 * k, 16 * k, 20 * k, accent, color, 2, 3)
            self.rrect(cx + 13 * k, cy + 1 * k, 10 * k, 10 * k, "#fff", color, 1.8, 2)
        elif kind == "badge":
            self.rrect(cx - 22 * k, cy - 16 * k, 44 * k, 32 * k, "#fff", color, 2.3, 5)
            self.rellipse(cx - 10 * k, cy - 2 * k, 6 * k, 6 * k, accent, color, 2)
            L(2, -6, 16, -6, MUTE, 2); L(2, 2, 12, 2, MUTE, 2); L(-16, 9, 16, 9, MUTE, 2)
        elif kind == "vault":
            self.rrect(cx - 24 * k, cy - 20 * k, 48 * k, 40 * k, "#fff", color, 2.3, 6)
            self.rellipse(cx, cy, 10 * k, 10 * k, accent, color, 2.2)
            L(0, -10, 0, 10, color, 1.8); L(-10, 0, 10, 0, color, 1.8)
        elif kind == "clock":
            self.rellipse(cx, cy, 16 * k, 16 * k, "#fff", color)
            self.add(f'<line x1="{cx}" y1="{cy}" x2="{cx}" y2="{cy - 11 * k}" stroke="{accent}" stroke-width="3" '
                     f'stroke-linecap="round" class="spin"/>')
            L(0, 0, 7, 4, color, 2.4)

    # ------------------------------------------------------------ output
    def svg(self):
        head = (f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {self.w} {self.h}" width="{self.w}" '
                f'height="{self.h}" role="img" aria-labelledby="t d">'
                f'<title id="t">{self.title}</title><desc id="d">{self.desc}</desc>'
                f'<style>{font_css()}{BASE_CSS}{self.css}</style>'
                f'<rect width="{self.w}" height="{self.h}" fill="{BG}" rx="18"/>')
        return head + "\n".join(self.items) + "</svg>"


def node(s, x, y, w, h, fill, icon, title, sub=None, icon_color=CLAY, cls="", title_size=24):
    s.rrect(x, y, w, h, fill, cls=cls)
    s.icon(icon, x + 42, y + h / 2, 0.82, accent=icon_color)
    tx = x + 80
    if sub:
        s.text(tx, y + h / 2 - 3, title, title_size, True, anchor="start")
        s.text(tx, y + h / 2 + 22, sub, 17, muted=True, anchor="start")
    else:
        s.text(tx, y + h / 2 + 8, title, title_size, True, anchor="start")


# ================================================================ banner
def banner():
    s = Svg(1280, 400, 11, "EnrollCheck",
            "Hand-drawn banner: a stack of documents under a bobbing magnifying glass, with tags Missing, Expired "
            "and Verified. Document packet review you can check.")
    s.text(70, 150, "EnrollCheck", 92, True, anchor="start")
    s.squiggle(76, 176, 420)
    s.text(72, 236, "document packet review you can check", 32, anchor="start")
    s.text(72, 280, "every finding cited & verified · every outbound step approved by a person", 21, muted=True,
           anchor="start")
    s.text(72, 312, "domain knowledge lives in plugins · each organization sees only its own data", 21, muted=True,
           anchor="start")
    # desk doodle
    s.rline(700, 352, 1230, 350, FAINT, 2.2)
    # paper stack
    s.add('<g transform="rotate(-6 860 220)">')
    s.rrect(800, 100, 150, 200, "#fff", r=8)
    s.add("</g>")
    s.add('<g transform="rotate(3 850 230)">')
    s.rrect(790, 118, 150, 205, "#fff", r=8)
    for i, wl in enumerate((96, 110, 80, 100, 60)):
        s.rline(812, 160 + i * 24, 812 + wl, 160 + i * 24, MUTE if i != 4 else CLAY, 2.4 if i != 4 else 3.4, 1)
    s.add("</g>")
    # magnifier
    s.add('<g class="bob">')
    s.rellipse(930, 200, 52, 52, "#ffffffcc", INK, 3.2)
    s.stroke(s.ellipse_d(915, 185, 22, 22, 0.6, 0.3, 8), CLAY, 3)
    s.rline(968, 238, 1010, 282, INK, 9, 1)
    s.add("</g>")
    # tags
    tags = [(1070, 108, "missing", CLAY, CLAY_L, "wiggle", -4), (1092, 178, "expired", KRAFT, KRAFT_L, "", 3),
            (1062, 250, "verified ✓", OLIVE, OLIVE_L, "wiggle", -2)]
    for x, y, label, c, l, cls, rot in tags:
        s.add(f'<g class="{cls}" style="animation-delay:{(y % 7) / 4}s"><g transform="rotate({rot} {x + 60} {y})">')
        s.rrect(x, y - 24, 128, 46, l, c, 2.6, 22)
        s.text(x + 64, y + 8, label, 24, True, color=INK)
        s.add("</g></g>")
    for (x, y, sz, c, d) in [(1010, 70, 12, CLAY, 0), (1215, 200, 9, KRAFT, .8), (745, 90, 10, OLIVE, 1.4),
                             (1200, 330, 8, CLAY, 2), (620, 80, 8, SKY, 1.1), (560, 360, 7, FIG, .4)]:
        s.sparkle(x, y, sz, c, d)
    return s.svg()


# ================================================================ review pipeline
STATIONS = [
    ("packet", "docs", OAT, "upload docs + form"),
    ("retrieve", "book", SKY_L, "regs + your policies"),
    ("review", "lens", KRAFT_L, "LLM tool loop"),
    ("pre-check", "clip", OLIVE_L, "every quote & citation"),
    ("judge", "shield", FIG_L, "a second model verifies"),
    ("approve", "person", CLAY_L, "a person signs off"),
    ("outbox", "mail", OLIVE_L, "drafts land, never sent"),
]


def pipeline():
    s = Svg(1280, 470, 21, "EnrollCheck review pipeline",
            "Seven hand-drawn stations: packet, retrieve, review, pre-check, judge, approve, outbox. A dot travels "
            "through them. Rejected findings loop from judge back to review, at most two rounds. A person approves "
            "every outbound action, and every step drops into an append-only trajectory.")
    n = len(STATIONS)
    xs = [104 + k * 178 for k in range(n)]
    ys = [215 + (18 if k % 2 else -12) for k in range(n)]
    path = s.smooth(list(zip(xs, ys)))
    s.stroke(path, FAINT, 3, cls="march-slow")
    dur = 10.5
    for k, (label, icon, fill, cap) in enumerate(STATIONS):
        x, y = xs[k], ys[k]
        s.add(f'<ellipse cx="{x}" cy="{y}" rx="70" ry="70" fill="{CLAY}" class="glow" '
              f'style="animation-delay:{dur * k / (n - 1) - 0.4:.2f}s"/>')
        s.rellipse(x, y, 56, 56, fill, INK, 2.6)
        s.icon(icon, x, y, 1.15)
        s.text(x, y + 96, label, 26, True)
        s.text(x, y + 124, cap, 17, muted=True)
        s.text(x - 46, y - 44, str(k + 1), 20, True, color=CLAY)
    s.css = (f".glow{{opacity:0;transform-box:fill-box;transform-origin:center;animation:glow {dur}s linear infinite}}"
             "@keyframes glow{0%{opacity:0;transform:scale(.8)}3%{opacity:.35;transform:scale(1)}"
             "9%{opacity:0;transform:scale(1.15)}100%{opacity:0}}")
    s.dot(path, CLAY, 9, dur)
    # revise loop judge -> review
    jx, rx = xs[4], xs[2]
    lp = [(jx - 10, ys[4] - 62), (jx - 60, 78), ((jx + rx) / 2, 58), (rx + 60, 78), (rx + 10, ys[2] - 62)]
    d = s.arrow(lp, FIG, 2.6, dashed=True)
    s.text((jx + rx) / 2, 44, "rejected? back to review (≤ 2 rounds)", 21, True, color=FIG)
    s.dot(s.smooth(lp), FIG, 6, 4.2, 1.5, ring=False)
    # human gate flag
    ax, ay = xs[5], ys[5]
    s.rline(ax + 52, ay - 52, ax + 52, ay - 112, INK, 2.4, 1)
    s.add(f'<g class="wiggle"><path d="M{ax + 52} {ay - 112}L{ax + 100} {ay - 100}L{ax + 52} {ay - 88}Z" '
          f'fill="{CLAY}" stroke="{INK}" stroke-width="2"/></g>')
    s.text(ax + 60, ay - 122, "human gate", 19, True, color=CLAY, anchor="start")
    # trajectory scroll
    sy = 400
    s.rrect(40, sy, 1200, 50, "#fff", INK, 2.4, 24)
    s.rellipse(46, sy + 25, 14, 25, OAT)
    s.rellipse(1234, sy + 25, 14, 25, OAT)
    s.text(640, sy + 33, "trajectory: every model call, tool step, verdict & approval, append-only", 22, True)
    for k in range(n):
        x = xs[k]
        b = -(k * 0.53)
        s.add(f'<circle cx="{x}" cy="{sy}" r="4" fill="{CLAY}" opacity="0"><animate attributeName="cy" '
              f'from="{ys[k] + 134}" to="{sy + 4}" dur="1.6s" begin="{b:.2f}s" repeatCount="indefinite"/>'
              f'<animate attributeName="opacity" values="0;1;1;0" dur="1.6s" begin="{b:.2f}s" '
              f'repeatCount="indefinite"/></circle>')
    return s.svg()


# ================================================================ architecture
def architecture():
    s = Svg(1280, 800, 31, "EnrollCheck architecture",
            "Hand-drawn actor diagram. The web app and CLI submit work through the web layer and the ReviewSupervisor, "
            "which spawns one SessionActor per packet. The session asks the Retriever, Reviewer and Judge, sends "
            "actions to the ApprovalActor and tells the TrajectoryLogger every step. Stores: Neo4j, the LLM client, "
            "PostgreSQL and the outbox. Dots move along the arrows.")
    # edges first (under nodes)
    E = []

    def edge(pts, color=INK, dashed=False, label=None, lx=None, ly=None, back=True, dur=3.0, begin=0.0,
             dcolor=CLAY, anchor="middle"):
        d = s.arrow(pts, color, 2.4, dashed)
        E.append((d, back, dur, begin, dcolor))
        if label:
            s.text(lx, ly, label, 18, muted=True, anchor=anchor)

    edge([(280, 126), (282, 160), (280, 196)], label="HTTP", lx=300, ly=168, anchor="start")
    edge([(1000, 126), (900, 170), (770, 214)], label="submit, eval", lx=930, ly=186, anchor="start", begin=1)
    edge([(452, 248), (488, 246), (516, 248)], label="submit", lx=484, ly=232, begin=.5)
    edge([(858, 266), (810, 268), (766, 266)], label="plugins", lx=812, ly=292, back=False, dcolor=OLIVE, dur=2.4)
    edge([(640, 296), (642, 330), (640, 360)], CLAY, label="spawn", lx=660, ly=336, anchor="start", back=False,
         dur=2.2, dcolor=CLAY)
    edge([(200, 296), (198, 336), (200, 372)], label="approve / reject", lx=214, ly=340, anchor="start", begin=1.4)
    edge([(470, 430), (430, 432), (394, 430)], label="actions", lx=432, ly=416, back=False, dur=2.6, dcolor=CLAY_L)
    edge([(812, 418), (858, 420), (898, 418)], MUTE, dashed=True, label="every step", lx=856, ly=404,
         back=False, dur=1.8, dcolor=KRAFT)
    for i, x in enumerate((430, 645, 875)):
        edge([(560 + i * 80, 482), ((560 + i * 80 + x) / 2, 512), (x, 546)], label=None, begin=i * 0.7,
             dcolor=[SKY, KRAFT, FIG][i], dur=3.4)
    # judge -> reviewer revise loop
    lp = [(800, 634), (776, 664), (742, 664), (724, 634)]
    s.arrow(lp, FIG, 2.4, dashed=True)
    s.text(762, 684, "≤ 2 rounds", 17, True, color=FIG)
    # stores edges
    for (x1, y1, x2, y2) in [(430, 632, 430, 694), (620, 632, 690, 694), (920, 632, 810, 694), (1050, 476, 1050, 694),
                             (240, 476, 240, 694)]:
        s.arrow([(x1, y1), ((x1 + x2) / 2 + 3, (y1 + y2) / 2), (x2, y2)], MUTE, 2)
    # nodes
    node(s, 140, 40, 290, 86, SKY_L, "browser", "Web app", "staff · admins", SKY)
    node(s, 860, 40, 290, 86, OAT, "terminal", "CLI", "ingest · review · eval")
    node(s, 90, 200, 362, 96, "#fff", "badge", "Web layer", "sign-in · REST · orgId from session", CLAY)
    node(s, 518, 200, 248, 96, KRAFT_L, "crown", "Supervisor", "cluster singleton", KRAFT)
    node(s, 860, 210, 290, 86, OLIVE_L, "puzzle", "Plugin registry", "ServiceLoader", OLIVE)
    s.add(f'<ellipse cx="641" cy="422" rx="182" ry="68" fill="{CLAY}" class="pulse"/>')
    node(s, 470, 364, 342, 116, CLAY_L, "docs", "SessionActor", "one per packet, stops itself", CLAY, title_size=28)
    node(s, 70, 382, 324, 94, FIG_L, "person", "ApprovalActor", "remind · escalate", FIG)
    node(s, 900, 382, 300, 94, "#fff", "scroll", "TrajectoryLogger", "append-only", KRAFT)
    node(s, 330, 546, 210, 86, SKY_L, "book", "Retriever", "vector + graph", SKY)
    node(s, 552, 546, 200, 86, KRAFT_L, "lens", "Reviewer", "LLM tool loop", KRAFT)
    node(s, 770, 546, 210, 86, FIG_L, "shield", "Judge", "pre-check + verdict", FIG)
    node(s, 330, 694, 200, 80, "#fff", "graph", "Neo4j", "knowledge", SKY)
    node(s, 640, 694, 210, 80, "#fff", "cloud", "LlmClient", "any provider", CLAY)
    node(s, 950, 694, 240, 80, "#fff", "db", "PostgreSQL", "data · audit", OLIVE)
    node(s, 120, 694, 200, 80, "#fff", "mail", "Outbox", "approved drafts", OLIVE)
    for i, (d, back, dur, begin, c) in enumerate(E):
        s.dot(d, c, 6, dur, begin, back=back, ring=False)
    s.sparkle(1225, 330, 9, CLAY, 0.3)
    s.sparkle(52, 150, 8, OLIVE, 1.2)
    return s.svg()


# ================================================================ isolation
def isolation():
    s = Svg(1280, 640, 41, "Organizations and isolation",
            "Two organizations, A and B. Their requests pass through the sign-in session, which supplies the orgId, "
            "and one org-scoped data layer, into separate stores. A request from B toward A's data is stopped. Both "
            "read the same shared regulations, which are stored once per plugin and are read-only.")
    # paths
    pa = [(250, 150), (390, 210), (470, 290)]
    pb = [(250, 470), (390, 400), (470, 330)]
    p2a = [(600, 300), (700, 300), (780, 300)]
    pa2 = [(910, 270), (950, 180), (988, 150)]
    pb2 = [(910, 330), (950, 420), (988, 470)]
    for pts, c in [(pa, CLAY), (pb, SKY), (p2a, INK)]:
        s.arrow(pts, c, 2.6)
    s.arrow(pa2, CLAY, 2.6)
    s.arrow(pb2, SKY, 2.6)
    # forbidden path B -> A
    fp = [(910, 300), (1000, 280), (1080, 296)]
    s.stroke(s.smooth(fp), FAINT, 2.2, cls="march")
    # houses
    for (x, y, label, c, l) in [(150, 140, "Organization A", CLAY, CLAY_L), (150, 470, "Organization B", SKY, SKY_L)]:
        s.rellipse(x, y + 4, 86, 70, l, l, 1)
        s.add('<g class="bob2">' if c == CLAY else '<g class="bob3">')
        s.icon("house", x, y, 1.5, accent=c)
        s.add("</g>")
        s.text(x, y + 92, label, 25, True)
    # session + layer
    s.add(f'<ellipse cx="535" cy="310" rx="98" ry="78" fill="{KRAFT}" class="pulse"/>')
    s.rrect(452, 252, 166, 116, "#fff", INK, 2.6, 20)
    s.icon("badge", 535, 296, 1.2, accent=KRAFT)
    s.text(535, 352, "session", 24, True)
    s.text(535, 410, "orgId comes from the", 18, muted=True)
    s.text(535, 432, "sign-in, never the request", 18, muted=True)
    s.rrect(782, 246, 128, 128, OAT, INK, 2.6, 18)
    for i in range(3):
        s.rline(802, 282 + i * 22, 890, 282 + i * 22, MUTE, 2, 1)
    s.text(846, 400, "one org-scoped", 19, True)
    s.text(846, 422, "data layer", 19, True)
    # vaults + wall
    for (x, y, title, c, l) in [(1110, 140, "A's data", CLAY, CLAY_L), (1110, 470, "B's data", SKY, SKY_L)]:
        s.rrect(x - 120, y - 74, 240, 160, l, INK, 2.6, 16)
        s.icon("vault", x, y - 26, 1.1, accent=c)
        s.text(x, y + 28, title, 24, True)
        s.text(x, y + 54, "packets · findings · audit", 16, muted=True)
        s.text(x, y + 74, "outbox · own policies", 16, muted=True)
    wy = 300
    s.add(f'<rect x="1040" y="{wy - 22}" width="200" height="44" fill="{OAT}"/>')
    for row in range(2):
        for b in range(5):
            bx = 1040 + b * 40 + (20 if row else 0)
            s.rrect(min(bx, 1200), wy - 22 + row * 22, 40 if bx < 1200 else 40, 22, None, INK, 1.6, 2)
    s.text(1140, wy + 48, "checked on every endpoint", 16, muted=True)
    # blocked marker
    s.add(f'<g class="blocked"><circle cx="1030" cy="285" r="17" fill="#fff" stroke="{CLAY}" stroke-width="3"/>'
          f'<path d="M1022 277L1038 293M1038 277L1022 293" stroke="{CLAY}" stroke-width="3.4" '
          f'stroke-linecap="round"/></g>')
    s.css = (".blocked{transform-box:fill-box;transform-origin:center;animation:blk 3s ease-in-out infinite}"
             "@keyframes blk{0%,40%{opacity:0;transform:scale(.4)}50%{opacity:1;transform:scale(1.2)}"
             "60%,85%{opacity:1;transform:scale(1)}100%{opacity:0}}")
    # shared regulations
    s.arrow([(846, 436), (830, 490), (806, 540)], OLIVE, 2.2, dashed=True)
    s.rrect(520, 520, 286, 96, OLIVE_L, INK, 2.4, 16)
    s.icon("book", 572, 568, 1.0, accent=OLIVE)
    s.text(612, 560, "shared regulations", 21, True, anchor="start")
    s.text(612, 586, "once per plugin · read-only", 16, muted=True, anchor="start")
    # moving dots
    full_a = s.smooth(pa + p2a + pa2)
    full_b = s.smooth(pb + p2a + pb2)
    s.dot(full_a, CLAY, 8, 5.0, 0)
    s.dot(full_b, SKY, 8, 5.0, 2.5)
    bump = s.smooth([(470, 330), (600, 300), (780, 300), (910, 300), (1000, 282), (1014, 284)])
    s.add(f'<circle r="7" fill="{SKY}" stroke="{INK}" stroke-width="1.6"><animateMotion dur="3s" '
          f'repeatCount="indefinite" path="{bump}" keyPoints="0;1;1" keyTimes="0;0.5;1" calcMode="linear"/>'
          f'<animate attributeName="opacity" values="1;1;0;0" keyTimes="0;0.5;0.6;1" dur="3s" '
          f'repeatCount="indefinite"/></circle>')
    s.text(1060, 266, "B → A? no.", 18, True, color=CLAY, anchor="start")
    s.sparkle(60, 300, 9, KRAFT, 0.4)
    s.sparkle(1230, 610, 8, OLIVE, 1.5)
    return s.svg()


# ================================================================ plugins
def plugins():
    s = Svg(1280, 520, 51, "Plugins plug into the core",
            "Hand-drawn puzzle pieces Domain A, Domain B and Your domain above the EnrollCheck core. Your domain "
            "slides down into its socket. Plugins attach through ServiceLoader and enrollcheck-plugin-api and "
            "bring requirements, rules, regulations and approval actions.")
    pieces = [(300, "domain A", SKY, SKY_L, "bob"), (640, "domain B", OLIVE, OLIVE_L, "bob2"),
              (980, "your domain", CLAY, "#fff", "plug")]
    s.css = (".plug{animation:plug 4.5s ease-in-out infinite}"
             "@keyframes plug{0%,20%{transform:translate(0,0)}45%,75%{transform:translate(0,72px)}"
             "100%{transform:translate(0,0)}}"
             ".spark{opacity:0;animation:spk 4.5s ease-in-out infinite}"
             "@keyframes spk{0%,44%{opacity:0}50%,70%{opacity:1}80%,100%{opacity:0}}")
    # core
    s.rrect(110, 330, 1060, 150, OAT, INK, 3, 26)
    for cx, *_ in pieces:
        s.rrect(cx - 90, 318, 180, 26, "#fff", INK, 2.4, 8)
    s.text(640, 410, "EnrollCheck core", 40, True)
    s.text(640, 448, "tenancy · sessions · retrieval · reviewer · judge · approvals · audit log · no domain words",
           19, muted=True)
    for cx, label, c, l, cls in pieces:
        s.add(f'<g class="{cls}">')
        dashed = label == "your domain"
        s.rrect(cx - 120, 60, 240, 200, l, c if dashed else INK, 2.8, 20, dashed=dashed)
        # tab that plugs in
        s.rrect(cx - 70, 250, 140, 40, l if not dashed else "#fff", c if dashed else INK, 2.6, 10, dashed=dashed)
        s.text(cx, 106, label, 30, True, color=c if dashed else INK)
        if dashed:
            for i, t in enumerate(["implement the plugin API,", "drop in the JAR,", "no core or UI change"]):
                s.text(cx, 150 + i * 30, t, 20, muted=True)
        else:
            for i, t in enumerate(["requirements.yaml", "review rules", "regulation corpus", "approval actions"]):
                s.text(cx, 146 + i * 27, t, 19, muted=True)
        s.add("</g>")
    s.add('<g class="spark">')
    s.sparkle(870, 318, 13, CLAY)
    s.sparkle(1090, 312, 10, KRAFT)
    s.sparkle(980, 300, 8, OLIVE)
    s.add("</g>")
    s.text(470, 284, "ServiceLoader +", 16, True, color=MUTE)
    s.text(470, 304, "plugin API", 16, True, color=MUTE)
    s.sparkle(60, 80, 9, KRAFT, .3)
    s.sparkle(1225, 70, 10, SKY, 1.1)
    return s.svg()


# ================================================================ action lifecycle
def lifecycle():
    s = Svg(1280, 420, 61, "Action lifecycle",
            "Hand-drawn state machine: proposed, pending approval, approved, executed. A person can reject. When "
            "reminders run out it escalates to the Org admin, who approves or rejects. A timer never approves.")
    st = {
        "proposed": (130, 210, OAT), "pending approval": (420, 210, KRAFT_L), "approved": (790, 210, OLIVE_L),
        "executed": (1110, 210, OLIVE_L), "escalated": (610, 66, FIG_L), "rejected": (610, 360, CLAY_L),
    }
    def pill(name):
        x, y, f = st[name]
        w = 26 + len(name) * 13
        s.rrect(x - w / 2, y - 30, w, 60, f, INK, 2.6, 20)
        s.text(x, y + 8, name, 25, True)
    main = [(196, 210), (250, 212), (298, 210)]
    e1 = s.arrow(main, INK, 2.6)
    e2 = s.arrow([(512, 210), (640, 206), (714, 210)], OLIVE, 2.8)
    s.text(612, 196, "a person approves", 18, True, color=OLIVE)
    s.text(612, 236, "(may edit the draft)", 16, muted=True)
    e3 = s.arrow([(866, 210), (960, 212), (1046, 210)], OLIVE, 2.8)
    s.text(956, 196, "to the outbox", 17, muted=True)
    s.arrow([(450, 244), (500, 330), (540, 356)], CLAY, 2.4)
    s.text(450, 326, "rejects", 17, muted=True, anchor="end")
    e4 = s.arrow([(450, 176), (500, 96), (540, 72)], FIG, 2.4, dashed=True)
    s.text(430, 110, "reminders run out", 17, muted=True, anchor="end")
    e5 = s.arrow([(680, 72), (740, 110), (775, 178)], FIG, 2.4)
    s.text(760, 100, "Org admin", 17, True, color=FIG, anchor="start")
    s.text(760, 122, "approves or rejects", 15, muted=True, anchor="start")
    for n in st:
        pill(n)
    s.icon("clock", 360, 152, 1.1, accent=FIG)
    # crossed-out note
    s.text(1000, 92, "timer → approved", 21, True, color=MUTE)
    s.rline(912, 86, 1090, 84, CLAY, 3.4, 1)
    s.text(1000, 124, "never happens", 19, True, color=CLAY)
    full = s.smooth([(196, 210), (330, 210), (512, 210), (714, 210), (866, 210), (1046, 210)])
    s.dot(full, OLIVE, 8, 4.5, 0)
    esc = s.smooth([(420, 180), (500, 96), (610, 66), (740, 110), (790, 180)])
    s.dot(esc, FIG, 7, 4.5, 2.2, ring=False)
    s.sparkle(1210, 330, 9, OLIVE, .5)
    s.sparkle(60, 70, 8, CLAY, 1.3)
    return s.svg()


# ================================================================ organizations and roles
def roles():
    s = Svg(1280, 500, 71, "Organizations and roles",
            "Hand-drawn org chart. The EnrollCheck platform, run by platform admins, holds many organizations. "
            "Each organization has Org admins and staff and enables the domains it needs.")
    # platform
    s.add(f'<ellipse cx="640" cy="78" rx="250" ry="58" fill="{KRAFT}" class="pulse"/>')
    s.rrect(430, 36, 420, 86, KRAFT_L, INK, 2.8, 22)
    s.icon("crown", 486, 78, 1.0, accent=KRAFT)
    s.text(530, 74, "EnrollCheck platform", 28, True, anchor="start")
    s.text(530, 102, "one installation, many organizations", 17, muted=True, anchor="start")
    s.add('<g class="bob">')
    s.icon("person", 1000, 70, 1.15, accent=KRAFT)
    s.add("</g>")
    s.text(1040, 62, "platform admin", 22, True, anchor="start")
    s.text(1040, 86, "creates organizations,", 16, muted=True, anchor="start")
    s.text(1040, 106, "installs plugins,", 16, muted=True, anchor="start")
    s.text(1040, 126, "ingests shared regulations", 16, muted=True, anchor="start")
    s.arrow([(870, 78), (920, 76), (962, 74)], MUTE, 2, head=False)
    # branches
    for x, c in [(330, CLAY), (950, SKY)]:
        d = s.arrow([(640, 124), ((640 + x) / 2, 150), (x, 186)], c, 2.6, dashed=True)
        s.dot(d, c, 6, 2.6, 0 if c == CLAY else 1.3, ring=False)
    orgs = [(90, "Organization A", CLAY, CLAY_L, ["domain A", "domain B"]),
            (710, "Organization B", SKY, SKY_L, ["domain B"])]
    for x, name, c, l, doms in orgs:
        s.rrect(x, 190, 480, 280, l, INK, 2.8, 22)
        s.icon("house", x + 46, 232, 0.75, accent=c)
        s.text(x + 82, 244, name, 26, True, anchor="start")
        people = [(x + 90, "Org admin", ["users · domains", "knowledge · settings", "model connection"], "bob2"),
                  (x + 260, "Staff", ["upload packets", "read findings", "approve drafts"], "bob3")]
        for px, role, lines, cls in people:
            s.add(f'<g class="{cls}">')
            s.icon("person", px, 302, 1.0, accent=c)
            if role == "Staff":
                s.icon("person", px + 40, 306, 0.85, accent=c)
            s.add("</g>")
            s.text(px + (20 if role == "Staff" else 0), 354, role, 21, True)
            for i, t in enumerate(lines):
                s.text(px + (20 if role == "Staff" else 0), 380 + i * 21, t, 16, muted=True)
        # enabled domains
        for i, dname in enumerate(doms):
            cy = 290 + i * 70
            s.add(f'<g class="wiggle" style="animation-delay:{i * .7}s">')
            s.rrect(x + 370, cy - 26, 92, 52, "#fff", c, 2.2, 12)
            s.icon("puzzle", x + 392, cy, 0.6, accent=c)
            s.text(x + 430, cy + 6, dname.split()[1], 20, True)
            s.add("</g>")
        s.text(x + 416, 452, "enabled domains", 15, muted=True)
    s.sparkle(60, 90, 9, CLAY, .2)
    s.sparkle(1225, 160, 8, OLIVE, 1.0)
    return s.svg()


# ================================================================ storage
def folder(s, cx, cy, label, c, l):
    d = (f"M{cx - 50} {cy - 26}h34l8 -10h20l8 10h30v62h-100z")
    s.add(f'<path d="{d}" fill="{l}"/>')
    s.stroke(d, INK, 2.4)
    s.rrect(cx - 30, cy - 46, 40, 34, "#fff", INK, 1.8, 4)
    s.rline(cx - 22, cy - 36, cx + 2, cy - 36, MUTE, 1.6, 1)
    s.rline(cx - 22, cy - 28, cx - 4, cy - 28, c, 2, 1)
    s.text(cx, cy + 62, label, 17, True)


def storage():
    s = Svg(1280, 680, 81, "Storage architecture",
            "Hand-drawn storage diagram. The app reaches three stores only through three doors: one org-scoped data "
            "layer to PostgreSQL, named parameterized queries to Neo4j, and the FileStore interface to file storage. "
            "PostgreSQL holds accounts, packets, findings, approvals and an insert-only audit log. Neo4j holds "
            "knowledge chunks with a vector index and the requirement graph. File storage holds uploads under a "
            "folder per organization. orgId partitions every store.")
    s.css = (".row{animation:row 3.6s ease-in-out infinite}"
             "@keyframes row{0%,15%{opacity:0;transform:translate(0,-10px)}35%,85%{opacity:1;transform:translate(0,0)}"
             "100%{opacity:0}}")
    # app bar
    s.rrect(60, 26, 1160, 64, OAT, INK, 2.8, 22)
    s.icon("browser", 112, 58, 0.7, accent=SKY)
    s.icon("terminal", 168, 58, 0.7)
    s.text(640, 68, "EnrollCheck: web layer · actors · CLI", 26, True)
    doors = [(230, "one org-scoped data layer", CLAY, CLAY_L), (640, "named, parameterized queries", SKY, SKY_L),
             (1050, "FileStore interface", OLIVE, OLIVE_L)]
    for i, (cx, label, c, l) in enumerate(doors):
        d = s.arrow([(cx, 92), (cx + 2, 106), (cx, 122)], INK, 2.4)
        s.rrect(cx - 150, 124, 300, 50, "#fff", c, 2.6, 18)
        s.text(cx, 156, label, 20, True)
        d2 = s.arrow([(cx, 176), (cx - 2, 200), (cx, 226)], c, 2.6, dashed=True)
        s.dot(s.smooth([(cx, 92), (cx, 124), (cx, 176), (cx, 228)]), c, 6.5, 2.4, i * 0.8, ring=False)
    # PostgreSQL
    x0, y0, w, h = 60, 230, 370, 350
    s.rrect(x0, y0, w, h, CLAY_L, INK, 2.8, 22)
    s.icon("db", x0 + 46, y0 + 42, 0.9, accent=CLAY)
    s.text(x0 + 86, y0 + 40, "PostgreSQL", 27, True, anchor="start")
    s.text(x0 + 86, y0 + 64, "the record of truth", 16, muted=True, anchor="start")
    rows = ["organizations · users · roles", "packets · findings · actions", "approvals · outbox · usage",
            "sign-in sessions", "model keys, encrypted"]
    for i, t in enumerate(rows):
        y = y0 + 110 + i * 32
        s.add(f'<circle cx="{x0 + 32}" cy="{y - 6}" r="4" fill="{CLAY}"/>')
        s.text(x0 + 46, y, t, 19, anchor="start")
    # audit ledger
    ay = y0 + 278
    s.rrect(x0 + 22, ay - 24, w - 44, 50, "#fff", INK, 2.2, 12)
    s.text(x0 + 40, ay + 8, "audit events: insert-only", 19, True, anchor="start")
    for k in range(3):
        s.rline(x0 + 268 + k * 20, ay + 10, x0 + 268 + k * 20, ay - 10, MUTE, 3, 1)
    s.add(f'<g class="row"><line x1="{x0 + 328}" y1="{ay + 10}" x2="{x0 + 328}" y2="{ay - 10}" stroke="{CLAY}" '
          f'stroke-width="4" stroke-linecap="round"/></g>')
    s.text(x0 + w / 2, y0 + h + 0 - 12, "Flyway, additive migrations", 15, muted=True)
    # Neo4j
    x0, w = 466, 348
    s.rrect(x0, y0, w, h, SKY_L, INK, 2.8, 22)
    s.icon("graph", x0 + 46, y0 + 42, 0.9, accent=SKY)
    s.text(x0 + 86, y0 + 40, "Neo4j 5", 27, True, anchor="start")
    s.text(x0 + 86, y0 + 64, "knowledge + graph", 16, muted=True, anchor="start")
    N = {"packet": (x0 + 80, y0 + 116), "document": (x0 + 268, y0 + 116), "requirement": (x0 + 90, y0 + 206),
         "rule": (x0 + 272, y0 + 206), "chunk": (x0 + 196, y0 + 262)}
    for a, b, lab in [("packet", "document", "contains"), ("packet", "requirement", "subject to"),
                      ("requirement", "rule", "checked by"), ("requirement", "chunk", "cites")]:
        (x1, y1), (x2, y2) = N[a], N[b]
        s.rline(x1, y1, x2, y2, MUTE, 2, 1)
        s.text((x1 + x2) / 2 + {"cites": 26, "subject to": -32}.get(lab, 0), (y1 + y2) / 2 + (18 if lab == "subject to" else -6), lab, 14, muted=True,
               anchor="end" if lab == "subject to" else "middle")
    s.add(f'<circle cx="{N["chunk"][0]}" cy="{N["chunk"][1]}" r="34" fill="{SKY}" class="pulse"/>')
    for name, (x, y) in N.items():
        fill = "#fff" if name != "chunk" else SKY
        s.rellipse(x, y, 20, 20, fill, INK, 2.2)
        s.text(x, y + 40, "knowledge chunk" if name == "chunk" else name, 16, True)
    path = s.smooth([N["packet"], N["requirement"], N["chunk"]])
    s.dot(path, CLAY, 6, 3.2, 0, back=True, ring=False)
    s.sparkle(N["chunk"][0], N["chunk"][1], 8, "#fff", 0)
    s.text(x0 + w / 2, y0 + h - 12, "vector index · packet nodes rebuild from PostgreSQL", 14, muted=True)
    # Files
    x0, w = 850, 370
    s.rrect(x0, y0, w, h, OLIVE_L, INK, 2.8, 22)
    s.icon("doc", x0 + 44, y0 + 42, 0.8, accent=OLIVE)
    s.text(x0 + 86, y0 + 40, "File storage", 27, True, anchor="start")
    s.text(x0 + 86, y0 + 64, "uploads · policy files", 16, muted=True, anchor="start")
    s.add('<g class="bob2">')
    folder(s, x0 + 105, y0 + 160, "data/org-A/", CLAY, CLAY_L)
    s.add("</g><g class=\"bob3\">")
    folder(s, x0 + 265, y0 + 160, "data/org-B/", SKY, SKY_L)
    s.add("</g>")
    for i, t in enumerate(["the database keeps paths,", "never file bytes", "local folder today; S3 later is",
                           "one new class + config"]):
        s.text(x0 + w / 2, y0 + 270 + i * 22, t, 17, muted=i >= 2, bold=i < 2)
    # ribbon
    s.rrect(60, 606, 1160, 50, "#fff", INK, 2.4, 24)
    s.rellipse(66, 631, 13, 25, OAT)
    s.rellipse(1214, 631, 13, 25, OAT)
    s.text(640, 638, "orgId on every organization-owned row, node and file path", 22, True)
    s.sparkle(1240, 140, 8, CLAY, .4)
    s.sparkle(36, 200, 7, SKY, 1.2)
    return s.svg()


if __name__ == "__main__":
    out = sys.argv[1] if len(sys.argv) > 1 else os.path.join(ROOT, "docs", "assets", "readme")
    os.makedirs(out, exist_ok=True)
    for name, fn in [("banner", banner), ("pipeline", pipeline), ("architecture", architecture),
                     ("isolation", isolation), ("plugins", plugins), ("lifecycle", lifecycle), ("roles", roles), ("storage", storage)]:
        p = os.path.join(out, name + ".svg")
        with open(p, "w") as f:
            f.write(fn())
        print(name, os.path.getsize(p))
