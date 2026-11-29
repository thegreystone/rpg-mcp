"""Builds the three example sheets as proposed-API payloads, renders them with atlas.py, runs the checks and
tests that edits stay local. Run:  python examples.py   (writes *.json and *.svg beside this file).

The coordinates were worked out in the session of 2026-11-28. Country: miles from Greyfall. Dunmore: yards from
the market. Manor: feet from the well. What is established and what is invented is marked per element.
"""
import json, math, os, tempfile
import atlas

HERE = os.path.dirname(os.path.abspath(__file__))
E, A, I = 'ESTABLISHED', 'ASSUMED', 'INVENTED'

# ---------------------------------------------------------------- country sheet (miles from Greyfall)
def country():
    g = {'__file__': os.path.join(tempfile.gettempdir(), 'region.py')}
    exec(open(os.path.join(HERE, '..', 'region.py'), encoding='utf-8').read(), g)
    P, R, SEA, coast = g['P'], g['R'], g['SEA'], g['coast']
    K = {6: 'greyfall', 7: 'crossed-keys', 8: 'wexbridge', 18: 'wexbridge', 10: 'wexbridge', 11: 'hollins-reach', 12: 'hobs-ford', 13: 'chalk-above-ram', 14: 'dunmore', 15: 'the-ram',
         16: 'ferry-house', 34: 'ferry-house', 17: 'brenn-house', 19: 'cold-hearth', 20: 'cawl', 21: 'dunsay', 22: 'halsmere', 23: 'sterncliff', 24: 'stone-cross', 25: 'caldmere', 35: 'caldmere',
         26: 'sedge-holm', 27: 'salters-row', 28: 'tarrants-fold', 29: 'narrows-ferry', 30: 'gullhead', 31: 'skerry-head', 32: 'burn-crossing', 33: 'old-quarries', 37: 'rudds-fold', 38: 'saltford'}
    PL = [(6, 'MANOR', 'Greyfall', {'rank': 1}), (7, 'INN', 'The Crossed Keys', {}), (18, 'TOWN', 'Wexbridge', {'population': 1800, 'facts': [{'on': 'ceyne'}, {'downstream_of': 'greyfall'}]}),
          (11, 'LANDMARK', 'Hollins Reach', {'rank': 5}), (12, 'FORD', "Hob's Ford", {'crosses': 'ceyne', 'facts': [{'upstream_of': 'greyfall'}]}), (13, 'LANDMARK', 'The Chalk above the Ram', {'label': {'show': False}}),
          (14, 'CITY', 'Dunmore', {'facts': [{'bearing_from': 'greyfall', 'direction': 'W'}]}), (15, 'INN', 'The Ram', {}), (34, 'RUIN', 'The ferry-house', {'rank': 5}), (17, 'LANDMARK', 'The Brenn house', {}),
          (19, 'BARROW', 'The Cold Hearth', {}), (20, 'TOWN', 'Cawl', {'facts': [{'coastal': True}]}), (21, 'TOWN', 'Dunsay', {'facts': [{'coastal': True}]}), (22, 'CITY', 'Halsmere', {'facts': [{'coastal': True}]}),
          (23, 'MANOR', 'Sterncliff', {'rank': 2}), (24, 'STONE', "The Stone Cross on the drovers' road", {'short_name': 'Stone Cross'}), (25, 'RUIN', 'Caldmere', {}), (26, 'HAMLET', 'Sedge Holm', {'facts': [{'within': 'weeping-fen'}]}),
          (27, 'VILLAGE', "Salter's Row", {}), (28, 'LANDMARK', "Tarrant's fold", {'rank': 5}), (29, 'VILLAGE', 'The Narrows ferry', {}), (30, 'VILLAGE', 'Gullhead', {}), (31, 'LANDMARK', 'Skerry Head', {}),
          (32, 'LANDMARK', 'The Burn-Crossing', {}), (33, 'QUARRY', 'The old quarries', {}), (37, 'LANDMARK', "Rudds' fold", {'rank': 5}), (38, 'FORD', 'Saltford', {'crosses': 'saltford-water'})]
    el = [dict({'key': K[n], 'kind': k, 'name': nm, 'location_ref': 'location:%d' % n, 'at': list(P[n]), 'origin': E}, **x) for n, k, nm, x in PL]
    el.append({'key': 'wexbridge-town', 'kind': 'VILLAGE', 'name': 'Wexbridge town', 'location_ref': 'location:8', 'at': list(P[8]), 'origin': E, 'facts': [{'same_as': 'wexbridge'}]})
    el.append({'key': 'last-stone', 'kind': 'STONE', 'name': 'The Last Stone', 'at': [-7, 33], 'origin': E})
    R = dict(R)
    R[10] = [6, 11]; R[7] = [6, 11, (5.6, -4.6), 7]; R[5] = [7, (10.4, -11.4), 18]
    R[37] = [6, 11, (5.6, -4.6), 7, (10.4, -11.4), 18, (16.4, -20), (16.3, -24), 29]
    R[24] = [20, (44.5, -23.5), (46.2, -11.5), (47, -9.6), (50, -13), (54.5, -23), (59, -27.2), 21]
    for n, seq in R.items():
        if n in (8, 21, 47, 17, 50, 51): continue
        el.append({'key': 'road-%d' % n, 'kind': 'ROAD', 'connection_ref': 'connection:%d' % n, 'origin': E, 'via': [K[i] if isinstance(i, int) else list(i) for i in seq]})
    for n, seq in SEA.items():
        if n != 38: el.append({'key': 'lane-%d' % n, 'kind': 'SEA_LANE', 'connection_ref': 'connection:%d' % n, 'origin': E, 'via': [K[i] if isinstance(i, int) else list(i) for i in seq]})
    el.append({'key': 'moor-road', 'kind': 'TRACK', 'name': 'the old moor road', 'origin': E, 'via': ['brenn-house', [-3.6, 18], [-6.4, 27], 'last-stone', [-6.6, 43]]})
    el.append({'key': 'south-coast', 'kind': 'COAST', 'land_has': 'greyfall', 'origin': A, 'path': [list(p) for p in coast[:-3]]})
    el.append({'key': 'southland', 'kind': 'ISLAND', 'origin': A, 'outline': [[-25, -39], [-26.5, -35], [-24, -33], [-18, -32.5], [-12, -30], [-6, -31], [0, -29.4], [1, -28.9], [4, -30.2], [8, -29.4], [10, -28.6], [13, -29.6],
        [15.5, -27.9], [17, -28.4], [22, -29.5], [25, -31.5], [28, -32], [32, -34], [31, -36], [33, -39], [27, -42], [24, -45.5], [18, -47], [13, -47.5], [6, -51], [1, -51.5], [-6, -55], [-12, -54.5], [-16, -56], [-21, -53],
        [-21.4, -50.4], [-24, -48], [-23, -46], [-26, -42]]})
    el.append({'key': 'ceyne', 'kind': 'RIVER', 'name': 'The Ceyne', 'origin': E, 'label': {'along': .12},
               'path': [[6, 43], [5, 34], [6.2, 26], [5.6, 20], [3.6, 14.6], [2, 10], [0.5, 6], [-0.2, 3], [0, 0], [1.6, -1.3], [2.4, -1.8], [5, -5.2], [8.5, -9.6], [12, -13.6], [14, -16], [15.6, -20], [15.3, -24], [15.8, -26.8]]})
    el.append({'key': 'saltford-water', 'kind': 'STREAM', 'origin': I, 'path': [[-13, 13], [-11, 7], [-10, 2], [-6, -4], [2, -8.4], [8.5, -9.6]]})
    for i, st in enumerate(([(-28, 8), (-24, 0), (-17, -9), (-12, -17), (-10, -24.2)], [(46, 14), (41, 7), (42, -2), (44.2, -9.5)], [(21, -1), (16, -7), (12.2, -13.4)], [(-6, -46), (-3, -39), (2, -33), (4, -30.1)],
                           [(60, 9), (64, -1), (69, -9), (72.4, -15)], [(34, 22), (30, 16), (22, 12.5), (14, 12.8)], [(-36, 12), (-33, 2), (-36, -10), (-33, -21.8)], [(-10, -45), (-14, -50), (-13, -54.4)])):
        el.append({'key': 'stream-%d' % i, 'kind': 'STREAM', 'origin': I, 'path': [list(p) for p in st]})
    el.append({'key': 'weeping-fen', 'kind': 'MARSH', 'name': 'The Weeping Fen', 'origin': E, 'label': {'at': [10, 30], 'size': 17},
               'outline': [[-3, 13], [4, 12], [12, 13], [20, 16], [24, 24], [22, 34], [24, 43], [-8, 43], [-6, 30], [-5, 20]]})
    el.append({'key': 'the-chalk', 'kind': 'HILLS', 'name': 'The Chalk', 'origin': E, 'label': {'at': [-10.5, 24.5], 'rotate': -62},
               'outline': [[-16, 26], [-15.5, 15], [-12, 12], [-7, 8], [-5, 2], [-2, 2.5], [-1.5, 5], [-4, 12], [-5.5, 19], [-6, 26], [-11, 30]]})
    el.append({'key': 'high-moors', 'kind': 'MOOR', 'name': 'The high moors', 'origin': E, 'label': {'at': [-30, 38.4], 'size': 16}, 'outline': [[-45, 34], [-20, 31], [-8.5, 36], [-8.5, 43], [-45, 43]]})
    el.append({'key': 'saltmarsh', 'kind': 'MARSH', 'origin': E, 'outline': [[71, -4], [75.3, -6], [76.2, 0], [72, 2]]})
    el.append({'key': 'salt-flats', 'kind': 'SALT_FLAT', 'origin': E, 'outline': [[11, -21.5], [21, -21], [26, -24.6], [15, -26.3]]})
    el.append({'key': 'quarry-hills', 'kind': 'HILLS', 'origin': A, 'outline': [[64, 3], [70, 2], [73, 8], [70, 13], [63, 10]]})
    el.append({'key': 'keepers-wood', 'kind': 'FOREST', 'location_ref': 'location:36', 'origin': E, 'blob': {'center': [1.7, 1.6], 'size': [2.4, 2]}})
    W = [((18, -4), 22, 14, 20), ((10, -41), 22, 13, 15), ((-28, 4), 7, 4, 20), ((-35, -10), 6, 3, -10), ((-20, -14), 5, 3, 30), ((36, 24), 8, 5, 10), ((54, 27), 6, 4, -20), ((60, -16), 5, 3.5, 40), ((31, -17), 4, 2.4, 0),
         ((-2, -17), 5, 2.8, -30), ((50, 2), 4, 3, 0), ((30, 34), 6, 3.5, 15), ((-31, 22), 5, 3, 0), ((66, 24), 4, 6, 0), ((-12, -45), 5, 2.6, 30), ((-16, -36.5), 4, 2.4, -15), ((7, 10), 2.2, 1.5, 20), ((-9, -6), 2.6, 1.6, 0), ((22, 12), 3, 1.8, -20)]
    for i, (c, rx, ry, rot) in enumerate(W):
        k = 1.0 if i < 2 else 3.2
        el.append({'key': 'wood-%d' % i, 'kind': 'FOREST', 'origin': I, 'blob': {'center': list(c), 'size': [rx * k, ry * k], 'rotate': -rot}})
    for i, (c, rx, ry, rot) in enumerate((((46, 15), 12, 3.6, -8), ((-31, -3), 8, 3, 40), ((63, -9), 6, 3, 60), ((-7, -47), 14, 3.4, 24), ((19, -32.5), 5, 1.6, 8), ((-38, 14), 5, 8, 10), ((24, -14), 5, 2, -35), ((58, 16), 7, 2.6, 20), ((8, -22), 4, 1.6, 10))):
        el.append({'key': 'downs-%d' % i, 'kind': 'HILLS', 'origin': I, 'blob': {'center': list(c), 'size': [rx * 2, ry * 2], 'rotate': -rot}})
    for i, (c, rx, ry) in enumerate((((-38, 39), 6, 3), ((-22, 37.5), 7, 2.6))): el.append({'key': 'peaks-%d' % i, 'kind': 'MOUNTAINS', 'origin': I, 'blob': {'center': list(c), 'size': [rx * 2, ry * 2]}})
    for i, (c, w, h) in enumerate((((-1, -2.5), 8, 5), ((15, -13), 8, 6), ((-21, 14), 7, 5), ((72, 4), 7, 8), ((42, -22), 6, 4), ((64, -27), 6, 4), ((44, -7), 5, 4), ((-17, -48), 5, 4), ((6, -4), 6, 4), ((28, 6), 5, 4))):
        el.append({'key': 'farms-%d' % i, 'kind': 'FARMLAND', 'origin': I, 'blob': {'center': list(c), 'size': [w, h]}})
    el.append({'key': 'the-narrows', 'kind': 'REGION', 'name': 'The Narrows', 'water': True, 'origin': E, 'at': [29, -28.4], 'label': {'size': 11}})
    return {'sheet': {'location_ref': 'location:6', 'scale': 'COUNTRY', 'unit': 'MILE', 'origin': 'location:6', 'extent': {'west': -45, 'east': 85, 'south': -62, 'north': 43},
                      'title': {'text': 'Greyfall & the Ceyne Country', 'subtitle': 'as it is known to the House, in the first year', 'position': 'TOP_RIGHT'}}, 'elements': el}

