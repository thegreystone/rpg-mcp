import json,math,random
OX,OY,W,H=45,62,130,105
def ft(p): return [int(round((p[0]+OX)*5280/100.0))*100,int(round((p[1]+OY)*5280/100.0))*100]
P={6:(0,0),7:(7,-7),8:(14,-16),18:(14,-16),10:(14,-16),11:(2.4,-1.8),12:(0.5,6),13:(-12,20),14:(-18.5,17.5),15:(-12.8,19.3),
16:(1.6,-1.1),34:(1.6,-1.1),17:(3,14),19:(-7.5,22),20:(42,-25),21:(66,-30),22:(76,2),23:(-20,-50),24:(30,8),25:(16.4,-28.2),35:(16.4,-28.2),
26:(7,19),27:(44,-10),28:(-15,18.6),29:(16,-27),30:(10,-29.2),31:(1,-30),32:(-9,-38),33:(69,6),36:(1.5,1.5),37:(-3,2.8),38:(-10,2)}
random.seed(200)
def wig(pts,amp=0.07,minseg=4):
    out=[pts[0]]
    for a,b in zip(pts,pts[1:]):
        d=math.hypot(b[0]-a[0],b[1]-a[1])
        if d>=minseg:
            n=2 if d>12 else 1
            for i in range(1,n+1):
                t=i/(n+1); o=random.uniform(-amp,amp)*d
                out.append((a[0]+(b[0]-a[0])*t-(b[1]-a[1])/d*o, a[1]+(b[1]-a[1])*t+(b[0]-a[0])/d*o))
        out.append(b)
    return out
R={5:[7,(10,-11),8],7:[6,(3,-3.2),7],8:[7,(10.4,-11.4),10],10:[6,(1.2,-0.7),11],11:[6,(-0.6,3),12],13:[6,(-4,6),(-8,13),13],
14:[13,(-15,19.8),14],15:[13,15],16:[14,(-16.5,20.6),15],17:[11,16],18:[6,(1.5,5),(3.6,9.5),17],19:[13,(-5,17),17],21:[7,(9.6,-10.6),18],
22:[13,19],23:[18,(22,-20),(32,-24),20],24:[20,(47,-24.5),(52.5,-25.5),(59,-27.5),21],25:[18,(22,-12),(34,-9),(44,-9.2),(56,-6),(68,-2),22],
27:[13,(-5,15.5),(3.8,11.4),(16,10),24],28:[22,(62,8),(46,9),24],31:[17,(5,16.5),26],32:[6,(2.6,6),(5.2,12.4),(6.6,16),26],33:[24,(36,0),27],
34:[22,(64,-4),(54,-8),27],35:[13,28],36:[14,28],37:[6,(1.3,-0.9),(5.6,-4.6),(9,-9.2),(12.6,-13.2),(14.3,-16.2),(16.4,-20),(16.3,-24),29],
39:[29,(13.4,-28.8),30],40:[23,(-12,-44),(-2,-36),(5,-31.5),30],41:[30,(5.5,-29.9),31],42:[23,(-14,-42),(-6,-34),31],43:[31,(-4,-34),32],
44:[23,(-14,-45),32],45:[24,(48,12),(60,9),33],46:[22,33],47:[11,34],50:[6,36],51:[34,(1.9,0.3),36],52:[6,37],53:[7,(1,-6),(-5,-2.5),38],54:[14,(-16,10),(-12,5),38]}
SEA={26:[22,(80,-10),(74,-34),(50,-36),(35,-38),(30,-46),(12,-54),(-6,-59),(-22,-57),(-24,-52),23],
29:[23,(-25.5,-45),(-27,-33),(-12,-27.4),(4,-27.3),25],30:[21,(60,-34),(40,-30),(26,-27.6),25],38:[25,29]}
def res(seq): return [P[x] if isinstance(x,int) else x for x in seq]
feats=[]
for n,seq in R.items():
    pts=wig(res(seq)) if n not in (17,47,15,10,50,52) else res(seq)
    feats.append({"key":f"existing-route-{n}","kind":"ROAD","path_ft":[ft(p) for p in pts],"coordinate_precision":"EXACT","approximate":False,"visibility":"PARTY_KNOWN","width_ft":15})
for n,seq in SEA.items():
    feats.append({"key":f"existing-route-{n}","kind":"SEA_ROUTE","path_ft":[ft(p) for p in res(seq)],"coordinate_precision":"EXACT","approximate":False,"visibility":"PARTY_KNOWN","width_ft":15})
for n in (48,49): feats.append({"key":f"existing-route-{n}","remove":True})
SYM={6:"CASTLE",7:"INN",15:"INN",14:"CITY",22:"CITY",18:"TOWN",20:"TOWN",21:"TOWN",29:"VILLAGE",30:"VILLAGE",27:"VILLAGE"}
HIDE={8,10,16,35}
rooms=[]
for n,p in P.items():
    rooms.append({"key":f"existing-{n}","point_ft":ft(p),"coordinate_precision":"EXACT","approximate":False})
    f={"key":f"existing-{n}","point_ft":ft(p),"coordinate_precision":"EXACT","approximate":False,"visibility":"PARTY_KNOWN"}
    if n in SYM: f["symbol"]=SYM[n]
    if n in HIDE: f["hidden"]=True
    feats.append(f)
def poly(pts,amp=0.05): 
    return [ft(p) for p in pts]
