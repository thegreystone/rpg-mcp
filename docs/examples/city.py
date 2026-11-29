"""Draws a fantasy-style vector city map of Dunmore (campaign 2) as SVG.

Session example, 2026-11-28. Established facts: a walled cathedral city on the western chalk; three spires
over a walled close on the high (east) side; the Bishop's Gate on the east opens into the close; the Sheep
Gate on the north lets drovers into the market; the market town runs downhill to the river; inside the close
are the cathedral, the chapter house, the Dean's house across the green and the bishop's palace on the south
side, joined to the chapter house by a covered walk; a posting-house on the Wexbridge road with the
Wheatsheaf across the road; Chancery Row; a south road. Everything else here is invented for the drawing.
"""
import math, random, sys
random.seed(14)
W, H = 1300, 960
INK = '#2b2218'
def f(v): return ('%.1f' % v).rstrip('0').rstrip('.')
def spline(q, closed=False, t=0.5):
    n = len(q)
    if n < 3: return 'M' + ' L'.join(f(x) + ',' + f(y) for x, y in q)
    def g(i): return q[i % n] if closed else q[max(0, min(n - 1, i))]
    d = 'M%s,%s' % (f(q[0][0]), f(q[0][1]))
    for i in range(n if closed else n - 1):
        p0, p1, p2, p3 = g(i - 1), g(i), g(i + 1), g(i + 2)
        c1 = (p1[0] + (p2[0] - p0[0]) * t / 3, p1[1] + (p2[1] - p0[1]) * t / 3)
        c2 = (p2[0] - (p3[0] - p1[0]) * t / 3, p2[1] - (p3[1] - p1[1]) * t / 3)
        d += ' C%s,%s %s,%s %s,%s' % (f(c1[0]), f(c1[1]), f(c2[0]), f(c2[1]), f(p2[0]), f(p2[1]))
    return d + ('Z' if closed else '')
def dense(q, closed=False, k=8):
    """Sample the Catmull-Rom curve so tests use the drawn shape."""
    n = len(q); out = []
    def g(i): return q[i % n] if closed else q[max(0, min(n - 1, i))]
    for i in range(n if closed else n - 1):
        p0, p1, p2, p3 = g(i - 1), g(i), g(i + 1), g(i + 2)
        for s in range(k):
            u = s / k; u2 = u * u; u3 = u2 * u
            out.append(tuple(0.5 * ((2 * p1[j]) + (-p0[j] + p2[j]) * u + (2 * p0[j] - 5 * p1[j] + 4 * p2[j] - p3[j]) * u2 + (-p0[j] + 3 * p1[j] - 3 * p2[j] + p3[j]) * u3) for j in (0, 1)))
    if not closed: out.append(q[-1])
    return out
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
def dline(p, pts): return min(dseg(p, a, b) for a, b in zip(pts, pts[1:]))

wall_c = [(640, 160), (800, 178), (940, 250), (1030, 360), (1052, 470), (1030, 590), (950, 700), (820, 770), (660, 792), (500, 770), (370, 700), (290, 600), (250, 480), (270, 360), (350, 250), (480, 185)]
wall = dense(wall_c, True)
river_c = [(-30, 150), (100, 290), (182, 440), (196, 580), (150, 720), (60, 860), (-30, 990)]
river = dense(river_c)
close = [(832, 372), (930, 352), (1022, 384), (1040, 470), (1020, 580), (930, 600), (836, 586), (826, 470)]
market = [(566, 292), (682, 286), (690, 372), (572, 380)]
main = {
 'north': [(640, 160), (634, 230), (628, 290)], 'south': [(630, 380), (636, 470), (648, 600), (656, 700), (660, 792)],
 'high': [(690, 340), (750, 384), (826, 470)], 'west': [(250, 480), (372, 470), (500, 440), (600, 404), (632, 420)],
 'chancery': [(648, 600), (720, 610), (790, 622), (838, 600)]}