# ---------------------------------------------------------------- Dunmore (yards from the market)
def dunmore():
    Y = 1.54
    def U(p): return [round((p[0] - 628) * Y), round((332 - p[1]) * Y)]
    def rc(x, y, w, h, rot=0): return {'center': U((x + w / 2, y + h / 2)), 'size': [round(w * Y), round(h * Y)], 'rotate': rot}
    el = [{'key': 'river', 'kind': 'RIVER', 'name': 'the river', 'width': 46, 'origin': E, 'path': [U(p) for p in [(-30, 150), (100, 290), (182, 440), (196, 580), (150, 720), (60, 860), (-30, 990)]]},
          {'key': 'wall', 'kind': 'WALL', 'towers': True, 'origin': E, 'outline': [U(p) for p in [(640, 160), (800, 178), (940, 250), (1030, 360), (1052, 470), (1030, 590), (950, 700), (820, 770), (660, 792), (500, 770), (370, 700), (290, 600), (250, 480), (270, 360), (350, 250), (480, 185)]]},
          {'key': 'sheep-gate', 'kind': 'GATE', 'name': 'Sheep Gate', 'wall': 'wall', 'at': U((640, 160)), 'rank': 3, 'origin': E},
          {'key': 'bishops-gate', 'kind': 'GATE', 'name': "Bishop's Gate", 'wall': 'wall', 'at': U((1052, 470)), 'rank': 3, 'origin': E},
          {'key': 'south-gate', 'kind': 'GATE', 'name': 'South Gate', 'wall': 'wall', 'at': U((660, 792)), 'rank': 3, 'origin': I},
          {'key': 'west-gate', 'kind': 'GATE', 'wall': 'wall', 'at': U((250, 480)), 'origin': I},
          {'key': 'west-bridge', 'kind': 'BRIDGE', 'name': 'West Bridge', 'crosses': 'river', 'at': U((192, 478)), 'rank': 3, 'origin': I},
          {'key': 'drove', 'kind': 'ROAD', 'name': "the drovers' way", 'origin': E, 'via': ['sheep-gate'] + [U(p) for p in [(650, 90), (700, 30), (760, -20)]]},
          {'key': 'east-road', 'kind': 'ROAD', 'origin': A, 'via': ['bishops-gate'] + [U(p) for p in [(1140, 462), (1230, 440), (1330, 430)]]},
          {'key': 'wexbridge-road', 'kind': 'ROAD', 'name': 'the Wexbridge road', 'origin': E, 'label': {'along': .75}, 'via': ['south-gate'] + [U(p) for p in [(664, 836), (740, 876), (850, 910), (1000, 990)]]},
          {'key': 'south-road', 'kind': 'ROAD', 'name': 'the south road', 'origin': E, 'label': {'along': .8}, 'via': ['south-gate'] + [U(p) for p in [(664, 836), (650, 900), (610, 990)]]},
          {'key': 'bridge-road', 'kind': 'ROAD', 'origin': I, 'via': ['west-gate', 'west-bridge'] + [U(p) for p in [(60, 500), (-30, 505)]]},
          {'key': 'close', 'kind': 'PRECINCT', 'name': 'The Close', 'walled': True, 'origin': E, 'label': {'at': U((934, 632))}, 'outline': [U(p) for p in [(832, 372), (930, 352), (1022, 384), (1040, 470), (1020, 580), (930, 600), (836, 586), (826, 470)]]},
          {'key': 'market', 'kind': 'SQUARE', 'name': 'Market', 'origin': E, 'outline': [U(p) for p in [(566, 292), (682, 286), (690, 372), (572, 380)]], 'label': {'at': U((628, 312))}},
          {'key': 'low-town', 'kind': 'DISTRICT', 'name': 'Low Town', 'density': 'HIGH', 'origin': I, 'label': {'at': U((420, 380))}, 'outline': [U(p) for p in [(230, 140), (640, 140), (640, 810), (230, 810)]]},
          {'key': 'high-town', 'kind': 'DISTRICT', 'name': 'High Town', 'density': 'MEDIUM', 'origin': I, 'label': {'at': U((800, 252))}, 'outline': [U(p) for p in [(640, 140), (1070, 140), (1070, 810), (640, 810)]]}]
    main = {'north-street': ['sheep-gate', (634, 230), (628, 290)], 'south-street': [(630, 380), (636, 470), (648, 600), (656, 700), 'south-gate'], 'high-street': [(690, 340), (750, 384), (826, 470)],
            'bridge-street': ['west-gate', (372, 470), (500, 440), (600, 404), (632, 420)], 'chancery-row': [(648, 600), (720, 610), (790, 622), (838, 600)]}
    names = {'high-street': 'High Street', 'bridge-street': 'Bridge Street', 'chancery-row': 'Chancery Row'}
    for k, v in main.items():
        el.append(dict({'key': k, 'kind': 'STREET', 'rank': 1, 'origin': E if k == 'chancery-row' else I, 'via': [i if isinstance(i, str) else U(i) for i in v]}, **({'name': names[k]} if k in names else {})))
    lanes = [[(400, 300), (480, 262), (566, 300)], [(430, 620), (520, 682), (640, 706), (780, 694), (900, 640)], [(700, 222), (790, 262), (870, 300), (930, 348)], [(330, 400), (350, 540), (440, 640)], [(480, 262), (470, 360), (500, 440)],
             [(500, 440), (520, 560), (520, 682)], [(750, 384), (740, 500), (720, 610)], [(690, 300), (780, 300), (870, 300)], [(372, 470), (440, 540), (520, 560)], [(640, 706), (560, 740), (500, 770)], [(780, 694), (800, 740)],
             [(634, 230), (540, 232), (480, 262)], [(634, 230), (700, 222)], [(400, 300), (330, 400)], [(636, 470), (740, 500)], [(520, 560), (636, 540)], [(790, 622), (780, 694)], [(900, 640), (950, 700)], [(566, 300), (500, 340), (470, 360)]]
    for i, v in enumerate(lanes): el.append({'key': 'lane-%d' % i, 'kind': 'STREET', 'rank': 2, 'origin': I, 'via': [U(p) for p in v]})
    el += [{'key': 'cathedral', 'kind': 'BUILDING', 'use': 'CATHEDRAL', 'name': 'Cathedral', 'roof': 'LEAD', 'rank': 2, 'origin': E, 'parts': [rc(872, 444, 118, 30), rc(906, 420, 28, 78), rc(960, 450, 26, 18)]},
           {'key': 'chapter-house', 'kind': 'BUILDING', 'use': 'OTHER', 'name': 'Chapter house', 'roof': 'STONE', 'origin': E, 'rect': rc(946, 514, 28, 28, 45)},
           {'key': 'palace', 'kind': 'BUILDING', 'use': 'HALL', 'name': "Bishop's Palace", 'roof': 'TILE', 'origin': E, 'parts': [rc(880, 556, 78, 24), rc(880, 540, 22, 18), rc(934, 566, 20, 22)]},
           {'key': 'deans-house', 'kind': 'BUILDING', 'use': 'HOUSE', 'name': "Dean's house", 'roof': 'TILE', 'origin': E, 'rect': rc(856, 392, 40, 20, -8)},
           {'key': 'market-hall', 'kind': 'BUILDING', 'use': 'HALL', 'roof': 'THATCH', 'origin': I, 'rect': rc(596, 322, 46, 22)},
           {'key': 'posting-house', 'kind': 'BUILDING', 'use': 'INN', 'name': 'The posting-house', 'roof': 'TILE', 'rank': 3, 'origin': E, 'rect': rc(712, 846, 46, 18, 24)},
           {'key': 'wheatsheaf', 'kind': 'BUILDING', 'use': 'INN', 'name': 'The Wheatsheaf', 'roof': 'TILE', 'origin': E, 'rect': rc(676, 892, 34, 18, 24)}]
    for i, (c, w, h) in enumerate((((200, 110), 330, 190), ((1010, 130), 420, 210), ((1180, 640), 240, 520), ((880, 880), 420, 150), ((380, 880), 420, 150), ((40, 760), 60, 300))):
        el.append({'key': 'fields-%d' % i, 'kind': 'FARMLAND', 'origin': I, 'blob': {'center': U(c), 'size': [round(w * Y), round(h * Y)]}})
    for i, (c, w, h) in enumerate((((1210, 250), 110, 120), ((120, 880), 150, 110), ((560, 60), 90, 50))):
        el.append({'key': 'copse-%d' % i, 'kind': 'FOREST', 'density': 'LOW', 'origin': I, 'blob': {'center': U(c), 'size': [round(w * Y), round(h * Y)]}})
    return {'sheet': {'location_ref': 'location:14', 'scale': 'SETTLEMENT', 'unit': 'YARD', 'origin': 'market', 'extent': {'west': U((0, 0))[0], 'east': U((1300, 0))[0], 'north': U((0, 0))[1], 'south': U((0, 960))[1]},
                      'title': {'text': 'DUNMORE', 'subtitle': 'the cathedral city of the western chalk', 'position': 'AUTO'}}, 'elements': el}

