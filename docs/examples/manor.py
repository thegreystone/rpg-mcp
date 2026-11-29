"""Draws a fantasy-style vector plan of Greyfall Manor (campaign 2) as SVG. One pixel is about one foot.

Session example, 2026-11-28, second version: redrawn to the settlement guidance and to what play established.

ESTABLISHED (campaign records and the plan drawn on Day 134):
- a rambling grey-stone manor on a wooded rise above the Ceyne, which runs past on the SOUTH, flowing south-east;
- the road from Hob's Ford comes in at the gate on the WEST: a squat gatehouse tower with a porter's lodge and bell;
- the square with the well is just inside the gate; the School of the Way is on its north side;
- the hall runs east from the square to the Keeper's wing; the wing is 110 by 60 feet and has a door to the wall
  at its east end; the sacristy is in the wing, beside the chapel;
- the chapel stands over the Undercroft, south of the hall; one window is newer than the rest;
- the walled orchard drops south-east to the water-stair and the wharf;
- the cots stand along the lane north of the square; the long-house goes up beyond them; six cot footings on the
  fallow, with Merrick's cord-post; Bren's cot is by the well; there is a barn (Pike and Hodge sleep in it);
- home fields to the south-west, the north field to the north, the Keeper's wood to the north-east.
ASSUMED for the drawing (not established): every size except the wing's, the west entrance range, the kitchen,
the stable and brewhouse and their yard, the north postern, the surface of the square (drawn as gravel with a
cobbled apron at the well), and where exactly the river road runs.
"""
import math, random, sys
random.seed(6)
W, H = 1300, 960
INK = '#2b2218'
def f(v): return ('%.1f' % v).rstrip('0').rstrip('.')
def spline(q, closed=False, t=0.5):
    n = len(q)
    def g(i): return q[i % n] if closed else q[max(0, min(n - 1, i))]
    d = 'M%s,%s' % (f(q[0][0]), f(q[0][1]))
    for i in range(n if closed else n - 1):
        p0, p1, p2, p3 = g(i - 1), g(i), g(i + 1), g(i + 2)
        d += ' C%s,%s %s,%s %s,%s' % (f(p1[0] + (p2[0] - p0[0]) * t / 3), f(p1[1] + (p2[1] - p0[1]) * t / 3), f(p2[0] - (p3[0] - p1[0]) * t / 3), f(p2[1] - (p3[1] - p1[1]) * t / 3), f(p2[0]), f(p2[1]))
    return d + ('Z' if closed else '')
def dense(q, closed=False, k=8, t=0.5):
    n = len(q); out = []
    def g(i): return q[i % n] if closed else q[max(0, min(n - 1, i))]
    for i in range(n if closed else n - 1):
        p0, p1, p2, p3 = g(i - 1), g(i), g(i + 1), g(i + 2)
        c1 = (p1[0] + (p2[0] - p0[0]) * t / 3, p1[1] + (p2[1] - p0[1]) * t / 3); c2 = (p2[0] - (p3[0] - p1[0]) * t / 3, p2[1] - (p3[1] - p1[1]) * t / 3)
        for s in range(k):
            u = s / k; v = 1 - u
            out.append(tuple(v * v * v * p1[j] + 3 * v * v * u * c1[j] + 3 * v * u * u * c2[j] + u * u * u * p2[j] for j in (0, 1)))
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

wall_c = [(290, 470), (296, 398), (346, 338), (400, 314), (470, 300), (600, 290), (720, 302), (788, 356), (806, 450), (812, 530), (640, 546), (520, 600), (400, 598), (330, 562), (294, 522)]
wall = dense(wall_c, True, 8, 0.35); wallL = wall + [wall[0]]
orch_c = [(640, 546), (812, 530), (902, 596), (886, 694), (800, 726), (700, 716), (648, 668)]
orch = dense(orch_c, True, 8, 0.3)
river_c = [(-40, 792), (200, 832), (420, 872), (640, 858), (860, 822), (1080, 832), (1340, 892)]
river = dense(river_c)
square = [(316, 432), (424, 426), (430, 514), (320, 520)]
roads = {'ford': [(-40, 440), (120, 452), (230, 466), (290, 470)], 'river': [(262, 474), (258, 548), (300, 652), (430, 742), (640, 772), (830, 762), (1000, 774), (1340, 822)],
 'lane': [(400, 314), (398, 250), (414, 160), (444, 60), (470, -30)]}
