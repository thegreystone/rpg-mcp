"""Prototype cartographer for the proposed `world_map` sheets (see docs/MAP_AUTHORING_FEEDBACK_0.3.1.md).

Input: a sheet specification in the proposed API form ({"sheet": {...}, "elements": [...]}).
Output: an SVG drawn in one built-in style, plus findings from a few checks.

What this prototype is for: testing that (1) small declarative payloads are enough, (2) one fixed style can
draw country, town and manor sheets, and (3) an edit changes the picture only locally.

Rules it follows from the guide:
- drawing order is fixed by kind; the sea is painted over the land layers (no clipping);
- only fills, strokes and stamps are used; no filters, gradients or clip paths;
- everything generated (roughening, stamps, houses) is a pure function of local geometry and a hash, never of
  a running random stream, so adding or changing one element cannot reshuffle the rest.
Where it falls short of the guide: text is live SVG <text> (the guide wants glyph outlines), and there is no
raster writer.
"""
import hashlib, json, math

REF_W, FR, INK = 1600, 28, '#2b2218'

def hh(*p):
    return int.from_bytes(hashlib.blake2b(repr(p).encode(), digest_size=8).digest(), 'big') / 2.0 ** 64
def f(v): return ('%.1f' % v).rstrip('0').rstrip('.')
def pd(pts, closed=False): return 'M' + ' L'.join(f(x) + ',' + f(y) for x, y in pts) + ('Z' if closed else '')
def dense(q, closed=False, k=6):
    n = len(q)
    if n < 3: return list(q)
    out = []
    def g(i): return q[i % n] if closed else q[max(0, min(n - 1, i))]
    for i in range(n if closed else n - 1):
        p0, p1, p2, p3 = g(i - 1), g(i), g(i + 1), g(i + 2)
        for s in range(k):
            u = s / k; u2 = u * u; u3 = u2 * u
            out.append(tuple(0.5 * (2 * p1[j] + (-p0[j] + p2[j]) * u + (2 * p0[j] - 5 * p1[j] + 4 * p2[j] - p3[j]) * u2 + (-p0[j] + 3 * p1[j] - 3 * p2[j] + p3[j]) * u3) for j in (0, 1)))
    if not closed: out.append(q[-1])
    return out
def rough(pts, closed, amp, levels=2, minlen=14):
    """Midpoint displacement keyed by the segment's own endpoints: zero at control points, stable under edits elsewhere."""
    for lv in range(levels):
        out = []; n = len(pts)
        for i in range(n if closed else n - 1):
            a = pts[i]; b = pts[(i + 1) % n]; out.append(a)
            d = math.hypot(b[0] - a[0], b[1] - a[1])
            if d > minlen and amp:
                k = (round(a[0]), round(a[1]), round(b[0]), round(b[1]), lv)
                o = (hh('r', k) * 2 - 1) * amp * d; t = .42 + .16 * hh('t', k)
                out.append((a[0] + (b[0] - a[0]) * t - (b[1] - a[1]) / d * o, a[1] + (b[1] - a[1]) * t + (b[0] - a[0]) / d * o))
        if not closed: out.append(pts[-1])
        pts = out
    return pts
def inside(p, poly):
    x, y = p; c = False; n = len(poly)
    for i in range(n):
        a = poly[i]; b = poly[(i + 1) % n]
        if (a[1] > y) != (b[1] > y) and x < (b[0] - a[0]) * (y - a[1]) / (b[1] - a[1]) + a[0]: c = not c
    return c
def dseg(p, a, b):
    vx, vy = b[0] - a[0], b[1] - a[1]; L = vx * vx + vy * vy
    u = 0 if L == 0 else max(0, min(1, ((p[0] - a[0]) * vx + (p[1] - a[1]) * vy) / L))
    return math.hypot(p[0] - a[0] - u * vx, p[1] - a[1] - u * vy)
def dline(p, pts, closed=False):
    m = min(dseg(p, a, b) for a, b in zip(pts, pts[1:]))
    return min(m, dseg(p, pts[-1], pts[0])) if closed else m
def cross(a, b, c, d):
    def o(p, q, r): return (q[0] - p[0]) * (r[1] - p[1]) - (q[1] - p[1]) * (r[0] - p[0])
    return o(a, b, c) * o(a, b, d) < 0 and o(c, d, a) * o(c, d, b) < 0
def centroid(pts): return (sum(p[0] for p in pts) / len(pts), sum(p[1] for p in pts) / len(pts))
def rect_poly(c, w, h, rot):
    cr, sr = math.cos(math.radians(rot)), math.sin(math.radians(rot))
    return [(c[0] + x * cr - y * sr, c[1] + x * sr + y * cr) for x, y in ((-w / 2, -h / 2), (w / 2, -h / 2), (w / 2, h / 2), (-w / 2, h / 2))]