# ---------------------------------------------------------------- Greyfall Manor (feet from the well)
def manor():
    def U(p): return [p[0] - 372, 474 - p[1]]
    def rc(x, y, w, h, rot=0): return {'center': U((x + w / 2, y + h / 2)), 'size': [w, h], 'rotate': rot}
    el = [{'key': 'ceyne', 'kind': 'RIVER', 'name': 'The Ceyne', 'width': 80, 'origin': E, 'label': {'along': .82}, 'facts': [{'side_of': 'hall', 'side': 'S'}],
           'path': [U(p) for p in [(-40, 792), (200, 832), (420, 872), (640, 858), (860, 822), (1080, 832), (1340, 892)]]},
          {'key': 'wall', 'kind': 'WALL', 'origin': E, 'outline': [U(p) for p in [(290, 470), (296, 398), (346, 338), (400, 314), (470, 300), (600, 290), (720, 302), (788, 356), (806, 450), (812, 530), (640, 546), (520, 600), (400, 598), (330, 562), (294, 522)]]},
          {'key': 'gate', 'kind': 'GATE', 'wall': 'wall', 'at': U((290, 470)), 'origin': E}, {'key': 'north-postern', 'kind': 'GATE', 'wall': 'wall', 'at': U((400, 314)), 'origin': A},
          {'key': 'ford-road', 'kind': 'ROAD', 'name': "the road from Hob's Ford", 'origin': E, 'label': {'along': .7}, 'via': ['gate'] + [U(p) for p in [(230, 466), (120, 452), (-40, 440)]]},
          {'key': 'river-road', 'kind': 'ROAD', 'name': 'the river road, to Wexbridge', 'origin': A, 'label': {'along': .8}, 'via': ['gate'] + [U(p) for p in [(262, 500), (258, 548), (300, 652), (430, 742), (640, 772), (830, 762), (1000, 774), (1340, 822)]]},
          {'key': 'cots-lane', 'kind': 'ROAD', 'origin': E, 'via': ['north-postern'] + [U(p) for p in [(398, 250), (414, 160), (444, 60), (470, -30)]]},
          {'key': 'orchard', 'kind': 'ORCHARD', 'name': 'The orchard', 'walled': True, 'origin': E, 'outline': [U(p) for p in [(640, 546), (812, 530), (902, 596), (886, 694), (800, 726), (700, 716), (648, 668)]]},
          {'key': 'square', 'kind': 'SQUARE', 'name': 'The Square', 'origin': E, 'label': {'at': U((372, 448)), 'size': 11}, 'outline': [U(p) for p in [(316, 432), (424, 426), (430, 514), (320, 520)]]},
          {'key': 'service-yard', 'kind': 'YARD', 'origin': A, 'curve': 'STRAIGHT', 'outline': [U(p) for p in [(448, 430), (620, 400), (760, 404), (770, 372), (640, 356), (470, 372)]]},
          {'key': 'fallow', 'kind': 'YARD', 'origin': E, 'curve': 'STRAIGHT', 'outline': [U(p) for p in [(470, 262), (800, 240), (812, 70), (480, 84)]]},
          {'key': 'well', 'kind': 'LANDMARK', 'name': 'the well', 'at': [0, 0], 'rank': 5, 'origin': E}]
    for k, r, v in (('drive', 2, [(290, 470), (318, 472)]), ('to-lane', 3, [(410, 428), (414, 372), (402, 314)]), ('court', 2, [(424, 470), (448, 470)]), ('yard-path', 3, [(430, 440), (470, 396), (540, 376), (640, 372), (730, 380)]),
                    ('orchard-walk', 3, [(720, 548), (750, 620), (790, 690), (800, 726)]), ('water-stair', 3, [(800, 726), (812, 782)])):
        el.append({'key': k, 'kind': 'STREET', 'rank': r, 'origin': E if k == 'water-stair' else A, 'via': [U(p) for p in v]})
    B = [('hall', 'HALL', 'The hall', 'SLATE', E, [rc(448, 430, 54, 80), rc(436, 458, 14, 24), rc(502, 446, 140, 46), rc(642, 440, 56, 48)], {'rank': 2, 'facts': [{'faces': 'square'}]}),
         ('keepers-wing', 'HALL', "The Keeper's wing", 'SLATE', E, [rc(696, 420, 110, 60)], {'rank': 2, 'facts': [{'size': [110, 60]}], 'sources': ['map:1']}),
         ('kitchen', 'KITCHEN', 'kitchen', 'TILE', A, [rc(544, 404, 40, 44), rc(530, 376, 70, 30)], {'rank': 5}), ('chapel', 'CHAPEL', 'Chapel', 'STONE', E, [rc(648, 502, 70, 26), rc(716, 506, 22, 18)], {'rank': 3}),
         ('school', 'SCHOOL', 'School of the Way', 'TILE', E, [rc(330, 384, 86, 32, -6)], {'rank': 3, 'facts': [{'faces': 'square'}]}), ('barn', 'BARN', 'Barn', 'THATCH', E, [rc(478, 318, 100, 38, -4)], {'rank': 3}),
         ('stable', 'STABLE', 'Stable', 'SHINGLE', A, [rc(620, 318, 96, 28, 3)], {'rank': 3}), ('brewhouse', 'OTHER', None, 'TILE', A, [rc(742, 366, 34, 26, 14)], {}),
         ('gatehouse', 'GATEHOUSE', 'Gatehouse', 'STONE', E, [rc(264, 448, 34, 46)], {'rank': 3}), ('lodge', 'HOUSE', "porter's lodge", 'TILE', E, [rc(300, 500, 26, 18, 6)], {'rank': 5}),
         ('brens-cot', 'COT', "Bren's cot", 'THATCH', E, [rc(338, 530, 24, 17, -14)], {'rank': 5})]
    for k, use, nm, roof, org, parts, x in B: el.append(dict({'key': k, 'kind': 'BUILDING', 'use': use, 'roof': roof, 'origin': org, 'parts': parts}, **dict(x, **({'name': nm} if nm else {}))))
    for i, (x, y, r) in enumerate([(376, 268, 86), (422, 272, 86), (378, 226, 84), (424, 230, 84), (384, 184, 80), (432, 190, 80), (394, 142, 76), (442, 150, 76), (406, 100, 72), (454, 108, 72), (420, 62, 70)]):
        el.append({'key': 'cot-%d' % (i + 1), 'kind': 'BUILDING', 'use': 'COT', 'roof': 'THATCH', 'origin': E, 'rect': rc(x - 13, y - 9, 26, 18, r)})
    for i, (x, y) in enumerate(((560, 190), (606, 186), (652, 182), (566, 144), (612, 140), (658, 136))):
        el.append({'key': 'new-cot-%d' % (i + 1), 'kind': 'BUILDING', 'use': 'COT', 'roof': 'THATCH', 'status': 'FOOTINGS', 'since': 'Day 184', 'due': 'Martinmas', 'origin': E, 'rect': rc(x, y, 26, 18, -5)})
    el.append({'key': 'long-house', 'kind': 'BUILDING', 'use': 'HOUSE', 'name': 'the long-house', 'status': 'FOOTINGS', 'since': 'Day 200', 'rank': 5, 'origin': E, 'rect': rc(492, 52, 100, 24, -10)})
    el += [{'key': 'keepers-wood', 'kind': 'FOREST', 'name': "The Keeper's wood", 'origin': E, 'label': {'at': U((1090, 230)), 'size': 15}, 'outline': [U(p) for p in [(880, 20), (1280, 20), (1280, 430), (990, 440), (880, 330)]]},
           {'key': 'nw-clump', 'kind': 'FOREST', 'origin': A, 'blob': {'center': U((150, 330)), 'size': [150, 130]}},
           {'key': 'rise-n', 'kind': 'FOREST', 'density': 'LOW', 'origin': E, 'blob': {'center': U((600, 262)), 'size': [330, 50]}}, {'key': 'rise-e', 'kind': 'FOREST', 'density': 'LOW', 'origin': E, 'blob': {'center': U((850, 430)), 'size': [70, 190]}},
           {'key': 'rise-s', 'kind': 'FOREST', 'density': 'LOW', 'origin': E, 'blob': {'center': U((450, 640)), 'size': [330, 70]}}, {'key': 'rise-w', 'kind': 'FOREST', 'density': 'LOW', 'origin': E, 'blob': {'center': U((258, 390)), 'size': [60, 130]}},
           {'key': 'home-fields', 'kind': 'FARMLAND', 'origin': E, 'outline': [U(p) for p in [(30, 560), (240, 560), (290, 680), (440, 770), (660, 800), (660, 940), (30, 940)]]},
           {'key': 'north-field', 'kind': 'FARMLAND', 'origin': E, 'outline': [U(p) for p in [(30, 30), (360, 30), (360, 250), (240, 400), (30, 400)]]},
           {'key': 'east-fields', 'kind': 'FARMLAND', 'origin': I, 'outline': [U(p) for p in [(930, 470), (1280, 470), (1280, 740), (930, 740)]]},
           {'key': 'lbl-home', 'kind': 'REGION', 'name': 'Home fields', 'at': U((240, 716)), 'origin': E}, {'key': 'lbl-north', 'kind': 'REGION', 'name': 'The north field', 'at': U((180, 150)), 'origin': E},
           {'key': 'lbl-fallow', 'kind': 'REGION', 'name': 'The fallow', 'at': U((690, 110)), 'origin': E}, {'key': 'lbl-cots', 'kind': 'REGION', 'name': 'The cots', 'at': U((330, 190)), 'origin': E, 'label': {'rotate': -80, 'size': 12}}]
    return {'sheet': {'location_ref': 'location:6', 'scale': 'SITE', 'unit': 'FOOT', 'origin': 'well', 'extent': {'west': -372, 'east': 928, 'north': 474, 'south': -486},
                      'title': {'text': 'GREYFALL', 'subtitle': 'the seat of the House of Greystone · as it stood on Day 200', 'position': 'AUTO'}}, 'elements': el}