coast=[(-45,-20),(-30,-22),(-15,-24),(0,-25.5),(10,-26.5),(15.5,-26.8),(18,-26.6),(24,-25),(32,-26.5),(40,-26),(42.2,-25.5),(47,-27),(50,-25),(48.5,-18),(45,-11),(44.3,-9.7),(46.5,-11),(51,-18),(53,-26),(58,-29),(64,-31.5),(67,-31),(70,-27),(72,-18),(74,-8),(76.6,-1),(76.4,2.4),(75,10),(78,20),(75,32),(77,43),(85,43),(85,-62),(-45,-62)]
south=[(-25,-39),(-24,-33),(-12,-30),(0,-29.2),(1,-29.6),(10,-28.7),(15.5,-27.9),(17,-28.4),(22,-29.5),(28,-32),(31,-36),(27,-42),(18,-47),(6,-51),(-6,-55),(-16,-56),(-21,-53),(-21,-50.6),(-23,-46)]
def jag(pts,keep,amp=0.05):
    out=[]
    n=len(pts)
    for i in range(n):
        a=pts[i]; b=pts[(i+1)%n]; out.append(a)
        d=math.hypot(b[0]-a[0],b[1]-a[1])
        if i<keep and d>5:
            o=random.uniform(-amp,amp)*d
            out.append(((a[0]+b[0])/2-(b[1]-a[1])/d*o,(a[1]+b[1])/2+(b[0]-a[0])/d*o))
    return out
feats+= [
 {"key":"sea","kind":"OCEAN","polygon_ft":poly(jag(coast,30)),"holes_ft":[poly(jag(south,99))],"coordinate_precision":"EXACT","visibility":"PARTY_KNOWN"},
 {"key":"ceyne","kind":"RIVER","name":"The Ceyne","width_ft":120,"path_ft":[ft(p) for p in [(6,43),(5,34),(6.2,26),(5.6,20),(3.6,14.6),(2,10),(0.7,6.1),(-0.2,3),(0.4,0.2),(1.6,-1.3),(2.6,-2),(5,-5.2),(8.5,-9.6),(12,-13.6),(14.2,-16),(15.6,-20),(15.3,-24),(15.8,-26.8)]],"coordinate_precision":"EXACT","visibility":"PARTY_KNOWN"},
 {"key":"saltford-water","kind":"RIVER","width_ft":40,"path_ft":[ft(p) for p in [(-13,13),(-11,7),(-10.1,2),(-6,-4),(2,-8.4),(8.5,-9.6)]],"coordinate_precision":"EXACT","visibility":"PARTY_KNOWN"},
 {"key":"weeping-fen","kind":"MARSH","material":"MOSS","name":"The Weeping Fen","polygon_ft":poly([(-3,13),(4,12),(12,13),(20,16),(24,24),(22,34),(24,43),(-8,43),(-6,30),(-5,20)]),"coordinate_precision":"EXACT","visibility":"PARTY_KNOWN"},
 {"key":"the-chalk","kind":"HILL","name":"The Chalk","polygon_ft":poly([(-16,26),(-15.5,15),(-12,12),(-7,8),(-5,2),(-2,2.5),(-1.5,5),(-4,12),(-5.5,19),(-6,26),(-11,30)]),"coordinate_precision":"EXACT","visibility":"PARTY_KNOWN"},
 {"key":"high-moors","kind":"HILL","name":"The high moors","polygon_ft":poly([(-45,34),(-20,31),(-8.5,36),(-8.5,43),(-45,43)]),"coordinate_precision":"EXACT","visibility":"PARTY_KNOWN"},
 {"key":"quarry-hills","kind":"HILL","polygon_ft":poly([(64,3),(70,2),(73,8),(70,13),(63,10)]),"coordinate_precision":"EXACT","visibility":"PARTY_KNOWN"},
 {"key":"keepers-wood","kind":"FOREST","polygon_ft":poly([(0.8,0.9),(2.4,0.8),(2.6,2.2),(1.2,2.4)]),"coordinate_precision":"EXACT","visibility":"PARTY_KNOWN"},
 {"key":"east-woods","kind":"FOREST","polygon_ft":poly([(12,2),(22,0),(26,-6),(18,-10),(11,-5)]),"coordinate_precision":"EXACT","visibility":"PARTY_KNOWN"},
 {"key":"south-woods","kind":"FOREST","polygon_ft":poly([(4,-36),(16,-34),(20,-41),(8,-46),(0,-42)]),"coordinate_precision":"EXACT","visibility":"PARTY_KNOWN"},
 {"key":"saltmarsh","kind":"MARSH","material":"MOSS","name":"The Saltmarsh","polygon_ft":poly([(71,-4),(75.3,-6),(76.2,0),(72,2)]),"coordinate_precision":"EXACT","visibility":"PARTY_KNOWN"},
 {"key":"moor-road","kind":"TRAIL","name":"The old moor road","path_ft":[ft(p) for p in [(3,14),(-3.6,18),(-6.4,27),(-7,33),(-6.6,43)]],"coordinate_precision":"EXACT","visibility":"PARTY_KNOWN","width_ft":10},
 {"key":"last-stone","kind":"LANDMARK","name":"The Last Stone","point_ft":ft((-7,33)),"coordinate_precision":"EXACT","visibility":"PARTY_KNOWN"},
]
ch={"name":"Greyfall and the Ceyne country","geometry":{"bounds_ft":[0,0,W*5280,H*5280]},"atlas":{"sheet_width_ft":W*5280,"sheet_height_ft":H*5280},"rooms":rooms,"features":feats}
s=json.dumps(ch,separators=(',',':'))
open(__file__.replace('region.py','changes.json'),'w').write(s); print(len(s))
