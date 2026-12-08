"""Soft pixel-art SVGs for the README. Colors are DESIGN.md tokens. Usage: python3 pixelart.py <out_dir>"""
import sys, os

C = {
    "K": "#1a1a1a", "M": "#5d5b54", "W": "#ffffff", "S": "#f6f5f4", "L": "#ebe8e4", "H": "#e5e3df",
    "V": "#f0eeec", "Y": "#fdf0b4", "D": "#858179",
    "r": "#a1261b", "R": "#fbe4e4", "o": "#793400", "O": "#ffe8d4", "g": "#1a6332", "G": "#dcf2e3",
    "p": "#553c9a", "P": "#eeeafa", "b": "#0b4f8a", "B": "#dcecfa", "c": "#5f4b00", "C": "#fdf3c8",
}
SANS = "Inter, ui-sans-serif, -apple-system, BlinkMacSystemFont, 'Segoe UI', Helvetica, Arial, sans-serif"

FONT = {
    "A": [".###.", "#...#", "#...#", "#####", "#...#", "#...#", "#...#"],
    "B": ["####.", "#...#", "#...#", "####.", "#...#", "#...#", "####."],
    "C": [".###.", "#...#", "#....", "#....", "#....", "#...#", ".###."],
    "D": ["####.", "#...#", "#...#", "#...#", "#...#", "#...#", "####."],
    "E": ["#####", "#....", "#....", "####.", "#....", "#....", "#####"],
    "F": ["#####", "#....", "#....", "####.", "#....", "#....", "#...."],
    "G": [".###.", "#...#", "#....", "#.###", "#...#", "#...#", ".####"],
    "H": ["#...#", "#...#", "#...#", "#####", "#...#", "#...#", "#...#"],
    "I": [".###.", "..#..", "..#..", "..#..", "..#..", "..#..", ".###."],
    "J": ["..###", "...#.", "...#.", "...#.", "#..#.", "#..#.", ".##.."],
    "K": ["#...#", "#..#.", "#.#..", "##...", "#.#..", "#..#.", "#...#"],
    "L": ["#....", "#....", "#....", "#....", "#....", "#....", "#####"],
    "M": ["#...#", "##.##", "#.#.#", "#.#.#", "#...#", "#...#", "#...#"],
    "N": ["#...#", "##..#", "#.#.#", "#..##", "#...#", "#...#", "#...#"],
    "O": [".###.", "#...#", "#...#", "#...#", "#...#", "#...#", ".###."],
    "P": ["####.", "#...#", "#...#", "####.", "#....", "#....", "#...."],
    "Q": [".###.", "#...#", "#...#", "#...#", "#.#.#", "#..#.", ".##.#"],
    "R": ["####.", "#...#", "#...#", "####.", "#.#..", "#..#.", "#...#"],
    "S": [".####", "#....", "#....", ".###.", "....#", "....#", "####."],
    "T": ["#####", "..#..", "..#..", "..#..", "..#..", "..#..", "..#.."],
    "U": ["#...#", "#...#", "#...#", "#...#", "#...#", "#...#", ".###."],
    "V": ["#...#", "#...#", "#...#", "#...#", "#...#", ".#.#.", "..#.."],
    "W": ["#...#", "#...#", "#...#", "#.#.#", "#.#.#", "##.##", "#...#"],
    "X": ["#...#", "#...#", ".#.#.", "..#..", ".#.#.", "#...#", "#...#"],
    "Y": ["#...#", "#...#", ".#.#.", "..#..", "..#..", "..#..", "..#.."],
    "Z": ["#####", "....#", "...#.", "..#..", ".#...", "#....", "#####"],
    "1": ["..#..", ".##..", "..#..", "..#..", "..#..", "..#..", ".###."],
    "2": [".###.", "#...#", "....#", "...#.", "..#..", ".#...", "#####"],
    "-": [".....", ".....", ".....", ".###.", ".....", ".....", "....."],
    "·": [".....", ".....", ".....", "..#..", ".....", ".....", "....."],
    "≤": ["...#.", "..#..", ".#...", "..#..", "...#.", ".....", ".####"],
    "+": [".....", "..#..", "..#..", "#####", "..#..", "..#..", "....."],
    ",": [".....", ".....", ".....", ".....", ".....", "..#..", ".#..."],
    ":": [".....", "..#..", ".....", ".....", ".....", "..#..", "....."],
    " ": ["....."] * 7,
}