lanes = [[(400, 300), (480, 262), (566, 300)], [(430, 620), (520, 682), (640, 706), (780, 694), (900, 640)], [(700, 222), (790, 262), (870, 300), (930, 348)],
 [(330, 400), (350, 540), (440, 640)], [(480, 262), (470, 360), (500, 440)], [(500, 440), (520, 560), (520, 682)], [(750, 384), (740, 500), (720, 610)],
 [(690, 300), (780, 300), (870, 300)], [(372, 470), (440, 540), (520, 560)], [(640, 706), (560, 740), (500, 770)], [(780, 694), (800, 740)], [(634, 230), (540, 232), (480, 262)],
 [(634, 230), (700, 222)], [(400, 300), (330, 400)], [(636, 470), (740, 500)], [(520, 560), (636, 540)], [(790, 622), (780, 694)], [(900, 640), (950, 700)], [(566, 300), (500, 340), (470, 360)]]
streets = [dense(s, False, 6) for s in list(main.values()) + lanes]
out_roads = {'drove': [(640, 160), (650, 90), (700, 30), (760, -20)], 'east': [(1052, 470), (1140, 462), (1230, 440), (1330, 430)],
 'southfork': [(660, 792), (664, 836)], 'wex': [(664, 836), (740, 876), (850, 910), (1000, 990)], 'south': [(664, 836), (650, 900), (610, 990)],
 'bridge': [(250, 480), (150, 476), (60, 500), (-30, 505)]}
oroads = {k: dense(v, False, 6) for k, v in out_roads.items()}

o = []
o.append('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 %d %d" font-family="Cormorant Garamond, Iowan Old Style, Palatino Linotype, Georgia, serif">' % (W, H))
o.append('<title>Dunmore</title><defs>')
o.append('<filter id="dm-wash" x="0" y="0" width="100%" height="100%"><feTurbulence type="fractalNoise" baseFrequency="0.009" numOctaves="4" seed="9"/><feColorMatrix type="matrix" values="0 0 0 0 0.62  0 0 0 0 0.55  0 0 0 0 0.18  0 0 0 0.8 -0.26"/></filter>')
o.append('<filter id="dm-shadow" x="-10%" y="-10%" width="130%" height="130%"><feOffset dx="1.6" dy="2" in="SourceAlpha"/><feGaussianBlur stdDeviation="0.9"/><feColorMatrix type="matrix" values="0 0 0 0 0.15  0 0 0 0 0.12  0 0 0 0 0.08  0 0 0 0.45 0"/><feMerge><feMergeNode/><feMergeNode in="SourceGraphic"/></feMerge></filter>')
o.append('<clipPath id="dm-frame"><rect x="26" y="26" width="%d" height="%d"/></clipPath>' % (W - 52, H - 52))
o.append('<clipPath id="dm-city"><path d="%s"/></clipPath>' % spline(wall_c, True))
o.append('<radialGradient id="dm-hill" cx="74%" cy="49%" r="46%"><stop offset="0%" stop-color="#fff6cf" stop-opacity=".55"/><stop offset="100%" stop-color="#fff6cf" stop-opacity="0"/></radialGradient>')
o.append('</defs><rect width="%d" height="%d" fill="#e9dcb8"/><g clip-path="url(#dm-frame)"><rect width="%d" height="%d" fill="#c5d79a"/>' % (W, H, W, H))

# fields
fields = []
for _ in range(400):
    c = (random.uniform(30, W - 30), random.uniform(30, H - 30)); w = random.uniform(50, 120); h = random.uniform(36, 80)
    if inside(c, wall) or dline(c, wall + [wall[0]]) < 70 or dline(c, river) < 60: continue
    if any(dline(c, r) < 34 for r in oroads.values()): continue
    if any(math.hypot(c[0] - a[0], c[1] - a[1]) < (w + a[2]) * 0.55 for a in fields): continue
    if c[0] < 420 and c[1] > 700: continue
    fields.append((c[0], c[1], w, h, random.uniform(-35, 35)))