inner = {'drive': [(290, 470), (318, 472)], 'tolane': [(410, 428), (414, 372), (402, 314)], 'court': [(424, 470), (448, 470)], 'yard': [(430, 440), (470, 396), (540, 376), (640, 372), (730, 380)],
 'chapel': [(600, 492), (620, 512), (640, 514)], 'orchard': [(720, 548), (750, 620), (790, 690), (800, 726)], 'stair': [(800, 726), (812, 782)]}
rd = {k: dense(v, False, 6) for k, v in list(roads.items()) + list(inner.items())}

o = []
o.append('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 %d %d" font-family="Cormorant Garamond, Iowan Old Style, Palatino Linotype, Georgia, serif">' % (W, H))
o.append('<title>Greyfall Manor</title><defs>')
o.append('<filter id="gm-wash" x="0" y="0" width="100%" height="100%"><feTurbulence type="fractalNoise" baseFrequency="0.009" numOctaves="4" seed="4"/><feColorMatrix type="matrix" values="0 0 0 0 0.62  0 0 0 0 0.55  0 0 0 0 0.18  0 0 0 0.8 -0.26"/></filter>')
o.append('<filter id="gm-shadow" x="-10%" y="-10%" width="130%" height="130%"><feOffset dx="2.4" dy="3" in="SourceAlpha"/><feGaussianBlur stdDeviation="1.3"/><feColorMatrix type="matrix" values="0 0 0 0 0.15  0 0 0 0 0.12  0 0 0 0 0.08  0 0 0 0.45 0"/><feMerge><feMergeNode/><feMergeNode in="SourceGraphic"/></feMerge></filter>')
o.append('<pattern id="gm-cobble" width="7" height="6" patternUnits="userSpaceOnUse"><rect width="7" height="6" fill="#b9b6ab"/><path d="M0,3 h7 M3.5,0 v3 M0,3 v3" stroke="#8d8a80" stroke-width="0.5"/></pattern>')
o.append('<pattern id="gm-gravel" width="9" height="9" patternUnits="userSpaceOnUse"><rect width="9" height="9" fill="#e2d6b4"/><circle cx="2" cy="2" r=".6" fill="#b3a57e"/><circle cx="6.5" cy="5" r=".6" fill="#b3a57e"/><circle cx="3.5" cy="7.5" r=".5" fill="#c4b68e"/></pattern>')
o.append('<clipPath id="gm-frame"><rect x="26" y="26" width="%d" height="%d"/></clipPath>' % (W - 52, H - 52))
o.append('<radialGradient id="gm-rise" cx="44%" cy="50%" r="34%"><stop offset="0%" stop-color="#fff6cf" stop-opacity=".6"/><stop offset="100%" stop-color="#fff6cf" stop-opacity="0"/></radialGradient>')
o.append('</defs><rect width="%d" height="%d" fill="#e9dcb8"/><g clip-path="url(#gm-frame)"><rect width="%d" height="%d" fill="#c5d79a"/><rect width="%d" height="%d" fill="url(#gm-rise)"/>' % (W, H, W, H, W, H))
grounds = wall + orch
def in_grounds(p): return inside(p, wall) or inside(p, orch)
def dgrounds(p): return min(dline(p, wallL), dline(p, orch + [orch[0]]))
# fields: home fields south-west, the north field, the sheepwalk left open
fields = []
def try_field(c, w, h, r, col=None):
    if in_grounds(c) or dgrounds(c) < 70 or dline(c, river) < 74 or any(dline(c, x) < 42 for x in rd.values()): return
    if any(math.hypot(c[0] - a[0], c[1] - a[1]) < (w + a[2]) * 0.52 for a in fields): return
    fields.append((c[0], c[1], w, h, r, col))
for _ in range(900):
    c = (random.uniform(40, 1260), random.uniform(40, 920))
    sw = c[0] < 640 and c[1] > 560; n = c[1] < 250 and c[0] < 380; e = c[0] > 940 and 440 < c[1] < 740
    if not (sw or n or e): continue
    try_field(c, random.uniform(80, 150), random.uniform(46, 90), random.uniform(-24, 24))