ICONS = {
    "packet": [
        "......KKKKKKKKK.",
        "......KLLLLLLLK.",
        "....KKKKKKKKKLK.",
        "....KSSSSSSSKLK.",
        "..KKKKKKKKKSKLK.",
        "..KWWWWWWWKSKLK.",
        "..KWMMMMMWKSKKK.",
        "..KWWWWWWWKSK...",
        "..KWMMMMMWKSK...",
        "..KWWWWWWWKKK...",
        "..KWMMMWWWK.....",
        "..KWWWWWWWK.....",
        "..KWAAAAAWK.....",
        "..KWWWWWWWK.....",
        "..KKKKKKKKK.....",
    ],
    "book": [
        "",
        "KKKKKKK..KKKKKKK",
        "KWWWWWWKKWWWWWWK",
        "KWMMMMWKKWMMMMWK",
        "KWWWWWWKKWWWWWWK",
        "KWMMMMWKKWMMMMWK",
        "KWWWWWWKKWWWWWWK",
        "KWMMMWWKKWMMMWWK",
        "KWWWWWWKKWWWWWWK",
        "KWMMMMWKKWAAAAWK",
        "KWWWWWWKKWWWWWWK",
        "KKKKKKKAAKKKKKKK",
        ".KAAAAAAAAAAAAK.",
        "..KKKKKKKKKKKK..",
    ],
    "lens": [
        "...KKKKK........",
        "..KWWWWWK.......",
        ".KWYYWWWWK......",
        "KWYWWWWWWWK.....",
        "KWYWWWWWWWK.....",
        "KWWWWWWWWWK.....",
        "KWWWWWWWWWK.....",
        "KWWWWWWWWWK.....",
        ".KWWWWWWWK......",
        "..KWWWWWKAK.....",
        "...KKKKKAAAK....",
        "........KAAAK...",
        ".........KAAAK..",
        "..........KAAAK.",
        "...........KAAK.",
        "............KK..",
    ],
    "clip": [
        ".....KKKKKK.....",
        "..KKKKLLLLKKKK..",
        "..KWWKKKKKKWWK..",
        "..KWWWWWWWWWWK..",
        "..KWWWWAWWWWWK..",
        "..KWAWAWMMMMWK..",
        "..KWWAWWWWWWWK..",
        "..KWWWWWWWWWWK..",
        "..KWWWWAWWWWWK..",
        "..KWAWAWMMMMWK..",
        "..KWWAWWWWWWWK..",
        "..KWWWWWWWWWWK..",
        "..KWWWWWWWWWWK..",
        "..KKKKKKKKKKKK..",
    ],
    "shield": [
        ".......KK.......",
        ".....KKWWKK.....",
        "...KKWWWWWWKK...",
        ".KKWWWWWWWWWWKK.",
        ".KWWWWWWWWWWWWK.",
        ".KWWWWWWWWWWAWK.",
        ".KWWWWWWWWWAAWK.",
        ".KWWAWWWWWAAWWK.",
        ".KWWAAWWWAAWWWK.",
        "..KWWAAWAAWWWK..",
        "..KWWWAAAWWWWK..",
        "...KWWWAWWWWK...",
        "....KWWWWWWK....",
        ".....KKWWKK.....",
        ".......KK.......",
    ],
    "person": [
        "",
        "......KKKK......",
        ".....KWWWWK.....",
        "....KWWWWWWK....",
        "....KWWWWWWK....",
        "....KWWWWWWK....",
        ".....KWWWWK.....",
        "......KKKK......",
        "....KKKKKKKK....",
        "..KKAAAAAAAAKK..",
        ".KAAAAAAAAAAAAK.",
        ".KAAAAAAAAAAAAK.",
        ".KAAAAAAAAAAAAK.",
        ".KKKKKKKKKKKKKK.",
    ],
    "mail": [
        "",
        "",
        "KKKKKKKKKKKKKKKK",
        "KKWWWWWWWWWWWWKK",
        "KWKWWWWWWWWWWKWK",
        "KWWKWWWWWWWWKWWK",
        "KWWWKWWWWWWKWWWK",
        "KWWWWKKWWKKWWWWK",
        "KWWWWWWKKWWWWWWK",
        "KWWWWWWWWWWWWWWK",
        "KWWWWWWWWWWAAAWK",
        "KWWWWWWWWWWAAAWK",
        "KKKKKKKKKKKKKKKK",
    ],
    "heart": [
        ".KK.KK.",
        "KYYKYYK",
        "KYYYYYK",
        ".KYYYK.",
        "..KYK..",
        "...K...",
    ],
    "spark": [
        "..A..",
        "..A..",
        "AAAAA",
        "..A..",
        "..A..",
    ],
    "dot": ["A"],
}