for x, y, w, h, r in fields:
    col = random.choice(['#d9cf7e', '#b7cf82', '#cfd98f', '#c2b56a', '#a9c777', '#dcd596'])
    lines = ''.join('<path d="M%s,%s h%s" stroke="#6f7a3c" stroke-width="0.5" stroke-opacity=".5"/>' % (f(-w / 2 + 2), f(-h / 2 + k), f(w - 4)) for k in range(5, int(h), 6))
    o.append('<g transform="translate(%s,%s) rotate(%s)"><path d="M%s,%s q%s,-3 %s,0 l2,%s q%s,3 %s,0Z" fill="%s" stroke="#6f7a3c" stroke-width="0.8"/>%s</g>' % (f(x), f(y), f(r), f(-w / 2), f(-h / 2), f(w / 2), f(w), f(h), f(-w / 2), f(-w), col, lines))
# river
rd = spline(river_c)
o.append('<path d="%s" fill="none" stroke="#e7f3ee" stroke-width="64" stroke-opacity=".5" stroke-linecap="round"/>' % rd)
o.append('<path d="%s" fill="none" stroke="#2f6f8c" stroke-width="50" stroke-linecap="round"/><path d="%s" fill="none" stroke="#7fc0d6" stroke-width="46" stroke-linecap="round"/>' % (rd, rd))
for i in range(4, len(river) - 4, 3):
    x, y = river[i]; o.append('<path d="M%s,%s q4,-3 8,0 q4,3 8,0" stroke="#3f7f9c" stroke-width="0.7" fill="none" stroke-opacity=".7"/>' % (f(x - 8 + random.uniform(-12, 12)), f(y + random.uniform(-10, 10))))
# outer roads
for k, v in out_roads.items():
    o.append('<path d="%s" fill="none" stroke="#8a6a3a" stroke-width="%s" stroke-linecap="round"/><path d="%s" fill="none" stroke="#efe2b8" stroke-width="%s" stroke-linecap="round"/>' % (spline(v), 9 if k != 'bridge' else 11, spline(v), 6.5 if k != 'bridge' else 8))
# city ground
wd = spline(wall_c, True)
o.append('<path d="%s" fill="#d8c9a0" stroke="none"/><rect width="%d" height="%d" fill="url(#dm-hill)" clip-path="url(#dm-city)"/>' % (wd, W, H))
for s in list(main.values()):
    o.append('<path d="%s" fill="none" stroke="#f3e9c8" stroke-width="10" stroke-linecap="round" stroke-linejoin="round"/>' % spline(s))
for s in lanes:
    o.append('<path d="%s" fill="none" stroke="#f3e9c8" stroke-width="6" stroke-linecap="round"/>' % spline(s))
o.append('<path d="M%s Z" fill="#f3e9c8" stroke="#b9a877" stroke-width="1"/>' % ' L'.join('%d,%d' % p for p in market))
# the close
o.append('<path d="%s" fill="#b9d08a" stroke="none"/>' % spline(close, True, 0.25))

ROOFS = ['#b5583a', '#c26a45', '#9c4a34', '#a85a3c', '#8b8f93', '#a39a8c', '#7b6a5a', '#c9a36b', '#93523a']
placed = []
def free(p, r, lim=0.92):
    return all(math.hypot(p[0] - a[0], p[1] - a[1]) > (r + a[2]) * lim for a in placed)
def house(p, ang, w, h, col=None, cls=''):
    col = col or random.choice(ROOFS)
    placed.append((p[0], p[1], max(w, h) / 2))
    ridge = '<path d="M%s,0 h%s" stroke="%s" stroke-width="0.6" stroke-opacity=".7"/>' % (f(-w / 2 + 1.5), f(w - 3), INK)
    return '<g transform="translate(%s,%s) rotate(%s)"><rect x="%s" y="%s" width="%s" height="%s" fill="%s" stroke="%s" stroke-width="0.7"/>%s</g>' % (f(p[0]), f(p[1]), f(ang), f(-w / 2), f(-h / 2), f(w), f(h), col, INK, ridge)
def in_city(p, margin=13):
    return inside(p, wall) and dline(p, wall + [wall[0]]) > margin and not inside(p, close) and dline(p, close + [close[0]]) > 9 and not inside(p, market) and dline(p, market + [market[0]]) > 7