for x, y, w, h, r, col in fields:
    col = random.choice(['#d9cf7e', '#b7cf82', '#cfd98f', '#c2b56a', '#a9c777', '#dcd596'])
    lines = ''.join('<path d="M%s,%s h%s" stroke="#6f7a3c" stroke-width="0.5" stroke-opacity=".5"/>' % (f(-w / 2 + 2), f(-h / 2 + k), f(w - 4)) for k in range(5, int(h), 6))
    o.append('<g transform="translate(%s,%s) rotate(%s)"><rect x="%s" y="%s" width="%s" height="%s" rx="3" fill="%s" stroke="#6f7a3c" stroke-width="0.8"/>%s</g>' % (f(x), f(y), f(r), f(-w / 2), f(-h / 2), f(w), f(h), col, lines))
o.append('<path d="M470,262 L800,240 L812,70 L480,84Z" fill="#d6cf9c" stroke="#8a7a3a" stroke-width="0.9" stroke-dasharray="6 4"/>')   # the fallow
# the rise: hachures on the river side
for i in range(0, len(wall), 2):
    a = wall[i]; b = wall[(i + 2) % len(wall)]; L = math.hypot(b[0] - a[0], b[1] - a[1]) or 1
    nx, ny = (b[1] - a[1]) / L, -(b[0] - a[0]) / L
    if ny < 0.25 and nx < 0.5: continue
    for k in (16, 30):
        p = (a[0] + nx * k, a[1] + ny * k)
        if not in_grounds(p): o.append('<path d="M%s,%s l%s,%s" stroke="#7d8a55" stroke-width="0.9" stroke-opacity=".7"/>' % (f(p[0]), f(p[1]), f(nx * 10), f(ny * 10)))
# river, wharf
rv = spline(river_c)
o.append('<path d="%s" fill="none" stroke="#e7f3ee" stroke-width="100" stroke-opacity=".5"/><path d="%s" fill="none" stroke="#2f6f8c" stroke-width="84"/><path d="%s" fill="none" stroke="#7fc0d6" stroke-width="80"/>' % (rv, rv, rv))
for i in range(2, len(river) - 2, 1):
    x, y = river[i]; o.append('<path d="M%s,%s q5,-3 10,0 q5,3 10,0" stroke="#3f7f9c" stroke-width="0.8" fill="none" stroke-opacity=".7"/>' % (f(x - 10 + random.uniform(-20, 20)), f(y + random.uniform(-26, 26))))
for k, v in roads.items():
    w = 15 if k != 'lane' else 10
    o.append('<path d="%s" fill="none" stroke="#8a6a3a" stroke-width="%s" stroke-linecap="round"/><path d="%s" fill="none" stroke="#efe2b8" stroke-width="%s" stroke-linecap="round"/>' % (spline(v), w, spline(v), w - 3.5))
# grounds
wd = spline(wall_c, True, 0.35); od = spline(orch_c, True, 0.3)
o.append('<path d="%s" fill="#cfdc9e"/><path d="%s" fill="#b6d089"/>' % (wd, od))
o.append('<path d="M448,430 L620,400 L760,404 L770,372 L640,356 L470,372Z" fill="#dccfa6" opacity=".9"/>')          # service yard, beaten earth
for k, v in inner.items():
    o.append('<path d="%s" fill="none" stroke="#efe2b8" stroke-width="%s" stroke-linecap="round"/>' % (spline(v), 12 if k in ('drive', 'court') else 7))