class Canvas:
    def __init__(self, w, h, unit, bg="S"):
        self.w, self.h, self.u = w, h, unit
        self.cells = [[C[bg]] * w for _ in range(h)]
        self.extra = []  # raw svg (sans text)

    def px(self, x, y, color):
        if 0 <= x < self.w and 0 <= y < self.h and color:
            self.cells[y][x] = C.get(color, color)

    def rect(self, x, y, w, h, color):
        for j in range(y, y + h):
            for i in range(x, x + w):
                self.px(i, j, color)

    def box(self, x, y, w, h, fill, stroke, t=1, notch=True):
        self.rect(x, y, w, h, stroke)
        self.rect(x + t, y + t, w - 2 * t, h - 2 * t, fill)
        if notch:  # cut corners for the pixel look
            bg = None
            for (cx, cy) in [(x, y), (x + w - t, y), (x, y + h - t), (x + w - t, y + h - t)]:
                self.rect(cx, cy, t, t, self._bg)
            for (cx, cy) in [(x + t, y + t), (x + w - 2 * t, y + t), (x + t, y + h - 2 * t), (x + w - 2 * t, y + h - 2 * t)]:
                self.rect(cx, cy, t, t, stroke)

    def dashed_box(self, x, y, w, h, fill, stroke, dash=3):
        self.rect(x, y, w, h, fill)
        for i in range(x, x + w):
            if (i - x) // dash % 2 == 0:
                self.px(i, y, stroke); self.px(i, y + h - 1, stroke)
        for j in range(y, y + h):
            if (j - y) // dash % 2 == 0:
                self.px(x, j, stroke); self.px(x + w - 1, j, stroke)

    def bitmap(self, x, y, name, scale=1, accent="M"):
        for j, row in enumerate(ICONS[name]):
            for i, ch in enumerate(row):
                if ch == ".":
                    continue
                self.rect(x + i * scale, y + j * scale, scale, scale, accent if ch == "A" else ch)

    def text(self, x, y, s, color, scale=1):
        cx = x
        for ch in s:
            g = FONT[ch]
            for j, row in enumerate(g):
                for i, b in enumerate(row):
                    if b == "#":
                        self.rect(cx + i * scale, y + j * scale, scale, scale, color)
            cx += 6 * scale
        return cx

    @staticmethod
    def text_w(s, scale=1):
        return (6 * len(s) - 1) * scale

    def text_c(self, cx, y, s, color, scale=1):
        self.text(cx - self.text_w(s, scale) // 2, y, s, color, scale)

    def sans(self, x, y, s, size, color="M", weight=400, anchor="start"):
        """x, y in px (baseline)."""
        esc = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        self.extra.append(
            f'<text x="{x}" y="{y}" font-family="{SANS}" font-size="{size}" font-weight="{weight}" '
            f'fill="{C.get(color, color)}" text-anchor="{anchor}">{esc}</text>')

    def svg(self, title, desc):
        u = self.u
        out = [f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {self.w*u} {self.h*u}" width="{self.w*u}" '
               f'height="{self.h*u}" role="img" aria-labelledby="t d" shape-rendering="crispEdges">',
               f'<title id="t">{title}</title><desc id="d">{desc}</desc>']
        by_color = {}
        for j, row in enumerate(self.cells):
            i = 0
            while i < self.w:
                col = row[i]
                k = i
                while k < self.w and row[k] == col:
                    k += 1
                by_color.setdefault(col, []).append((i, j, k - i))
                i = k
        bg = self.cells[0][0]
        out.append(f'<rect width="{self.w*u}" height="{self.h*u}" fill="{bg}"/>')
        for col, runs in by_color.items():
            if col == bg:
                continue
            d = "".join(f"M{x*u} {y*u}h{n*u}v{u}h-{n*u}z" for x, y, n in runs)
            out.append(f'<path fill="{col}" d="{d}"/>')
        out.extend(self.extra)
        out.append("</svg>")
        return "\n".join(out)


def make(w, h, u, bg="S"):
    c = Canvas(w, h, u, bg)
    c._bg = bg
    return c


def frame(c, color="D"):
    """Pixel window frame with notched corners."""
    w, h = c.w, c.h
    c.rect(2, 0, w - 4, 1, color); c.rect(2, h - 1, w - 4, 1, color)
    c.rect(0, 2, 1, h - 4, color); c.rect(w - 1, 2, 1, h - 4, color)
    for x, y in [(1, 1), (w - 2, 1), (1, h - 2), (w - 2, h - 2)]:
        c.px(x, y, color)
    for x, y in [(0, 0), (1, 0), (0, 1), (w - 1, 0), (w - 2, 0), (w - 1, 1),
                 (0, h - 1), (1, h - 1), (0, h - 2), (w - 1, h - 1), (w - 2, h - 1), (w - 1, h - 2)]:
        c.px(x, y, "W")


def chip(c, x, y, label, fg, bgc, icon=None):
    w = Canvas.text_w(label) + 8 + (7 if icon else 0)
    c.box(x, y, w, 13, bgc, fg)
    tx = x + 4
    if icon == "check":
        for (i, j) in [(4, 0), (3, 1), (0, 2), (2, 2), (1, 3)]:
            c.px(tx + i, y + 4 + j + 1, fg)
        tx += 7
    elif icon == "bang":
        c.rect(tx + 2, y + 3, 1, 5, fg); c.px(tx + 2, y + 9, fg)
        tx += 7
    elif icon == "clock":  # hourglass
        for j, row in enumerate(["#####", ".#.#.", "..#..", ".#.#.", "#####"]):
            for i, b in enumerate(row):
                if b == "#":
                    c.px(tx + i, y + 4 + j, fg)
        tx += 7
    c.text(tx, y + 3, label, fg)
    return w


# ---------------------------------------------------------------- banner
def banner():
    c = make(320, 100, 4)
    # soft desk
    c.rect(1, 80, 318, 19, "L")
    c.rect(1, 80, 318, 1, "H")
    for i in range(4, 316, 10):
        c.px(i, 86 + (i // 10) % 3 * 4, "H")
    # sparkles
    for (x, y, col) in [(160, 12, "Y"), (300, 70, "P"), (176, 64, "B"), (122, 86, "Y"), (292, 10, "G"), (24, 88, "P")]:
        c.bitmap(x, y, "spark", 1, col)
    for (x, y, col) in [(150, 30, "D"), (305, 40, "D"), (190, 16, "D"), (60, 90, "D"), (250, 92, "D"), (232, 6, "D")]:
        c.px(x, y, col)
    c.bitmap(166, 74, "heart", 1)
    # title with soft drop shadow
    c.text(17, 21, "ENROLLCHECK", "L", 2)
    c.text(16, 20, "ENROLLCHECK", "K", 2)
    c.rect(16, 38, 40, 1, "D")
    c.rect(57, 38, 2, 1, "D")
    c.sans(64, 190, "Document packet review you can check.", 26, "K", 600)
    c.sans(64, 224, "Every finding cited and verified. Every outbound step approved by a person.", 17, "M")
    c.sans(64, 248, "Domain knowledge lives in plugins. Each organization sees only its own data.", 17, "M")
    # scene: packet + lens + status chips
    c.bitmap(178, 26, "packet", 4, "Y")
    c.bitmap(214, 42, "lens", 2, "D")
    chip(c, 258, 18, "MISSING", "r", "R", "bang")
    chip(c, 252, 36, "EXPIRED", "o", "O", "clock")
    chip(c, 246, 54, "VERIFIED", "g", "G", "check")
    # little dotted leaders from chips to the paper
    frame(c)
    return c.svg("EnrollCheck",
                 "Pixel-art banner: a stack of documents under a magnifying glass, with status chips "
                 "Missing, Expired and Verified. Document packet review you can check.")


# ---------------------------------------------------------------- pipeline
STATIONS = [
    ("PACKET", "packet", "S", "D", "M", ["Staff upload the", "documents + form"]),
    ("RETRIEVE", "book", "B", "b", "b", ["Shared regulations", "+ your own policies"]),
    ("REVIEW", "lens", "C", "c", "c", ["Claude tool loop", "rules run as tools"]),
    ("PRE-CHECK", "clip", "V", "D", "g", ["Code checks every", "quote and citation"]),
    ("JUDGE", "shield", "P", "p", "p", ["A second model", "verifies each finding"]),
    ("APPROVE", "person", "O", "o", "O", ["A person approves,", "edits or rejects"]),
    ("OUTBOX", "mail", "G", "g", "g", ["Approved drafts land", "in the outbox"]),
]


def pipeline():
    c = make(640, 176, 2, "W")
    tw, gap, x0, ty = 70, 17, 18, 34
    centers = []
    for k, (label, icon, bgc, fg, acc, cap) in enumerate(STATIONS):
        x = x0 + k * (tw + gap)
        centers.append(x + tw // 2)
        c.box(x, ty, tw, tw, bgc, fg, t=2)
        c.bitmap(x + 11, ty + 11, icon, 3, acc)
        c.text_c(x + tw // 2, ty + tw + 8, label, "K")
        for i, line in enumerate(cap):
            c.sans((x + tw // 2) * 2, (ty + tw + 8 + 7) * 2 + 22 + i * 18, line, 13, "M", anchor="middle")
        c.box(x + 3, ty + 3, 9, 11, "W", fg)
        if k < len(STATIONS) - 1:
            ay = ty + tw // 2
            for ax in range(x + tw + 2, x + tw + gap - 4, 2):
                c.rect(ax, ay, 1, 1, "D")
            hx = x + tw + gap - 5
            for i in range(4):
                c.rect(hx + i, ay - 3 + i, 1, 7 - 2 * i, "M")
    # number badges: draw digits for all stations with a tiny digit font
    digits = {
        "3": ["####.", "....#", "....#", ".###.", "....#", "....#", "####."],
        "4": ["#...#", "#...#", "#...#", "#####", "....#", "....#", "....#"],
        "5": ["#####", "#....", "####.", "....#", "....#", "#...#", ".###."],
        "6": [".###.", "#....", "#....", "####.", "#...#", "#...#", ".###."],
        "7": ["#####", "....#", "...#.", "..#..", ".#...", ".#...", ".#..."],
    }
    FONT.update(digits)
    for k, (_, _, _, fg, _, _) in enumerate(STATIONS):
        x = x0 + k * (tw + gap)
        c.rect(x + 5, ty + 5, 5, 7, "W")
        c.text(x + 5, ty + 5, str(k + 1), fg)
    # revise loop: Judge -> Review, drawn above the tiles
    jx, rx, ly = centers[4], centers[2], 14
    col = "p"
    c.rect(jx, ly, 1, ty - ly - 1, col)
    c.rect(rx, ly, jx - rx + 1, 1, col)
    c.rect(rx, ly, 1, ty - ly - 4, col)
    for i in range(4):
        c.rect(rx - 3 + i, ty - 6 + i, 7 - 2 * i, 1, col)
    lab = "REJECTED · ≤2 REVISE ROUNDS"
    lw = Canvas.text_w(lab)
    mid = (rx + jx) // 2
    c.rect(mid - lw // 2 - 4, ly - 5, lw + 8, 11, "W")
    c.text_c(mid, ly - 3, lab, col)
    # human gate marker over approve
    ax = centers[5]
    c.text_c(ax, ly - 3, "HUMAN GATE", "o")
    c.rect(ax, ly + 6, 1, ty - ly - 8, "o")
    # trajectory ribbon
    by = 150
    c.box(x0, by, 640 - 2 * x0, 16, "S", "D")
    lab2 = "TRAJECTORY: EVERY LLM CALL, TOOL STEP, VERDICT AND APPROVAL IS LOGGED, APPEND-ONLY"
    c.text_c(320, by + 5, lab2, "M")
    for cx in centers:
        for y in range(by - 8, by, 2):
            c.px(cx, y, "D")
    return c.svg("EnrollCheck review pipeline",
                 "Seven steps: packet, retrieve, review, pre-check, judge, approve, outbox. Rejected findings go back "
                 "from the judge to the reviewer for at most two rounds. A person approves every outbound action. "
                 "Every step is logged to an append-only trajectory.")


# ---------------------------------------------------------------- plugin cartridges
def plugins():
    c = make(640, 206, 2, "W")
    carts = [
        ("DOMAIN A", "B", "b", False),
        ("DOMAIN B", "G", "g", False),
        ("YOUR DOMAIN", "C", "c", True),
    ]
    cw, ch, gap = 150, 84, 38
    x0 = (640 - (3 * cw + 2 * gap)) // 2
    cy = 10
    slot_xs = []
    for k, (label, bgc, fg, dashed) in enumerate(carts):
        x = x0 + k * (cw + gap)
        slot_xs.append(x)
        if dashed:
            c.dashed_box(x, cy, cw, ch, "W", "D", 3)
        else:
            c.box(x, cy, cw, ch, bgc, "K", t=2)
            # grip ridges
            for i in range(5):
                c.rect(x + 12 + i * 6, cy + 5, 3, 1, fg)
                c.rect(x + cw - 42 + i * 6, cy + 5, 3, 1, fg)
            # pins
            for i in range(x + 14, x + cw - 14, 6):
                c.rect(i, cy + ch, 3, 4, "D")
        # sticker
        sx, sy, sw, sh = x + 10, cy + 12, cw - 20, ch - 22
        if dashed:
            c.dashed_box(sx, sy, sw, sh, "S", "D", 2)
        else:
            c.box(sx, sy, sw, sh, "W", fg)
        c.text_c(x + cw // 2, sy + 5, label, fg if not dashed else "M")
        lines = ["requirements.yaml", "review rules", "regulation corpus", "approval actions"] if not dashed else \
                ["Implement EnrollCheckPlugin,", "drop the JAR in.", "No core or UI change."]
        for i, line in enumerate(lines):
            c.sans((x + cw // 2) * 2, (sy + 17) * 2 + 16 + i * 17, line, 13, "M" if not dashed else "D", anchor="middle")
    # arrows down
    ay0, ay1 = cy + ch + 8, 128
    for x in slot_xs:
        mx = x + cw // 2
        for y in range(ay0, ay1 - 4, 2):
            c.px(mx, y, "D")
        for i in range(4):
            c.rect(mx - 3 + i, ay1 - 5 + i, 7 - 2 * i, 1, "M")
    lab = "SERVICELOADER · ENROLLCHECK-PLUGIN-API"
    c.rect(320 - Canvas.text_w(lab) // 2 - 4, 108, Canvas.text_w(lab) + 8, 11, "W")
    c.text_c(320, 110, lab, "M")
    # console
    bx, by, bw, bh = x0 - 10, 130, 3 * cw + 2 * gap + 20, 68
    c.box(bx, by, bw, bh, "S", "K", t=2)
    for x in slot_xs:
        c.rect(x + 10, by + 2, cw - 20, 6, "K")
        c.rect(x + 12, by + 2, cw - 24, 4, "M")
    c.text_c(320, by + 18, "ENROLLCHECK CORE", "K", 2)
    c.sans(640, (by + 18 + 14) * 2 + 26, "Tenancy · sign-in · sessions · retrieval · reviewer · judge · approvals · audit log",
           15, "M", anchor="middle")
    c.sans(640, (by + 18 + 14) * 2 + 50, "No domain vocabulary. One installed plugin serves every organization that enables it.",
           14, "D", anchor="middle")
    # status lights
    for i, col in enumerate(["g", "c", "p"]):
        c.rect(bx + 8 + i * 6, by + bh - 10, 3, 3, col)
    return c.svg("Plugins attach like cartridges",
                 "Three plugin cartridges, Domain A, Domain B and Your domain, plug into the EnrollCheck core through "
                 "ServiceLoader and enrollcheck-plugin-api. Each plugin brings requirements.yaml, review rules, a "
                 "regulation corpus and approval actions.")


if __name__ == "__main__":
    out = sys.argv[1]
    os.makedirs(out, exist_ok=True)
    for name, fn in [("banner.svg", banner), ("pipeline.svg", pipeline), ("plugins.svg", plugins)]:
        with open(os.path.join(out, name), "w") as f:
            f.write(fn())
        print(name, os.path.getsize(os.path.join(out, name)))