B = []
for si, s in enumerate(streets):
    half = 5 if si < len(main) else 3
    for a, b in zip(s, s[1:]):
        L = math.hypot(b[0] - a[0], b[1] - a[1])
        if L < 1: continue
        ang = math.degrees(math.atan2(b[1] - a[1], b[0] - a[0])); nx, ny = -(b[1] - a[1]) / L, (b[0] - a[0]) / L
        u = random.uniform(0, 6)
        while u < L:
            w = random.uniform(8, 15); h = random.uniform(7, 11)
            for side in (1, -1):
                off = half + h / 2 + 1.2
                p = (a[0] + (b[0] - a[0]) * u / L + nx * off * side, a[1] + (b[1] - a[1]) * u / L + ny * off * side)
                if in_city(p) and free(p, max(w, h) / 2) and all(dline(p, t) > (5 if ti < len(main) else 3) + h / 2 for ti, t in enumerate(streets)):
                    B.append(house(p, ang + random.uniform(-4, 4), w, h))
            u += w + random.uniform(0.6, 2.4)
for _ in range(9000):
    p = (random.uniform(240, 1060), random.uniform(150, 800)); w = random.uniform(7, 13); h = random.uniform(6, 10)
    if in_city(p, 15) and free(p, max(w, h) / 2, 1.05) and all(dline(p, t) > 8 for t in streets):
        B.append(house(p, random.choice((0, 90)) + random.uniform(-25, 25), w, h))
trees = []
for _ in range(2500):
    p = (random.uniform(240, 1060), random.uniform(150, 800))
    if in_city(p, 12) and free(p, 4.2, 1.0) and all(dline(p, t) > 6 for t in streets):
        placed.append((p[0], p[1], 3.6)); trees.append(p)
# suburbs and the posting-house
sub = []
for k, v in oroads.items():
    for a, b in zip(v, v[1:]):
        if dline(a, wall + [wall[0]]) > 120 or inside(a, wall) or dline(a, river) < 34: continue
        L = math.hypot(b[0] - a[0], b[1] - a[1]) or 1; nx, ny = -(b[1] - a[1]) / L, (b[0] - a[0]) / L
        for side in (1, -1):
            if random.random() < .62:
                p = (a[0] + nx * 12 * side, a[1] + ny * 12 * side)
                if free(p, 6) and not inside(p, wall) and dline(p, wall + [wall[0]]) > 12: sub.append(house(p, math.degrees(math.atan2(b[1] - a[1], b[0] - a[0])), random.uniform(9, 14), random.uniform(7, 10)))
o.append('<g filter="url(#dm-shadow)">' + ''.join(B) + ''.join(sub))
# landmark buildings
def rect(x, y, w, h, col, rot=0): return '<rect x="%s" y="%s" width="%s" height="%s" fill="%s" stroke="%s" stroke-width="1" transform="rotate(%s %s %s)"/>' % (f(x), f(y), f(w), f(h), col, INK, rot, f(x + w / 2), f(y + h / 2))
LEAD = '#9aa3a8'
o.append(rect(872, 444, 118, 30, LEAD) + rect(906, 420, 28, 78, LEAD) + rect(960, 450, 26, 18, '#aab3b8'))            # cathedral: nave, transept, choir
o.append(''.join('<circle cx="%s" cy="%s" r="%s" fill="#c9d0d3" stroke="%s" stroke-width="1"/><circle cx="%s" cy="%s" r="1.6" fill="%s"/>' % (x, y, r, INK, x, y, INK) for x, y, r in ((920, 459, 9), (878, 451, 6), (878, 467, 6))))
o.append('<path d="M946,520 l14,-8 l14,8 v16 l-14,8 l-14,-8Z" fill="#a39a8c" stroke="%s" stroke-width="1"/>' % INK)        # chapter house
o.append('<path d="M956,544 L946,560" stroke="#7b6a5a" stroke-width="5"/><path d="M956,544 L946,560" stroke="#c9a36b" stroke-width="3"/>')  # covered walk
o.append(rect(880, 556, 78, 24, '#9c4a34') + rect(880, 540, 22, 18, '#b5583a') + rect(934, 566, 20, 22, '#93523a'))      # bishop's palace
o.append(rect(856, 392, 40, 20, '#c26a45', -8) + rect(896, 388, 16, 14, '#a85a3c', -8))                                 # Dean's house
o.append(rect(596, 322, 46, 22, '#c9a36b'))                                                                             # market hall
o.append(rect(712, 846, 46, 18, '#a85a3c', 24) + rect(756, 852, 16, 30, '#7b6a5a', 24) + rect(690, 890, 34, 18, '#c26a45', 24))  # posting-house + yard range, Wheatsheaf
o.append('</g>')
for x, y in trees + [(random.uniform(840, 1015), random.uniform(385, 585)) for _ in range(46)]:
    if 866 < x < 996 and 414 < y < 504: continue
    if 876 < x < 962 and 536 < y < 592: continue
    r = random.uniform(2.6, 4.4); o.append('<circle cx="%s" cy="%s" r="%s" fill="%s" stroke="#1d4a31" stroke-width="0.6"/>' % (f(x), f(y), f(r), random.choice(['#4f9f68', '#5aa870', '#3f8f5c'])))