SYMS = {
 'tree': '<path d="M0,-7 C4,-6 5,-1 2.6,1.2 L0.9,1.2 L0.9,4 L-0.9,4 L-0.9,1.2 L-2.6,1.2 C-5,-1 -4,-6 0,-7Z" fill="#4f9f68" stroke="#1d4a31" stroke-width="0.7"/>',
 'crown': '<circle r="4.6" fill="#4f9f68" stroke="#1d4a31" stroke-width="0.7"/><path d="M-1.6,-1.2 a2.4,2.4 0 0 1 3,-1" fill="none" stroke="#8cc79a" stroke-width="0.7"/>',
 'hill': '<path d="M-8,3 C-5,-5 3,-6 8,3" fill="#e6c96f" stroke="#3b3323" stroke-width="0.9"/><path d="M2.5,-2.6 l1.2,4 M4.6,-1.2 l1,3.2" stroke="#3b3323" stroke-width="0.5" fill="none"/>',
 'peak': '<path d="M-9,5 L-2,-9 L1,-4 L4,-8 L10,5Z" fill="#e9e6da" stroke="#2b2a22" stroke-width="0.9"/><path d="M-2,-9 L0,5 M4,-8 L5,5 M-4,-3 l-1.5,6 M6,-3 l1.5,6" stroke="#2b2a22" stroke-width="0.45" fill="none"/>',
 'reed': '<path d="M-4,2 h8 M-2,2 v-4 M0,2 v-5.5 M2,2 v-3.6" stroke="#3f6b4a" stroke-width="0.7" fill="none"/>',
 'tuft': '<path d="M-3,1 q1.5,-4 3,0 q1.5,-4 3,0" stroke="#5b4a2e" stroke-width="0.6" fill="none"/>',
 'grass': '<path d="M-2.4,1 q1.2,-3 2.4,0 q1.2,-3 2.4,0" stroke="#7d9a4a" stroke-width="0.55" fill="none"/>',
 'wave': '<path d="M-6,0 q3,-2.6 6,0 q3,2.6 6,0" stroke="#3f7f9c" stroke-width="0.7" fill="none" stroke-opacity=".7"/>',
 'dot': '<circle r="0.8" fill="#8a8466"/>',
 'p-city': '<path d="M-8,5 V-3 h3 v-4 h3 v4 h4 v-6 h3 v6 h3 V5Z" fill="#b5522a" stroke="#2b2218" stroke-width="1"/><path d="M-1,5 v-3.4 a1.6,1.6 0 0 1 3.2,0 V5" fill="#2b2218"/>',
 'p-town': '<path d="M-6,4 V-1 l3,-3.5 l3,3.5 h1 V-5 l2.5,-3 l2.5,3 V4Z" fill="#c9774a" stroke="#2b2218" stroke-width="0.9"/>',
 'p-manor': '<path d="M-7,5 V-2 h2 v-2 h2 v2 h2 V-7 h2 v-2 h2 v2 h2 V5Z" fill="#e2b44a" stroke="#2b2218" stroke-width="1.1"/><path d="M3,-9 v-5 l5,1.6 l-5,1.6" fill="#b5522a" stroke="#2b2218" stroke-width="0.6"/>',
 'p-village': '<path d="M-3.4,3 V-0.4 L0,-3.6 L3.4,-0.4 V3Z" fill="#c9774a" stroke="#2b2218" stroke-width="0.8"/>',
 'p-inn': '<path d="M-3.4,3 V-0.4 L0,-3.6 L3.4,-0.4 V3Z" fill="#f3ead0" stroke="#2b2218" stroke-width="0.8"/><path d="M3.4,-2 h3.4 v3" fill="none" stroke="#2b2218" stroke-width="0.7"/>',
 'p-stone': '<path d="M-1.6,3 L-1.2,-4 Q0,-5.4 1.2,-4 L1.6,3Z" fill="#cfc7b4" stroke="#2b2218" stroke-width="0.8"/>',
 'p-site': '<circle r="2.6" fill="#2b2218" stroke="#ffffff" stroke-width="1.1"/>',
 'tower': '<circle r="8.5" fill="#cfc7b4" stroke="#2b2218" stroke-width="1.6"/><circle r="4" fill="none" stroke="#2b2218" stroke-width="0.7"/>',
 'gate': '<rect x="-13" y="-9" width="26" height="18" fill="#b9b2a0" stroke="#2b2218" stroke-width="1.4"/><rect x="-4" y="-9" width="8" height="18" fill="#efe2b8"/>',
}
PLACE_SYM = {'CITY': ('p-city', 2), 'TOWN': ('p-town', 3), 'VILLAGE': ('p-village', 4), 'HAMLET': ('p-village', 5), 'MANOR': ('p-manor', 2), 'CASTLE': ('p-manor', 2),
             'INN': ('p-inn', 4), 'STONE': ('p-stone', 4), 'BARROW': ('p-stone', 4)}
PLACES = set(PLACE_SYM) | {'ABBEY', 'MILL', 'QUARRY', 'RUIN', 'LIGHTHOUSE', 'LANDMARK', 'FORD', 'BRIDGE', 'FERRY', 'PASS', 'GATE'}
CROSSINGS = {'FORD', 'BRIDGE', 'FERRY'}
AREA_STYLE = {  # fill, edge, stamp, spacing, roughen amplitude
 'FOREST': ('#3f8f5c', '#1d4a31', 'tree', 11, .12), 'MARSH': ('#a8d0a2', '#3f6b4a', 'reed', 26, .09), 'MOOR': (None, None, 'tuft', 30, .05),
 'HEATH': (None, None, 'tuft', 24, .05), 'HILLS': (None, None, 'hill', 21, .05), 'MOUNTAINS': (None, None, 'peak', 26, .05), 'SALT_FLAT': (None, None, 'dot', 8, .05),
 'ORCHARD': ('#b6d089', '#6f8a4a', 'crown', 22, 0), 'GREEN': ('#b9d08a', None, None, 0, 0), 'PRECINCT': ('#b9d08a', '#2b2218', 'crown', 34, 0), 'YARD': ('#dccfa6', None, None, 0, 0)}
ROOF = {'SLATE': '#8b8f93', 'TILE': '#b5583a', 'THATCH': '#c9a36b', 'LEAD': '#9aa3a8', 'SHINGLE': '#7b6a5a', 'STONE': '#a39a8c'}
ROOFS = ['#b5583a', '#c26a45', '#9c4a34', '#a85a3c', '#8b8f93', '#a39a8c', '#7b6a5a', '#c9a36b', '#93523a']
SURFACE = {'COBBLE': '#b9b6ab', 'PAVED': '#c4c1b6', 'GRAVEL': '#e2d6b4', 'EARTH': '#dccfa6', None: '#e2d6b4'}
DENS = {'HIGH': (.97, .9), 'MEDIUM': (.86, .6), 'LOW': (.55, .22)}
LABEL = {1: (16, 'b'), 2: (14, 'b'), 3: (12.5, ''), 4: (10.5, 'i'), 5: (10, 'i')}