o.append('<path d="M%s Z" fill="url(#gm-gravel)" stroke="#a8996e" stroke-width="1.2"/>' % ' L'.join('%d,%d' % p for p in square))
o.append('<circle cx="372" cy="474" r="20" fill="url(#gm-cobble)" stroke="#8d8a80" stroke-width="0.8"/>')            # cobbled apron at the well
o.append('<rect x="632" y="494" width="116" height="44" rx="4" fill="#bcd690" stroke="#6f8a4a" stroke-width="0.7" stroke-dasharray="3 3"/>')  # chapel yard
for gy in range(556, 730, 22):
    for gx in range(650, 900, 22):
        p = (gx + random.uniform(-3, 3) + (11 if (gy // 22) % 2 else 0), gy + random.uniform(-3, 3))
        if inside(p, orch) and dline(p, orch + [orch[0]]) > 10 and dline(p, rd['orchard']) > 11:
            o.append('<circle cx="%s" cy="%s" r="%s" fill="%s" stroke="#1d4a31" stroke-width="0.7"/>' % (f(p[0]), f(p[1]), f(random.uniform(6.5, 8.5)), random.choice(['#5aa870', '#4f9f68', '#6ab07a'])))
# buildings
B = []
def bld(x, y, w, h, col, rot=0, ridge='h'):
    cx, cy = x + w / 2, y + h / 2
    r = ''
    if ridge == 'h': r = '<path d="M%s,%s h%s" stroke="%s" stroke-width="0.9" stroke-opacity=".7"/>' % (f(x + 3), f(cy), f(w - 6), INK)
    if ridge == 'v': r = '<path d="M%s,%s v%s" stroke="%s" stroke-width="0.9" stroke-opacity=".7"/>' % (f(cx), f(y + 3), f(h - 6), INK)
    return '<g transform="rotate(%s %s %s)"><rect x="%s" y="%s" width="%s" height="%s" fill="%s" stroke="%s" stroke-width="1.3"/>%s</g>' % (rot, f(cx), f(cy), f(x), f(y), f(w), f(h), col, INK, r)
def door(x, y, vertical=False):
    return '<rect x="%s" y="%s" width="%s" height="%s" fill="#5b3a1e" stroke="%s" stroke-width="0.6"/>' % (f(x - (1.5 if vertical else 5)), f(y - (5 if vertical else 1.5)), 3 if vertical else 10, 10 if vertical else 3, INK)
SLATE, SLATE2, TILE, THATCH, STONE = '#8b8f93', '#7d8388', '#b5583a', '#c9a36b', '#a39a8c'
B.append(bld(448, 430, 54, 80, SLATE, 0, 'v'))                 # the west range: the entrance front, facing the square (assumed)
B.append(bld(436, 458, 14, 24, STONE, 0, '') + door(436, 470, True))   # porch and the great door, to the square
B.append(bld(502, 446, 140, 46, SLATE))                        # the hall, running east
B.append(bld(642, 440, 56, 48, SLATE2))                        # the solar range (assumed link)
B.append(bld(696, 420, 110, 60, SLATE2))                       # the Keeper's wing, 110 by 60 feet
B.append(door(806, 450, True))                                 # the door to the wall, east end
B.append(bld(544, 404, 40, 44, SLATE, 0, 'v') + bld(530, 376, 70, 30, TILE))   # kitchen passage and kitchen (assumed)
B.append(bld(648, 502, 70, 26, STONE) + bld(716, 506, 22, 18, STONE, 0, '') + door(648, 515, True))  # chapel: nave, chancel east, west door
B.append('<path d="M704,480 v22" stroke="#7b6a5a" stroke-width="6"/><path d="M704,480 v22" stroke="#a39a8c" stroke-width="3.5"/>')   # sacristy passage
B.append(bld(330, 384, 86, 32, TILE) + door(373, 416))         # the School of the Way, its door to the square
B.append(bld(478, 318, 100, 38, THATCH, -4) + door(530, 356))  # barn, doors to the yard
B.append(bld(620, 318, 96, 28, '#93523a', 3) + door(668, 347)) # stable (assumed), to the yard
B.append(bld(742, 366, 34, 26, TILE, 14))                      # brewhouse (assumed)
B.append(bld(264, 448, 34, 46, STONE, 0, ''))                  # gatehouse tower over the road
B.append(bld(300, 500, 26, 18, TILE, 6) + door(313, 500))      # porter's lodge
B.append(bld(338, 530, 24, 17, THATCH, -14) + door(350, 530))  # Bren's cot, by the well
cots = [(376, 268, 86), (422, 272, 86), (378, 226, 84), (424, 230, 84), (384, 184, 80), (432, 190, 80), (394, 142, 76), (442, 150, 76), (406, 100, 72), (454, 108, 72), (420, 62, 70)]
for x, y, r in cots: B.append(bld(x - 13, y - 9, 26, 18, random.choice([THATCH, '#bf9a5f', '#d1ad76']), r))
o.append('<g filter="url(#gm-shadow)">' + ''.join(B) + '</g>')
o.append('<rect x="736" y="512" width="4" height="8" fill="#e2b44a" stroke="%s" stroke-width="0.6"/>' % INK)           # the newer window
# planned work: footings
for x, y in ((560, 190), (606, 186), (652, 182), (566, 144), (612, 140), (658, 136)):
    o.append('<rect x="%d" y="%d" width="26" height="18" fill="none" stroke="#7a5a2a" stroke-width="1.2" stroke-dasharray="3 2" transform="rotate(-5 %d %d)"/>' % (x, y, x + 13, y + 9))
o.append('<rect x="492" y="52" width="100" height="24" fill="none" stroke="#7a5a2a" stroke-width="1.3" stroke-dasharray="4 3" transform="rotate(-10 542 64)"/>')
o.append('<path d="M706,170 v-18" stroke="%s" stroke-width="1.6"/><circle cx="706" cy="150" r="2.2" fill="%s"/>' % (INK, INK))
# well, water-stair, wharf, boats
o.append('<circle cx="372" cy="474" r="7" fill="#7fc0d6" stroke="%s" stroke-width="1.8"/>' % INK)
for i in range(8): o.append('<path d="M%s,%s h14" stroke="%s" stroke-width="1.1"/>' % (f(794 + i * 1.6), f(730 + i * 6.4), INK))
o.append('<path d="M764,790 L870,776" stroke="#7b6a5a" stroke-width="9"/><path d="M764,790 L870,776" stroke="#c9a36b" stroke-width="6"/>')
for x, y, r in ((790, 802, -8), (836, 796, -8), (880, 792, -4)):
    o.append('<path d="M-12,0 q12,-8 24,0 q-12,8 -24,0Z" fill="#c9a36b" stroke="%s" stroke-width="0.9" transform="translate(%d,%d) rotate(%d)"/>' % (INK, x, y, r))
# trees: the wooded rise, the Keeper's wood, the north-west clump
T = []
for _ in range(4200):
    p = (random.uniform(30, W - 30), random.uniform(30, H - 30)); d = dgrounds(p)
    ring = (not in_grounds(p)) and 10 < d < 58 and random.random() < .75 and p[1] < 640
    wood = p[0] > 880 and p[1] < 430 and random.random() < .95
    nw = math.hypot(p[0] - 150, p[1] - 330) < 70 and random.random() < .8
    park = inside(p, wall) and d > 14 and random.random() < .12
    if not (ring or wood or nw or park): continue
    if any(dline(p, r) < 11 for r in rd.values()) or dline(p, river) < 50: continue
    if inside(p, wall) and (300 < p[0] < 440 and 370 < p[1] < 560 or 430 < p[0] < 815 and 300 < p[1] < 545): continue
    if 350 < p[0] < 480 and p[1] < 310: continue
    if 470 < p[0] < 815 and 60 < p[1] < 262: continue
    T.append((p, random.uniform(5.5, 9.5)))
for p, r in sorted(T, key=lambda t: t[0][1]):
    o.append('<circle cx="%s" cy="%s" r="%s" fill="%s" stroke="#1d4a31" stroke-width="0.7"/>' % (f(p[0]), f(p[1]), f(r), random.choice(['#4f9f68', '#3f8f5c', '#5aa870'])))
# walls and gates
o.append('<path d="%s" fill="none" stroke="%s" stroke-width="3.6"/><path d="%s" fill="none" stroke="#cfc7b4" stroke-width="1.8"/>' % (od, INK, od))
o.append('<path d="%s" fill="none" stroke="%s" stroke-width="7.5" stroke-linejoin="round"/><path d="%s" fill="none" stroke="#cfc7b4" stroke-width="4.4"/>' % (wd, INK, wd))
o.append('<rect x="392" y="308" width="16" height="12" fill="#efe2b8"/><rect x="792" y="720" width="16" height="12" fill="#efe2b8"/>')   # north postern, orchard water-gate
o.append('<g filter="url(#gm-shadow)">' + bld(264, 448, 34, 46, STONE, 0, '') + '</g><rect x="268" y="464" width="26" height="12" fill="#efe2b8" stroke="%s" stroke-width="0.6"/>' % INK)
# labels
def lab(t, x, y, size=13, st='', anchor='middle', fill=INK, rot=0, sp=0):
    return '<text x="%s" y="%s" font-size="%s" text-anchor="%s" fill="%s" letter-spacing="%s"%s%s transform="rotate(%s %s %s)">%s</text>' % (x, y, size, anchor, fill, sp, ' font-style="italic"' if 'i' in st else '', ' font-weight="600"' if 'b' in st else '', rot, x, y, t)
RED, BRN, BLU, GRN = '#8e2f22', '#6b3a1a', '#1f5a78', '#1d4a31'
L = [lab('The hall', 572, 474, 15, 'b'), lab("The Keeper's wing", 751, 455, 13.5, 'b'), lab('Chapel', 683, 552, 13, 'b'), lab('over the Undercroft', 683, 565, 10.5, 'i'),
 lab('THE SQUARE', 372, 448, 11.5, '', 'middle', RED, 0, 3), lab('the well', 372, 506, 10.5, 'i'), lab('School of the Way', 373, 378, 12.5, 'b'), lab("Bren's cot", 334, 556, 10.5, 'i', 'end'),
 lab('Gatehouse', 256, 440, 13, 'b', 'end'), lab("porter's lodge", 296, 534, 10.5, 'i', 'end'), lab('Barn', 528, 312, 13, 'b'), lab('Stable', 668, 310, 13, 'b'), lab('kitchen', 565, 370, 10.5, 'i'),
 lab('the great door', 428, 500, 10, 'i', 'end', BRN), lab('door to the wall', 818, 444, 10.5, 'i', 'start', BRN), lab('THE ORCHARD', 780, 640, 14, '', 'middle', GRN, -8, 4),
 lab('the water-stair', 786, 756, 11.5, 'i', 'end'), lab('wharf', 884, 770, 12, 'i', 'start', BLU), lab('THE COTS', 356, 200, 12, '', 'end', RED, -82, 3), lab('the lane', 420, 296, 10.5, 'i', 'start', BRN),
 lab('THE FALLOW', 690, 108, 13, '', 'middle', RED, -4, 4), lab('six footings', 692, 204, 11, 'i', 'start'), lab('the long-house, footings', 602, 52, 11, 'i', 'start'), lab('cord-post', 714, 154, 10.5, 'i', 'start'),
 lab('THE CEYNE', 1070, 838, 17, 'i', 'middle', BLU, 4, 6), lab("THE KEEPER'S WOOD", 1090, 230, 15, '', 'middle', GRN, 0, 4), lab("the road from Hob's Ford", 130, 440, 12.5, 'i', 'middle', BRN, 4),
 lab('the river road, to Wexbridge', 1090, 770, 12.5, 'i', 'middle', BRN, 5), lab('HOME FIELDS', 300, 700, 14, '', 'middle', RED, 0, 5), lab('THE NORTH FIELD', 190, 150, 14, '', 'middle', RED, 0, 5),
 lab('the yard', 620, 392, 10.5, 'i', 'middle', BRN)]
o.append('<g stroke="#ffffff" stroke-width="3.4" stroke-linejoin="round" paint-order="stroke" stroke-opacity=".85">%s</g>' % ''.join(L))
o.append('<g transform="translate(960,470)"><path d="M-8,-34 h300 q10,54 0,108 h-300 q-10,-54 0,-108Z" fill="#f1e6c6" stroke="%s" stroke-width="1.2"/><path d="M-2,-29 h288 q7,49 0,98 h-288 q-7,-49 0,-98Z" fill="none" stroke="%s" stroke-width=".5"/><text x="142" y="6" text-anchor="middle" font-size="34" font-weight="600" fill="%s" letter-spacing="5">GREYFALL</text><text x="142" y="24" text-anchor="middle" font-size="11" font-style="italic" fill="#5a4a30" letter-spacing="1.2">the seat of the House of Greystone, on the Ceyne</text><text x="142" y="40" text-anchor="middle" font-size="10.5" fill="#5a4a30" letter-spacing="1">as it stood on Day 200</text><g transform="translate(92,56)" fill="%s" font-size="10"><rect width="50" height="4"/><rect x="50" width="50" height="4" fill="#f1e6c6" stroke="%s" stroke-width=".7"/><text y="-3">0</text><text x="100" y="-3" text-anchor="middle">100 feet</text></g></g>' % (INK, INK, INK, INK, INK))
rose = ''.join('<path d="M0,-44 L5.5,0 L0,8 L-5.5,0Z" transform="rotate(%d)" fill="%s" stroke-width=".9"/>' % (a, INK if a % 180 == 0 else '#e9dcb8') for a in (0, 90, 180, 270))
o.append('<g transform="translate(1196,650)" stroke="%s" fill="none"><circle r="34" stroke-width="1" fill="#f1e6c6" fill-opacity=".7"/>%s<text y="-50" text-anchor="middle" font-size="16" fill="%s" stroke="none" font-weight="600">N</text></g>' % (INK, rose, INK))
o.append('</g><rect width="%d" height="%d" filter="url(#gm-wash)" pointer-events="none" opacity=".55"/>' % (W, H))
o.append('<rect x="14" y="14" width="%d" height="%d" fill="none" stroke="%s" stroke-width="3"/><rect x="26" y="26" width="%d" height="%d" fill="none" stroke="%s" stroke-width="1"/></svg>' % (W - 28, H - 28, INK, W - 52, H - 52, INK))
s = '\n'.join(o); open(sys.argv[1], 'w', encoding='utf-8').write(s); print(len(s))