for _ in range(260):
    p = (random.uniform(30, W - 30), random.uniform(30, H - 30))
    if not inside(p, wall) and dline(p, wall + [wall[0]]) > 16 and dline(p, river) > 30 and all(dline(p, r) > 7 for r in oroads.values()):
        o.append('<circle cx="%s" cy="%s" r="%s" fill="#4f9f68" stroke="#1d4a31" stroke-width="0.6"/>' % (f(p[0]), f(p[1]), f(random.uniform(2.6, 4.6))))
# close wall, city wall, towers, gates
o.append('<path d="%s" fill="none" stroke="%s" stroke-width="4.4"/><path d="%s" fill="none" stroke="#cfc7b4" stroke-width="2.2"/>' % (spline(close, True, 0.25), INK, spline(close, True, 0.25)))
o.append('<path d="%s" fill="none" stroke="%s" stroke-width="8.5" stroke-linejoin="round"/><path d="%s" fill="none" stroke="#cfc7b4" stroke-width="5"/>' % (wd, INK, wd))
gates = {(640, 160): 0, (1052, 470): 90, (660, 792): 0, (250, 480): 90}
for p in wall_c:
    if p in gates: o.append('<rect x="%s" y="%s" width="26" height="18" fill="#b9b2a0" stroke="%s" stroke-width="1.4" transform="rotate(%d %d %d)"/><rect x="%s" y="%s" width="8" height="18" fill="#efe2b8" transform="rotate(%d %d %d)"/>' % (p[0] - 13, p[1] - 9, INK, gates[p], p[0], p[1], p[0] - 4, p[1] - 9, gates[p], p[0], p[1]))
    else: o.append('<circle cx="%d" cy="%d" r="8.5" fill="#cfc7b4" stroke="%s" stroke-width="1.6"/><circle cx="%d" cy="%d" r="4" fill="none" stroke="%s" stroke-width="0.7"/>' % (p[0], p[1], INK, p[0], p[1], INK))
o.append('<rect x="176" y="466" width="60" height="22" fill="none" stroke="%s" stroke-width="1.6" transform="rotate(-2 206 477)"/>' % INK)  # bridge parapets
# labels
def lab(t, x, y, size=12, st='', anchor='middle', fill=INK, rot=0, sp=0):
    return '<text x="%s" y="%s" font-size="%s" text-anchor="%s" fill="%s" letter-spacing="%s"%s%s transform="rotate(%s %s %s)">%s</text>' % (x, y, size, anchor, fill, sp, ' font-style="italic"' if 'i' in st else '', ' font-weight="600"' if 'b' in st else '', rot, x, y, t)