class Atlas:
    def __init__(self, spec, audience='PLAYER', window=None):
        s = spec['sheet']; self.s = s; e = window or s['extent']; full = s['extent']
        self.Wd, self.Ed, self.Sd, self.Nd = e['west'], e['east'], e['south'], e['north']
        self.k = (REF_W - 2 * FR) / (full['east'] - full['west'])          # reference pixels per unit: fixed by the sheet, not the window
        self.zoom = (full['east'] - full['west']) / (self.Ed - self.Wd)
        self.fw, self.fn = full['west'], full['north']
        self.w = REF_W; self.h = round((full['north'] - full['south']) * self.k + 2 * FR)
        self.site = s.get('scale') in ('SETTLEMENT', 'SITE')
        self.el = [x for x in spec['elements'] if audience == 'GM' or x.get('visibility') != 'GM_ONLY']
        self.by = {x['key']: x for x in self.el}
        self.o = []; self.boxes = []; self.findings = []; self.houses = []; self.labels = []; self.dropped = []
    # ---- units to reference pixels
    def px(self, p): return (FR + (p[0] - self.fw) * self.k, FR + (self.fn - p[1]) * self.k)
    def pt(self, item): return tuple(self.by[item]['at']) if isinstance(item, str) else tuple(item)
    def line(self, e):
        if 'via' in e: u = [self.pt(i) for i in e['via']]
        elif 'passes' in e: u = [tuple(e['source'])] + [self.pt(i) for i in e['passes']] + [tuple(e['mouth'])]
        else: u = [tuple(p) for p in e['path']]
        return [self.px(p) for p in u]
    def area(self, e):
        if 'outline' in e: return [self.px(p) for p in e['outline']]
        b = e['blob']; c = b['center']; rx, ry = b['size'][0] / 2, b['size'][1] / 2; a = -math.radians(b.get('rotate', 0)); n = 12; out = []
        for i in range(n):
            t = 2 * math.pi * i / n; r = 1 + (hh('blob', e['key'], i) - .5) * .5
            x, y = math.cos(t) * rx * r, math.sin(t) * ry * r
            out.append(self.px((c[0] + x * math.cos(a) - y * math.sin(a), c[1] + x * math.sin(a) + y * math.cos(a))))
        return out
    def rects(self, e):
        out = []
        for r in e.get('parts') or [e['rect']]:
            c = self.px(r['center']); out.append(rect_poly(c, r['size'][0] * self.k, r['size'][1] * self.k, r.get('rotate', 0)))
        return out
    def kinds(self, *k): return [e for e in self.el if e['kind'] in k]
    def use(self, sym, p, scale=1, rot=0):
        if scale == 1 and not rot: return '<use href="#s-%s" x="%s" y="%s"/>' % (sym, f(p[0]), f(p[1]))
        t = 'translate(%s,%s)' % (f(p[0]), f(p[1])) + (' scale(%s)' % f(scale) if scale != 1 else '') + (' rotate(%s)' % f(rot) if rot else '')
        return '<use href="#s-%s" transform="%s"/>' % (sym, t)
    def lattice(self, poly, sp, tag, keep=1.0, jit=.34):
        """Stamps on a sheet-wide lattice with hashed jitter: a tree's position depends only on its cell, so editing an outline moves nothing else."""
        xs = [p[0] for p in poly]; ys = [p[1] for p in poly]; out = []
        for iy in range(int(min(ys) // (sp * .8)), int(max(ys) // (sp * .8)) + 1):
            for ix in range(int(min(xs) // sp) - 1, int(max(xs) // sp) + 1):
                if hh(tag, 'k', ix, iy) > keep: continue
                p = ((ix + (.5 if iy % 2 else 0) + (hh(tag, 'x', ix, iy) - .5) * 2 * jit) * sp, (iy + (hh(tag, 'y', ix, iy) - .5) * 2 * jit) * sp * .8)
                if inside(p, poly): out.append(p)
        return out
    # ---- land and sea
    def build_sea(self):
        L, R, T, B = FR, self.w - FR, FR, self.h - FR; wr, hr = R - L, B - T; P = 2 * (wr + hr)
        def snap(p):
            d = {'T': abs(p[1] - T), 'R': abs(p[0] - R), 'B': abs(p[1] - B), 'L': abs(p[0] - L)}; s = min(d, key=d.get)
            if s == 'T': return (p[0], T - 18), p[0] - L
            if s == 'R': return (R + 18, p[1]), wr + (p[1] - T)
            if s == 'B': return (p[0], B + 18), wr + hr + (R - p[0])
            return (L - 18, p[1]), 2 * wr + hr + (B - p[1])
        corners = [(wr, (R + 18, T - 18)), (wr + hr, (R + 18, B + 18)), (2 * wr + hr, (L - 18, B + 18)), (P, (L - 18, T - 18))]
        def cw(t0, t1):  # corners met going clockwise from t0 to t1
            span = (t1 - t0) % P
            return [c for d, c in sorted(((t - t0) % P, c) for t, c in corners) if d < span]
        self.sea = []; self.coasts = []
        for e in self.kinds('COAST'):
            c = dense(rough(self.line(e), False, e.get('roughen', 1) * .07))
            a, ta = snap(c[0]); b, tb = snap(c[-1]); land = self.px(self.pt(e['land_has']))
            A = [a] + c + [b] + cw(tb, ta); Bp = [a] + c + [b] + cw(ta, tb)[::-1]
            self.sea.append(Bp if inside(land, A) else A); self.coasts.append(c)
        self.islands = [dense(rough(self.area(e), True, e.get('roughen', 1) * .06), True) for e in self.kinds('ISLAND')]
    def is_sea(self, p): return any(inside(p, s) for s in self.sea) and not any(inside(p, i) for i in self.islands)
    # ---- labels
    def box_free(self, b): return all(b[2] < q[0] or b[0] > q[2] or b[3] < q[1] or b[1] > q[3] for q in self.boxes)
    def text(self, t, x, y, size, st='', anchor='start', fill=INK, rot=0, sp=0, key=''):
        self.labels.append('<text x="%s" y="%s" font-size="%s" text-anchor="%s" fill="%s"%s%s%s%s data-key="%s">%s</text>' % (
            f(x), f(y), size, anchor, fill, ' letter-spacing="%s"' % sp if sp else '', ' font-style="italic"' if 'i' in st else '', ' font-weight="600"' if 'b' in st else '',
            ' transform="rotate(%s %s %s)"' % (f(rot), f(x), f(y)) if rot else '', key, t.replace('&', '&amp;')))
    def point_label(self, e, p, r=8):
        lab = e.get('label', {})
        if lab.get('show') is False or not (e.get('short_name') or e.get('name')): return
        rank = e.get('rank') or PLACE_SYM.get(e['kind'], ('', 4))[1]; size, st = LABEL[rank]; t = lab.get('text') or e.get('short_name') or e['name']
        w = len(t) * size * .5; hgt = size
        if 'at' in lab:
            q = self.px(lab['at']); self.boxes.append((q[0] - w / 2, q[1] - hgt, q[0] + w / 2, q[1])); self.text(t, q[0], q[1], size, st, 'middle', key=e['key']); return
        cand = [(r, hgt * .35, 'start'), (r, -r * .6, 'start'), (0, -r - 3, 'middle'), (-r, -r * .6, 'end'), (-r, hgt * .35, 'end'), (-r, r + hgt * .5, 'end'), (0, r + hgt, 'middle'), (r, r + hgt * .5, 'start')]
        for i, (dx, dy, an) in enumerate(cand):
            x, y = p[0] + dx, p[1] + dy; x0 = x if an == 'start' else x - w if an == 'end' else x - w / 2; b = (x0 - 1, y - hgt, x0 + w + 1, y + 2)
            if self.box_free(b) or (i == 7 and rank <= 2):
                if not self.box_free(b): self.findings.append(('LABEL_OVERLAP', e['key']))
                self.boxes.append(b); self.text(t, x, y, size, st, an, key=e['key']); return
        self.dropped.append(e['key']); self.findings.append(('LABEL_DROPPED', e['key']))
    def area_label(self, e, poly, fill='#8e2f22'):
        if not e.get('name') or e.get('label', {}).get('show') is False: return
        lab = e.get('label', {}); c = self.px(lab['at']) if 'at' in lab else centroid(poly); size = lab.get('size', 14); t = e['name'].upper(); w = len(t) * (size * .56 + 4)
        self.boxes.append((c[0] - w / 2, c[1] - size, c[0] + w / 2, c[1] + 2)) if not lab.get('rotate') else None
        self.text(t, c[0], c[1], size, '', 'middle', fill, lab.get('rotate', 0), 4, e['key'])
    def line_label(self, e, pts, fill, size=12):
        if not e.get('name') or e.get('label', {}).get('show') is False: return
        n = len(pts); i = int(n * e.get('label', {}).get('along', .3)); a, b = pts[max(0, i - 2)], pts[min(n - 1, i + 2)]
        ang = math.degrees(math.atan2(b[1] - a[1], b[0] - a[0]))
        if ang > 90: ang -= 180
        if ang < -90: ang += 180
        self.text(e['name'], pts[i][0], pts[i][1] - 4, size, 'i', 'middle', fill, ang, 1.5, e['key'])
    # ---- generated town fabric: every lot is a pure function of (street key, slot, side); conflicts resolve locally
    def fabric(self, wall, streets, blocked_polys, hard_polys, river):
        cell = 18; grid = {}; acc = []; sg = {}; sc = 44
        for key, rank, pts, hw in streets:
            for a, b in zip(pts, pts[1:]):
                for ix in range(int(min(a[0], b[0]) // sc) - 1, int(max(a[0], b[0]) // sc) + 2):
                    for iy in range(int(min(a[1], b[1]) // sc) - 1, int(max(a[1], b[1]) // sc) + 2): sg.setdefault((ix, iy), []).append((a, b, hw, key))
        def near_street(p, r, own=None): return any(k != own and dseg(p, a, b) < hw + r for a, b, hw, k in sg.get((int(p[0] // sc), int(p[1] // sc)), ()))
        def free(p, r):
            gx, gy = int(p[0] // cell), int(p[1] // cell)
            return all(math.hypot(p[0] - q[0], p[1] - q[1]) > (r + q[2]) * .88 for ix in (gx - 1, gx, gx + 1) for iy in (gy - 1, gy, gy + 1) for q in grid.get((ix, iy), ()))
        def allowed(p, r, own=None, in_wall=True):
            if in_wall and (not inside(p, wall) or dline(p, wall, True) < r + 9): return False
            if not in_wall and (inside(p, wall) or dline(p, wall, True) < 14): return False
            if river and any(dline(p, rv) < rw / 2 + 10 for rv, rw in river): return False
            if any(inside(p, q) or dline(p, q, True) < r + 4 for q in blocked_polys): return False
            if any(inside(p, q) or dline(p, q, True) < r + 5 for q in hard_polys): return False
            return not near_street(p, r, own)
        def dens(p):
            for e, poly in self.districts:
                if inside(p, poly): return DENS[e.get('density', 'MEDIUM')]
            return DENS['MEDIUM']
        def add(i, p, w, d, ang):
            hsh = (p[0], p[1], max(w, d) / 2, w, d, ang, ROOFS[int(hh('c', i) * len(ROOFS))], i); grid.setdefault((int(p[0] // cell), int(p[1] // cell)), []).append(hsh); acc.append(hsh)
        pitch = 13
        def along(key, pts, hw, in_wall, keep, limit=None):
            s_acc = 0; slot = 0; nxt = pitch / 2
            for a, b in zip(pts, pts[1:]):
                L = math.hypot(b[0] - a[0], b[1] - a[1])
                if L < .01: continue
                ang = math.degrees(math.atan2(b[1] - a[1], b[0] - a[0])); nx, ny = -(b[1] - a[1]) / L, (b[0] - a[0]) / L
                while nxt <= s_acc + L and (limit is None or nxt < limit):
                    u = (nxt - s_acc) / L
                    for side in (1, -1):
                        i = (key, slot, side); w = pitch - 1 - 3 * hh('w', i); d = 7 + 4 * hh('d', i); off = hw + d / 2 + 1.2
                        p = (a[0] + (b[0] - a[0]) * u + nx * off * side, a[1] + (b[1] - a[1]) * u + ny * off * side); r = max(w, d) / 2
                        if hh('k', i) < (keep if keep is not None else dens(p)[0]) and allowed(p, r, key, in_wall) and free(p, r): add(i, p, w, d, ang + (hh('a', i) - .5) * 8)
                    slot += 1; nxt += pitch
                s_acc += L
        for key, rank, pts, hw in sorted(streets, key=lambda s: (s[1], s[0])): along(key, pts, hw, True, None)
        xs = [p[0] for p in wall]; ys = [p[1] for p in wall]; c = 15
        for iy in range(int(min(ys) // c), int(max(ys) // c) + 1):
            for ix in range(int(min(xs) // c), int(max(xs) // c) + 1):
                i = ('fill', ix, iy); p = ((ix + .5 + (hh('x', i) - .5) * .5) * c, (iy + .5 + (hh('y', i) - .5) * .5) * c)
                w = 7 + 6 * hh('w', i); d = 6 + 4 * hh('d', i); r = max(w, d) / 2
                if inside(p, wall) and hh('k', i) < dens(p)[1] and allowed(p, r + 3) and free(p, r): add(i, p, w, d, (90 if hh('o', i) < .5 else 0) + (hh('a', i) - .5) * 50)
        for key, pts in self.suburb_roads: along('sub:' + key, pts, 5, False, .6, 130)
        return acc
    # ---- render
    def render(self):
        o = self.o; s = self.s; self.build_sea()
        o.append('<svg xmlns="http://www.w3.org/2000/svg" viewBox="%s %s %s %s" font-family="Cormorant Garamond, Iowan Old Style, Palatino Linotype, Georgia, serif">' % self.viewbox())
        o.append('<title>%s</title><defs>%s</defs>' % (s.get('title', {}).get('text', '').replace('&', '&amp;'), ''.join('<g id="s-%s">%s</g>' % kv for kv in SYMS.items())))
        o.append('<rect width="%d" height="%d" fill="#d6e4a6"/>' % (self.w, self.h))
        polys = {}
        def area_fill(e, rough_closed=True):
            fill, edge, sym, sp, amp = AREA_STYLE[e['kind']]
            poly = dense(rough(self.area(e), True, amp * e.get('roughen', 1), 2, 10), True); polys[e['key']] = poly
            if fill: o.append('<path d="%s" fill="%s"%s/>' % (pd(poly, True), fill, ' stroke="%s" stroke-width="1"' % edge if edge else ''))
            return poly, sym, sp
        # cover and relief
        for e in self.kinds('FARMLAND'):
            poly = dense(self.area(e), True); polys[e['key']] = poly
            for p in self.lattice(poly, 84 if self.site else 15, 'farm', .72, .2):
                i = (round(p[0]), round(p[1])); w, h2 = (50 + 30 * hh('fw', i), 34 + 20 * hh('fh', i)) if self.site else (9 + 5 * hh('fw', i), 6 + 3 * hh('fh', i))
                q = rect_poly(p, w, h2, (hh('fr', i) - .5) * 50)
                o.append('<path d="%s" fill="%s" stroke="#6f7a3c" stroke-width="0.6"/>' % (pd(q, True), ['#d9cf7e', '#b7cf82', '#cfd98f', '#c2b56a', '#a9c777', '#dcd596'][int(hh('fc', i) * 6)]))
        stamped = []
        for kind in ('MOOR', 'HEATH', 'MARSH', 'SALT_FLAT', 'FOREST', 'ORCHARD', 'HILLS', 'MOUNTAINS'):
            for e in self.kinds(kind):
                poly, sym, sp = area_fill(e); stamped.append(poly)
                sp = sp * (1.9 if kind == 'FOREST' and e.get('density') == 'LOW' else 1)
                sym = 'crown' if self.site and kind == 'FOREST' else sym
                pts = [p for p in self.lattice(poly, sp, sym) if not self.is_sea(p)]
                o.append(''.join(self.use(sym, p) for p in sorted(pts, key=lambda p: p[1])))
        if not self.site:
            box = [(FR, FR), (self.w - FR, FR), (self.w - FR, self.h - FR), (FR, self.h - FR)]
            o.append(''.join(self.use('grass', p) for p in self.lattice(box, 30, 'open', .8) if not self.is_sea(p) and not any(inside(p, q) for q in stamped)))
        # sea over everything on land
        if self.sea:
            d = ' '.join(pd(q, True) for q in self.sea) + ' ' + ' '.join(pd(i, True) for i in self.islands)
            o.append('<path d="%s" fill="#86c3da" fill-rule="evenodd"/>' % d)
            for line, closed in [(c, False) for c in self.coasts] + [(i, True) for i in self.islands]:
                for wd, op in ((22, .2), (12, .28), (6, .4)): o.append('<path d="%s" fill="none" stroke="#e4f3f6" stroke-width="%s" stroke-opacity="%s" stroke-linejoin="round"/>' % (pd(line, closed), wd, op))
                o.append('<path d="%s" fill="none" stroke="#2b2a22" stroke-width="1.4" stroke-linejoin="round"/>' % pd(line, closed))
            box = [(FR, FR), (self.w - FR, FR), (self.w - FR, self.h - FR), (FR, self.h - FR)]
            o.append(''.join(self.use('wave', p) for p in self.lattice(box, 34, 'sea', .75) if self.is_sea(p)))
        # water lines
        self.rivers = []
        for e in self.kinds('RIVER', 'STREAM'):
            pts = dense(rough(self.line(e), False, .05 * e.get('roughen', 1), 1, 30)); wpx = e['width'] * self.k if 'width' in e else (2.8 if e['kind'] == 'RIVER' else 1.2)
            self.rivers.append((e, pts, wpx))
            if wpx > 8:
                o.append('<path d="%s" fill="none" stroke="#e4f3f6" stroke-width="%s" stroke-opacity=".5"/><path d="%s" fill="none" stroke="#2f6f8c" stroke-width="%s"/><path d="%s" fill="none" stroke="#7fc0d6" stroke-width="%s"/>' % (pd(pts), f(wpx + 18), pd(pts), f(wpx + 4), pd(pts), f(wpx)))
                o.append(''.join(self.use('wave', (p[0] + (hh('wx', j) - .5) * wpx * .6, p[1] + (hh('wy', j) - .5) * wpx * .6)) for j, p in enumerate(pts[2:-2:2])))
            else:
                n = len(pts)
                for j, wf in enumerate((.55, .8, 1.0)): o.append('<path d="%s" fill="none" stroke="#2f7fb0" stroke-width="%s" stroke-linecap="round"/>' % (pd(pts[j * n // 3:min(n, (j + 1) * n // 3 + 1)]), f(wpx * wf)))
            self.line_label(e, pts, '#1f5a78', 13 if e['kind'] == 'RIVER' else 10)
        for e in self.kinds('SEA_LANE'):
            o.append('<path d="%s" fill="none" stroke="#f4fbfd" stroke-width="1.3" stroke-dasharray="1.5 5" stroke-linecap="round"/>' % pd(dense(self.line(e))))
        # ways: split into legs between places, draw each distinct leg once
        self.legs = {}; self.suburb_roads = []
        for e in self.kinds('ROAD', 'TRACK'):
            via = e.get('via') or e['path']; leg = [via[0]]
            for it in via[1:]:
                leg.append(it)
                if isinstance(it, str) or it is via[-1]:
                    upts = [self.pt(i) for i in leg]; ident = tuple((round(x, 2), round(y, 2)) for x, y in upts); ident = min(ident, ident[::-1])
                    pts = dense(rough([self.px(p) for p in upts], False, 0 if self.site else .05, 1, 40))
                    self.legs.setdefault(ident, (e, pts))
                    if self.site and isinstance(leg[0], str) and self.by[leg[0]]['kind'] == 'GATE': self.suburb_roads.append((e['key'] + ':' + leg[0], pts))
                    leg = [it]
        for e, pts in self.legs.values():
            if self.site: o.append('<path d="%s" fill="none" stroke="#8a6a3a" stroke-width="10" stroke-linecap="round"/><path d="%s" fill="none" stroke="#efe2b8" stroke-width="7" stroke-linecap="round"/>' % (pd(pts), pd(pts)))
            else: o.append('<path d="%s" fill="none" stroke="#b5271f" stroke-width="%s" stroke-linecap="round"%s/>' % (pd(pts), 1.5 if e['kind'] == 'ROAD' else 1, ' stroke-dasharray="3 3"' if e['kind'] == 'TRACK' else ''))
        for e in self.kinds('ROAD', 'TRACK'):
            if e.get('name'): self.line_label(e, dense([self.px(self.pt(i)) for i in (e.get('via') or e['path'])]), '#6b3a1a', 11)
        if self.site: self.render_site(polys)
        # places
        for e in sorted((x for x in self.el if x['kind'] in PLACES and x['kind'] != 'GATE' and 'at' in x), key=lambda x: x.get('rank') or PLACE_SYM.get(x['kind'], ('', 4))[1]):
            if any('same_as' in fct for fct in e.get('facts', ())): continue
            p = self.px(e['at']); sym, rank = PLACE_SYM.get(e['kind'], ('p-site', 4)); rank = e.get('rank') or rank
            self.boxes.append((p[0] - 7, p[1] - 8, p[0] + 7, p[1] + 6)); o.append(self.use(sym, p, 1.25 if rank == 1 else 1)); e['_p'] = p
        self.furniture()
        for e in self.el:
            if '_p' in e: self.point_label(e, e['_p'])
        for e in self.el:
            if e['kind'] in ('MARSH', 'MOOR', 'HILLS', 'FOREST', 'REGION', 'MOUNTAINS', 'ORCHARD') and e.get('name'):
                poly = polys.get(e['key']) or ([self.px(e['at'])] if 'at' in e else self.area(e))
                self.area_label(e, poly, '#1d4a31' if e['kind'] in ('MARSH', 'FOREST', 'ORCHARD') else '#1f5a78' if e.get('water') else '#8e2f22')
        o.append('<g stroke="#ffffff" stroke-width="3.2" stroke-linejoin="round" paint-order="stroke" stroke-opacity=".85">%s</g>' % ''.join(self.labels))
        o.append(self.furniture_svg)
        o.append('<path d="M0,0 H%d V%d H0Z M%d,%d V%d H%d V%dZ" fill="#e9dcb8" fill-rule="evenodd"/>' % (self.w, self.h, FR - 2, FR - 2, self.h - FR + 2, self.w - FR + 2, FR - 2))
        o.append('<rect x="14" y="14" width="%d" height="%d" fill="none" stroke="%s" stroke-width="3"/><rect x="%d" y="%d" width="%d" height="%d" fill="none" stroke="%s" stroke-width="1"/></svg>' % (self.w - 28, self.h - 28, INK, FR - 2, FR - 2, self.w - 2 * FR + 4, self.h - 2 * FR + 4, INK))
        return '\n'.join(o)
    def viewbox(self):
        x0, y0 = self.px((self.Wd, self.Nd)); x1, y1 = self.px((self.Ed, self.Sd))
        return (0, 0, self.w, self.h) if self.zoom == 1 else (f(x0), f(y0), f(x1 - x0), f(y1 - y0))
    def render_site(self, polys):
        o = self.o
        wall_e = next((e for e in self.kinds('WALL') if e.get('closed', True)), None)
        wall = dense(self.area(wall_e), True, 6) if wall_e else None
        blocked = []; hard = []
        if wall: o.append('<path d="%s" fill="%s"/>' % (pd(wall, True), '#d8c9a0' if self.kinds('DISTRICT') or self.s.get('scale') == 'SETTLEMENT' else '#cfdc9e'))
        for e in self.kinds('YARD', 'GREEN', 'PRECINCT'):
            poly = dense(self.area(e), True, 4) if e.get('curve') != 'STRAIGHT' else self.area(e); polys[e['key']] = poly; blocked.append(poly)
            o.append('<path d="%s" fill="%s"/>' % (pd(poly, True), AREA_STYLE[e['kind']][0]))
        streets = []
        for e in self.kinds('STREET'):
            pts = dense(self.line(e)); rank = e.get('rank', 2); hw = {1: 5, 2: 3, 3: 2}[rank]; streets.append((e['key'], rank, pts, hw))
            o.append('<path d="%s" fill="none" stroke="#f3e9c8" stroke-width="%s" stroke-linecap="round" stroke-linejoin="round"/>' % (pd(pts), hw * 2))
        for e in self.kinds('SQUARE'):
            poly = self.area(e); polys[e['key']] = poly; blocked.append(poly)
            o.append('<path d="%s" fill="%s" stroke="#a8996e" stroke-width="1"/>' % (pd(poly, True), SURFACE[e.get('surface')]))
            if e.get('surface') in ('COBBLE', 'PAVED'): o.append(''.join('<path d="M%s,%s h4" stroke="#8d8a80" stroke-width="0.5"/>' % (f(p[0]), f(p[1])) for p in self.lattice(poly, 7, 'cob')))
        blds = self.kinds('BUILDING')
        for e in blds:
            if e.get('status') not in ('PLANNED', 'GONE'): hard += self.rects(e)
        self.districts = [(e, dense(self.area(e), True, 4)) for e in self.kinds('DISTRICT')]
        if wall and (self.districts or self.s.get('scale') == 'SETTLEMENT'):
            self.houses = self.fabric(wall, streets, blocked, hard, [(pts, w) for e, pts, w in self.rivers if w > 8])
            hs = self.houses
            o.append('<path d="%s" fill="#3a2e22" fill-opacity=".38"/>' % ' '.join(pd(rect_poly((h[0] + 1.6, h[1] + 2), h[3], h[4], h[5]), True) for h in hs))
            for col in ROOFS: o.append('<path d="%s" fill="%s" stroke="%s" stroke-width="0.7"/>' % (' '.join(pd(rect_poly((h[0], h[1]), h[3], h[4], h[5]), True) for h in hs if h[6] == col) or 'M0,0', col, INK))
        for e in blds:
            rs = self.rects(e); st = e.get('status', 'STANDING')
            if st in ('PLANNED', 'GONE'): continue
            if st == 'FOOTINGS':
                o.append(''.join('<path d="%s" fill="none" stroke="#7a5a2a" stroke-width="1.2" stroke-dasharray="3 2"/>' % pd(r, True) for r in rs)); continue
            col = ROOF.get(e.get('roof'), '#a39a8c')
            o.append('<path d="%s" fill="#3a2e22" fill-opacity=".4"/>' % ' '.join(pd([(x + 2.4, y + 3) for x, y in r], True) for r in rs))
            o.append(''.join('<path d="%s" fill="%s" stroke="%s" stroke-width="1.2"/>' % (pd(r, True), col, INK) for r in rs))
        for e in self.kinds('PRECINCT'):
            poly = polys[e['key']]; pts = [p for p in self.lattice(poly, 30, 'crown', .7) if not any(inside(p, q) or dline(p, q, True) < 8 for q in hard)]
            o.append(''.join(self.use('crown', p) for p in pts))
            if e.get('walled'): o.append('<path d="%s" fill="none" stroke="%s" stroke-width="4.4"/><path d="%s" fill="none" stroke="#cfc7b4" stroke-width="2.2"/>' % (pd(poly, True), INK, pd(poly, True)))
        for e in self.kinds('ORCHARD'):
            if e.get('walled'): o.append('<path d="%s" fill="none" stroke="%s" stroke-width="3.6"/><path d="%s" fill="none" stroke="#cfc7b4" stroke-width="1.8"/>' % (pd(polys[e['key']], True), INK, pd(polys[e['key']], True)))
        if wall:
            o.append('<path d="%s" fill="none" stroke="%s" stroke-width="8.5" stroke-linejoin="round"/><path d="%s" fill="none" stroke="#cfc7b4" stroke-width="5"/>' % (pd(wall, True), INK, pd(wall, True)))
            gates = [self.px(g['at']) for g in self.kinds('GATE')]
            if wall_e.get('towers'):
                for p in self.area(wall_e):
                    if all(math.hypot(p[0] - g[0], p[1] - g[1]) > 24 for g in gates): o.append(self.use('tower', p))
            for g in self.kinds('GATE'):
                p = self.px(g['at']); i = min(range(len(wall)), key=lambda j: math.hypot(wall[j][0] - p[0], wall[j][1] - p[1])); a, b = wall[i - 1], wall[(i + 1) % len(wall)]
                o.append(self.use('gate', wall[i], 1, math.degrees(math.atan2(b[1] - a[1], b[0] - a[0])))); g['_p'] = wall[i]
        for e in blds + self.kinds('SQUARE', 'PRECINCT', 'DISTRICT', 'GREEN'):
            if not e.get('name') or e.get('status') in ('PLANNED', 'GONE'): continue
            if e['kind'] in ('DISTRICT', 'PRECINCT', 'SQUARE'): self.area_label(dict(e, label=dict(e.get('label', {}), size=13)), polys.get(e['key']) or self.area(e))
            else:
                c = centroid([p for r in self.rects(e) for p in r]); rr = max(abs(p[1] - c[1]) for r in self.rects(e) for p in r)
                self.point_label(dict(e, rank=e.get('rank', 4)), c, rr + 2)
        for e in self.kinds('STREET'):
            if e.get('name'): self.line_label(e, dense(self.line(e)), '#2b2218', 11)
    def furniture(self):
        t = self.s.get('title') or {}; out = []
        if t.get('text') and t.get('position') != 'NONE':
            sub = t.get('subtitle', ''); tw = max(len(t['text']) * 15.5, len(sub) * 6.2, 220) + 40; th = 96 if sub else 80
            pos = t.get('position', 'AUTO'); m = FR + 18
            spots = {'TOP_LEFT': (m, m), 'TOP_RIGHT': (self.w - m - tw, m), 'BOTTOM_LEFT': (m, self.h - m - th), 'BOTTOM_RIGHT': (self.w - m - tw, self.h - m - th),
                     'TOP': ((self.w - tw) / 2, m), 'BOTTOM': ((self.w - tw) / 2, self.h - m - th)}
            if pos == 'AUTO':
                def cost(xy): return sum(1 for b in self.boxes if not (b[2] < xy[0] or b[0] > xy[0] + tw or b[3] < xy[1] or b[1] > xy[1] + th)) + (0 if self.is_sea((xy[0] + tw / 2, xy[1] + th / 2)) else .5)
                pos = min(('BOTTOM_LEFT', 'TOP_RIGHT', 'BOTTOM_RIGHT', 'TOP_LEFT'), key=lambda k: cost(spots[k]))
            x, y = spots[pos]; self.boxes.append((x - 6, y - 6, x + tw + 6, y + th + 6)); self.title_pos = pos
            ext = self.s['extent']; span = ext['east'] - ext['west']; unit = {'MILE': 'miles', 'YARD': 'yards', 'FOOT': 'feet'}[self.s.get('unit', 'MILE')]
            bar = next(b for b in (1000, 500, 200, 100, 50, 20, 10, 5, 2, 1) if b * self.k <= 150); bw = bar * self.k
            out.append('<g transform="translate(%s,%s)"><rect width="%s" height="%s" rx="10" fill="#f1e6c6" stroke="%s" stroke-width="1.2"/><rect x="5" y="5" width="%s" height="%s" rx="7" fill="none" stroke="%s" stroke-width=".5"/>' % (f(x), f(y), f(tw), th, INK, f(tw - 10), th - 10, INK))
            out.append('<text x="%s" y="36" text-anchor="middle" font-size="27" font-weight="600" fill="%s" letter-spacing="1.5">%s</text>' % (f(tw / 2), INK, t['text'].replace('&', '&amp;')))
            if sub: out.append('<text x="%s" y="54" text-anchor="middle" font-size="11.5" font-style="italic" fill="#5a4a30" letter-spacing="1">%s</text>' % (f(tw / 2), sub))
            by = th - 18
            out.append('<g transform="translate(%s,%s)" fill="%s" font-size="10"><rect width="%s" height="4"/><rect x="%s" width="%s" height="4" fill="#f1e6c6" stroke="%s" stroke-width=".7"/><text y="-3">0</text><text x="%s" y="-3" text-anchor="middle">%s %s</text></g></g>' % (f((tw - bw) / 2), by, INK, f(bw / 2), f(bw / 2), f(bw / 2), INK, f(bw), bar, unit))
        if self.s.get('compass') != 'NONE':
            m = FR + 60; spots = {'BOTTOM_RIGHT': (self.w - m, self.h - m), 'BOTTOM_LEFT': (m, self.h - m), 'TOP_LEFT': (m, m + 10), 'TOP_RIGHT': (self.w - m, m + 10)}
            pos = self.s.get('compass', 'AUTO')
            if pos == 'AUTO': pos = next((k for k in spots if self.box_free((spots[k][0] - 44, spots[k][1] - 60, spots[k][0] + 44, spots[k][1] + 44))), 'BOTTOM_RIGHT')
            cx, cy = spots[pos]; self.boxes.append((cx - 44, cy - 60, cx + 44, cy + 44))
            rose = ''.join('<path d="M0,-44 L5.5,0 L0,8 L-5.5,0Z" transform="rotate(%d)" fill="%s" stroke-width=".9"/>' % (a, INK if a % 180 == 0 else '#e9dcb8') for a in (0, 90, 180, 270))
            out.append('<g transform="translate(%s,%s)" stroke="%s" fill="none"><circle r="34" stroke-width="1" fill="#f1e6c6" fill-opacity=".8"/>%s<text y="-50" text-anchor="middle" font-size="16" fill="%s" stroke="none" font-weight="600">N</text></g>' % (f(cx), f(cy), INK, rose, INK))
        self.furniture_svg = ''.join(out)
    # ---- checks (a few, to show they are plain geometry)
    def check(self):
        F = []; ps = [e for e in self.el if e['kind'] in PLACES and 'at' in e]
        for i, a in enumerate(ps):
            for b in ps[i + 1:]:
                if math.dist(a['at'], b['at']) * self.k < 4 and not any('same_as' in x for x in a.get('facts', []) + b.get('facts', [])): F.append(('DUPLICATE_PLACE', a['key'], b['key'], "'%s' and '%s' are at the same point" % (a.get('name', a['key']), b.get('name', b['key']))))
        for a in ps:
            if self.is_sea(self.px(a['at'])): F.append(('PLACE_IN_WATER', a['key'], '', "%s is in the sea" % a.get('name', a['key'])))
        xing = [self.px(e['at']) for e in ps if e['kind'] in CROSSINGS] + [self.px(e['at']) for e in ps if any('on' in x for x in e.get('facts', []))]
        for ident, (e, pts) in self.legs.items():
            for re_, rp, rw in self.rivers:
                if re_['kind'] != 'RIVER': continue      # a stream is forded anywhere; only rivers need a crossing
                for a, b in zip(pts, pts[1:]):
                    hit = next((a for c, d in zip(rp, rp[1:]) if cross(a, b, c, d)), None)
                    if hit and all(math.hypot(hit[0] - x[0], hit[1] - x[1]) > 22 for x in xing) and all(math.hypot(hit[0] - x[0], hit[1] - x[1]) > 22 for x in (pts[0], pts[-1])):
                        F.append(('WAY_OVER_WATER', e['key'], re_['key'], "%s crosses %s with no ford, bridge or ferry near [%.1f, %.1f]" % (e.get('name', e['key']), re_.get('name', re_['key']), (hit[0] - FR) / self.k + self.fw, self.fn - (hit[1] - FR) / self.k))); break
        for e in self.el:
            for fct in e.get('facts', []):
                if 'side_of' in fct:
                    ref = self.by[fct['side_of']]; c = self.px(ref['at']) if 'at' in ref else centroid([p for r in self.rects(ref) for p in r]) if ('rect' in ref or 'parts' in ref) else centroid(self.area(ref))
                    ring = ['E', 'NE', 'N', 'NW', 'W', 'SW', 'S', 'SE']; want = fct['side']; is_line = any(k in e for k in ('via', 'path', 'passes'))
                    pts = dense(self.line(e)) if is_line else self.area(e); q = min(pts, key=lambda p: math.hypot(p[0] - c[0], p[1] - c[1])) if is_line else centroid(pts)
                    ang = math.degrees(math.atan2(c[1] - q[1], q[0] - c[0])) % 360; got = ring[int((ang + 22.5) // 45) % 8]
                    if is_line:   # a line is on a side if a ray cast that way from the reference meets it
                        base = ring.index(want) * 45; far = self.w + self.h
                        ok = any(cross(c, (c[0] + far * math.cos(math.radians(base + d)), c[1] - far * math.sin(math.radians(base + d))), a, b) for d in (-20, 0, 20) for a, b in zip(pts, pts[1:]))
                    else: ok = min((ring.index(got) - ring.index(want)) % 8, (ring.index(want) - ring.index(got)) % 8) <= 1
                    if not ok: F.append(('WRONG_SIDE', e['key'], ref['key'], "%s is recorded as %s of %s; nothing of it lies that way (nearest part is to the %s)" % (e.get('name', e['key']), want, ref.get('name', ref['key']), got)))
        return F + [(r, k, '', 'label for %s' % k) for r, k in self.findings]

def render(spec, path=None, **kw):
    a = Atlas(json.loads(json.dumps(spec)), **kw); svg = a.render()
    if path: open(path, 'w', encoding='utf-8').write(svg)
    return a, svg