def save(name, spec):
    json.dump(spec, open(os.path.join(HERE, name + '.json'), 'w', encoding='utf-8'), ensure_ascii=False, separators=(',', ':'))
    a, svg = atlas.render(spec, os.path.join(HERE, name + '.svg'))
    print('%-16s %3d elements  payload %6d chars  svg %7d bytes  labels dropped %s' % (name, len(spec['elements']), len(json.dumps(spec['elements'], separators=(',', ':'))), len(svg), a.dropped))
    return a

def diff(before, after, centre, unit_per_px):
    b = {h[7]: h for h in before.houses}; a = {h[7]: h for h in after.houses}
    gone = [b[i] for i in b if i not in a]; new = [a[i] for i in a if i not in b]; moved = [i for i in a if i in b and (a[i][0], a[i][1]) != (b[i][0], b[i][1])]
    far = max([math.hypot(h[0] - centre[0], h[1] - centre[1]) for h in gone + new] or [0])
    return 'houses %d -> %d; removed %d, added %d, moved %d; furthest change %.0f px (%.0f units) from the edit' % (len(b), len(a), len(gone), len(new), len(moved), far, far * unit_per_px)

if __name__ == '__main__':
    c = country(); d = dunmore(); m = manor()
    ac = save('greyfall-country', c); ad = save('dunmore', d); am = save('greyfall-manor', m)
    print('\nchecks on the sheets as given:')
    for nm, a in (('country', ac), ('dunmore', ad), ('manor', am)):
        for x in a.check(): print('  ', nm, x[0], '-', x[3])
    print('\nchecks on deliberately broken variants:')
    bad = json.loads(json.dumps(c)); [e.pop('facts') for e in bad['elements'] if e['key'] == 'wexbridge-town']
    [e.update(via=['cawl', [47, -24.5], [52.5, -25.5], [59, -27.5], 'dunsay']) for e in bad['elements'] if e['key'] == 'road-24']
    bad['elements'].append({'key': 'ghost', 'kind': 'VILLAGE', 'name': 'Ghost', 'at': [40, -40]})
    bad['elements'].append({'key': 'bad-road', 'kind': 'ROAD', 'name': 'a road across the Ceyne', 'via': ['rudds-fold', 'brenn-house']})
    for x in atlas.render(bad)[0].check():
        if not x[0].startswith('LABEL'): print('   country', x[0], '-', x[3])
    bad = json.loads(json.dumps(m))
    for e in bad['elements']:
        if e['key'] == 'ceyne': e['path'] = [[658, 514], [680, 294], [718, 74], [690, -126], [608, -316], [528, -526]]   # the river down the east side, as in the first manor plan
    for x in atlas.render(bad)[0].check(): print('   manor  ', x[0], '-', x[3])
    print('\nedits to Dunmore:')
    Y = 1.54
    def U(p): return [round((p[0] - 628) * Y), round((332 - p[1]) * Y)]
    def rc(x, y, w, h, rot=0): return {'center': U((x + w / 2, y + h / 2)), 'size': [round(w * Y), round(h * Y)], 'rotate': rot}
    d2 = json.loads(json.dumps(d))
    d2['elements'] += [{'key': 'churchyard', 'kind': 'GREEN', 'origin': I, 'curve': 'STRAIGHT', 'outline': [U(p) for p in [(372, 536), (486, 524), (494, 596), (380, 608)]]},
                       {'key': 'st-aldhelm', 'kind': 'BUILDING', 'use': 'CHURCH', 'name': 'New church', 'roof': 'LEAD', 'rank': 3, 'origin': I, 'since': 'Day 230',
                        'parts': [rc(388, 556, 86, 26, -6), rc(404, 541, 24, 56, -6), rc(462, 552, 20, 30, -6)]}]
    ad2 = save('dunmore-with-church', d2)
    print('   add a church and churchyard (2 elements, %d chars):' % len(json.dumps(d2['elements'][-2:], separators=(',', ':'))), diff(ad, ad2, ad2.px(U((432, 566))), 1 / ad.k))
    d3 = json.loads(json.dumps(d2)); d3['elements'].append({'key': 'new-lane', 'kind': 'STREET', 'rank': 2, 'origin': I, 'via': [U(p) for p in [(740, 500), (800, 520), (826, 560)]]})
    ad3 = save('dunmore-with-lane', d3); print('   then add a lane (1 element):', diff(ad2, ad3, ad3.px(U((790, 520))), 1 / ad.k))
    d4 = json.loads(json.dumps(d3)); [e.update(density='LOW') for e in d4['elements'] if e['key'] == 'high-town']
    ad4 = save('dunmore-thinned', d4); print('   then set High Town to LOW density (1 field):', diff(ad3, ad4, ad4.px(U((850, 475))), 1 / ad.k))
    win = {'west': U((330, 0))[0], 'east': U((560, 0))[0], 'north': U((0, 480))[1], 'south': U((0, 650))[1]}
    atlas.render(d, os.path.join(HERE, 'dunmore-zoom-before.svg'), window=win); atlas.render(d2, os.path.join(HERE, 'dunmore-zoom-after.svg'), window=win)
    c2 = json.loads(json.dumps(c)); [e['blob'].update(size=[30, 18]) for e in c2['elements'] if e['key'] == 'wood-0']
    a1 = atlas.render(c)[1]; a2 = atlas.render(c2)[1]
    l1 = set(a1.split('\n')); l2 = set(a2.split('\n')); print('\ncountry: enlarging one wood changes %d of %d SVG lines' % (len(l2 - l1), len(l2)))