T = [lab('THE CLOSE', 934, 628, 14, '', 'middle', '#8e2f22', 0, 4), lab('Cathedral', 930, 412, 13, 'b'), lab('Chapter house', 1000, 528, 11, 'i', 'start'), lab("Bishop's Palace", 918, 606, 11.5, 'i'), lab("Dean's house", 846, 384, 11, 'i', 'end'),
 lab("Bishop's Gate", 1070, 452, 12, 'b', 'start'), lab('Sheep Gate', 640, 138, 12, 'b'), lab('South Gate', 700, 812, 12, 'b', 'start'), lab('West Bridge', 206, 458, 12, 'b'), lab('MARKET', 628, 312, 13, '', 'middle', '#8e2f22', 0, 3), lab('market hall', 619, 358, 10, 'i'),
 lab('Chancery Row', 742, 604, 11.5, 'i', 'middle', INK, 8), lab('High Street', 760, 408, 11.5, 'i', 'middle', INK, 42), lab('Bridge Street', 430, 452, 11.5, 'i', 'middle', INK, -11), lab('The posting-house', 784, 858, 12, 'b', 'start'), lab('The Wheatsheaf', 676, 918, 11.5, 'i', 'end'),
 lab('the Wexbridge road, by Saltford', 930, 934, 12, 'i', 'middle', '#6b3a1a', 24), lab('the south road', 600, 946, 12, 'i', 'end', '#6b3a1a'), lab('the drovers&#8217; way, to the Ram and the Chalk', 716, 62, 12, 'i', 'start', '#6b3a1a'), lab("to Tarrant's fold", 1196, 428, 12, 'i', 'middle', '#6b3a1a', -10),
 lab('LOW TOWN', 420, 566, 13, '', 'middle', '#8e2f22', 0, 4), lab('HIGH TOWN', 800, 250, 13, '', 'middle', '#8e2f22', 0, 4), lab('the river', 150, 650, 13, 'i', 'middle', '#1f5a78', -68, 2)]
o.append('<g stroke="#ffffff" stroke-width="3.2" stroke-linejoin="round" paint-order="stroke" stroke-opacity=".85">%s</g>' % ''.join(T))
# cartouche, compass, scale
o.append('<g transform="translate(70,792)"><path d="M-8,-34 h300 q10,48 0,96 h-300 q-10,-48 0,-96Z" fill="#f1e6c6" stroke="%s" stroke-width="1.2"/><path d="M-2,-29 h288 q7,43 0,86 h-288 q-7,-43 0,-86Z" fill="none" stroke="%s" stroke-width=".5"/><text x="142" y="6" text-anchor="middle" font-size="34" font-weight="600" fill="%s" letter-spacing="6">DUNMORE</text><text x="142" y="24" text-anchor="middle" font-size="11" font-style="italic" fill="#5a4a30" letter-spacing="1.2">the cathedral city of the western chalk</text><g transform="translate(64,40)" fill="%s" font-size="10"><rect width="65" height="4"/><rect x="65" width="65" height="4" fill="#f1e6c6" stroke="%s" stroke-width=".7"/><text y="-3">0</text><text x="130" y="-3" text-anchor="middle">200 yards</text></g></g>' % (INK, INK, INK, INK, INK))
rose = ''.join('<path d="M0,-44 L5.5,0 L0,8 L-5.5,0Z" transform="rotate(%d)" fill="%s" stroke-width=".9"/>' % (a, INK if a % 180 == 0 else '#e9dcb8') for a in (0, 90, 180, 270))
o.append('<g transform="translate(1200,840)" stroke="%s" fill="none"><circle r="34" stroke-width="1" fill="#f1e6c6" fill-opacity=".7"/>%s<text y="-50" text-anchor="middle" font-size="16" fill="%s" stroke="none" font-weight="600">N</text></g>' % (INK, rose, INK))
o.append('</g><rect width="%d" height="%d" filter="url(#dm-wash)" pointer-events="none" opacity=".55"/>' % (W, H))
o.append('<rect x="14" y="14" width="%d" height="%d" fill="none" stroke="%s" stroke-width="3"/><rect x="26" y="26" width="%d" height="%d" fill="none" stroke="%s" stroke-width="1"/></svg>' % (W - 28, H - 28, INK, W - 52, H - 52, INK))
s = '\n'.join(o); open(sys.argv[1], 'w', encoding='utf-8').write(s); print(len(s), len(B), 'houses')
