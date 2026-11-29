import math,random,sys,os
here=os.path.dirname(os.path.abspath(__file__))
g={'__file__':os.path.join(here,'region.py')}
exec(open(os.path.join(here,'region.py')).read(),g)
P,R,SEA,coast,south=g['P'],g['R'],g['SEA'],g['coast'],g['south']
random.seed(7)
K=10
def X(p): return ((p[0]+45)*K,(43-p[1])*K)
def f(v): return ('%.1f'%v).rstrip('0').rstrip('.')
def rough(pts,closed,amp=0.06,levels=2,minlen=3):
    for _ in range(levels):
        out=[];n=len(pts);rng=range(n) if closed else range(n-1)
        for i in rng:
            a=pts[i];b=pts[(i+1)%n];out.append(a)
            d=math.hypot(b[0]-a[0],b[1]-a[1])
            if d>minlen:
                o=random.uniform(-amp,amp)*d;t=random.uniform(.4,.6)
                out.append((a[0]+(b[0]-a[0])*t-(b[1]-a[1])/d*o,a[1]+(b[1]-a[1])*t+(b[0]-a[0])/d*o))
        if not closed: out.append(pts[-1])
        pts=out
    return pts
def spline(pts,closed=False,t=0.5):
    q=[X(p) for p in pts];n=len(q)
    if n<3: return 'M'+' L'.join(f(x)+','+f(y) for x,y in q)
    def g_(i): return q[i%n] if closed else q[max(0,min(n-1,i))]
    d='M%s,%s'%(f(q[0][0]),f(q[0][1]))
    for i in range(n if closed else n-1):
        p0,p1,p2,p3=g_(i-1),g_(i),g_(i+1),g_(i+2)
        c1=(p1[0]+(p2[0]-p0[0])*t/3,p1[1]+(p2[1]-p0[1])*t/3);c2=(p2[0]-(p3[0]-p1[0])*t/3,p2[1]-(p3[1]-p1[1])*t/3)
        d+=' C%s,%s %s,%s %s,%s'%(f(c1[0]),f(c1[1]),f(c2[0]),f(c2[1]),f(p2[0]),f(p2[1]))
    return d+('Z' if closed else '')
def inside(p,poly):
    x,y=p;c=False;n=len(poly)
    for i in range(n):
        a=poly[i];b=poly[(i+1)%n]
        if (a[1]>y)!=(b[1]>y) and x<(b[0]-a[0])*(y-a[1])/(b[1]-a[1])+a[0]: c=not c
    return c
def scatter(poly,step,jit=0.35):
    xs=[p[0] for p in poly];ys=[p[1] for p in poly];out=[];y=max(ys);row=0
    while y>min(ys):
        x=min(xs)+(step/2 if row%2 else 0)
        while x<max(xs):
            p=(x+random.uniform(-jit,jit)*step,y+random.uniform(-jit,jit)*step)
            if inside(p,poly): out.append(p)
            x+=step
        y-=step*0.8;row+=1
    return out
def use(i,p):
    x,y=X(p);return '<use href="#%s" x="%s" y="%s"/>'%(i,f(x),f(y))
main=rough(coast[:-3],False,0.07,2)+[(-45,43)]
south=[(-25,-39),(-26.5,-35),(-24,-33),(-18,-32.5),(-12,-30),(-6,-31),(0,-29.4),(1,-28.9),(4,-30.2),(8,-29.4),(10,-28.6),(13,-29.6),(15.5,-27.9),(17,-28.4),(22,-29.5),(25,-31.5),(28,-32),(32,-34),(31,-36),(33,-39),(27,-42),(24,-45.5),(18,-47),(13,-47.5),(6,-51),(1,-51.5),(-6,-55),(-12,-54.5),(-16,-56),(-21,-53),(-21.4,-50.4),(-24,-48),(-23,-46),(-26,-42)]
sland=rough(south,True,0.06,2)
fen=rough([(-3,13),(4,12),(12,13),(20,16),(24,24),(22,34),(24,43),(-8,43),(-6,30),(-5,20)],True,0.1,2)
chalk=[(-16,26),(-15.5,15),(-12,12),(-7,8),(-5,2),(-2,2.5),(-1.5,5),(-4,12),(-5.5,19),(-6,26),(-11,30)]
moors=[(-45,34),(-20,31),(-8.5,36),(-8.5,43),(-45,43)]
qh=[(64,3),(70,2),(73,8),(70,13),(63,10)]
wood_src=([(12,2),(22,0),(26,-6),(18,-10),(11,-5)],[(4,-36),(16,-34),(20,-41),(8,-46),(0,-42)],[(0.6,0.7),(2.6,0.6),(2.9,2.4),(1.0,2.7)])
def grow(w,k):
    cx=sum(p[0] for p in w)/len(w);cy=sum(p[1] for p in w)/len(w)
    return [(cx+(p[0]-cx)*k,cy+(p[1]-cy)*k) for p in w]
woods=[rough(grow(w,k),True,0.16,2,1) for w,k in zip(wood_src,(1.45,1.4,1.0))]
ceyne=[(6,43),(5,34),(6.2,26),(5.6,20),(3.6,14.6),(2,10),(0.7,6.1),(-0.2,3),(0.4,0.2),(1.6,-1.3),(2.6,-2),(5,-5.2),(8.5,-9.6),(12,-13.6),(14.2,-16),(15.6,-20),(15.3,-24),(15.8,-26.8)]
stream=[(-13,13),(-11,7),(-10.1,2),(-6,-4),(2,-8.4),(8.5,-9.6)]
moor_road=[(3,14),(-3.6,18),(-6.4,27),(-7,33),(-6.6,43)]
def res(seq): return [P[x] if isinstance(x,int) else x for x in seq]
W,H=1300,1050
INK='#2b2218'
o=[]
o.append('<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 %d %d" font-family="Cormorant Garamond, Iowan Old Style, Palatino Linotype, Georgia, serif">'%(W,H))
o.append('<title>Greyfall and the Ceyne Country</title><defs>')
o.append('<filter id="paper" x="0" y="0" width="100%" height="100%"><feTurbulence type="fractalNoise" baseFrequency="0.012" numOctaves="4" seed="3"/><feColorMatrix type="matrix" values="0 0 0 0 0.85  0 0 0 0 0.72  0 0 0 0 0.25  0 0 0 0.7 -0.24"/></filter>')
o.append('<radialGradient id="vig" cx="50%" cy="50%" r="72%"><stop offset="62%" stop-color="#5a3d1a" stop-opacity="0"/><stop offset="100%" stop-color="#5a3d1a" stop-opacity="0.18"/></radialGradient>')
o.append('<clipPath id="frame"><rect x="26" y="26" width="%d" height="%d"/></clipPath>'%(W-52,H-52))
o.append('<g id="tree"><path d="M0,-7 C4,-6 5,-1 2.6,1.2 L0.9,1.2 L0.9,4 L-0.9,4 L-0.9,1.2 L-2.6,1.2 C-5,-1 -4,-6 0,-7Z" fill="#4f9f68" stroke="#1d4a31" stroke-width="0.7" stroke-linejoin="round"/><path d="M1.2,-4.5 C2.6,-3 2.6,-1 1.6,0.2" fill="none" stroke="#1d4a31" stroke-width="0.5"/></g>')
o.append('<g id="hill"><path d="M-8,3 C-5,-5 3,-6 8,3" fill="#e6c96f" stroke="#3b3323" stroke-width="0.9" stroke-linecap="round"/><path d="M2.5,-2.6 l1.2,4 M4.6,-1.2 l1,3.2 M6.3,0.6 l0.6,2" stroke="#3b3323" stroke-width="0.5" fill="none"/></g>')
o.append('<g id="reed"><path d="M-4,2 h8 M-2,2 v-4 M0,2 v-5.5 M2,2 v-3.6" stroke="#4c5a4a" stroke-width="0.7" fill="none" stroke-linecap="round"/></g>')
o.append('<g id="wave"><path d="M-6,0 q3,-2.6 6,0 q3,2.6 6,0" stroke="#3f7f9c" stroke-width="0.7" fill="none" stroke-linecap="round" stroke-opacity=".7"/></g><g id="tuft"><path d="M-3,1 q1.5,-4 3,0 q1.5,-4 3,0" stroke="#5b4a2e" stroke-width="0.6" fill="none"/></g>')
o.append('<g id="peak"><path d="M-9,5 L-2,-9 L1,-4 L4,-8 L10,5Z" fill="#e9e6da" stroke="#2b2a22" stroke-width="0.9" stroke-linejoin="round"/><path d="M-2,-9 L0,5 M4,-8 L5,5 M-4,-3 l-1.5,6 M1.5,-2 l1,6 M6,-3 l1.5,6" stroke="#2b2a22" stroke-width="0.45" fill="none"/></g>')
o.append('<g id="field"><path d="M-5,-3 h10 v6 h-10Z" fill="#e3d27a" stroke="#8a7a3a" stroke-width="0.4"/><path d="M-5,-1 h10 M-5,1 h10" stroke="#8a7a3a" stroke-width="0.35"/></g>')
o.append('<g id="field2"><path d="M-4,-3 h8 v6 h-8Z" fill="#b9d98a" stroke="#6f8a4a" stroke-width="0.4"/><path d="M-2,-3 v6 M0,-3 v6 M2,-3 v6" stroke="#6f8a4a" stroke-width="0.35"/></g>')
o.append('<g id="lone"><circle r="2.1" fill="#4f9f68" stroke="#1d4a31" stroke-width="0.6"/></g>')
o.append('<g id="grass"><path d="M-2.4,1 q1.2,-3 2.4,0 q1.2,-3 2.4,0" stroke="#7d9a4a" stroke-width="0.55" fill="none"/></g>')
o.append('</defs>')
o.append('<rect width="%d" height="%d" fill="#e9dcb8"/><g clip-path="url(#frame)"><rect width="%d" height="%d" fill="#86c3da"/>'%(W,H,W,H))
sea_pts=[p for p in scatter([(-45,43),(85,43),(85,-62),(-45,-62)],3.0,0.4) if not inside(p,main) and not inside(p,sland)]
o+=[use('wave',p) for p in sea_pts]
dm,ds=spline(main,True),spline(sland,True)
for d_ in (dm,ds):
    for w_,op in ((30,.22),(18,.3),(9,.45)):
        o.append('<path d="%s" fill="none" stroke="#e4f3f6" stroke-width="%d" stroke-opacity="%s" stroke-linejoin="round"/>'%(d_,w_,op))
for d_ in (dm,ds):
    o.append('<path d="%s" fill="none" stroke="#2f6f8c" stroke-width="4" stroke-opacity=".5"/>'%d_)
    o.append('<path d="%s" fill="#d6e4a6" stroke="#2b2a22" stroke-width="1.4" stroke-linejoin="round"/>'%d_)
o.append('<path d="%s" fill="#a8d0a2" fill-opacity=".9" stroke="#3f6b4a" stroke-width="0.8" stroke-dasharray="2 3"/>'%spline(fen,True))
o+=[use('reed',p) for p in scatter(fen,2.6)]
o+=[use('reed',p) for p in scatter([(71,-4),(75.3,-6),(76.2,0),(72,2)],1.6)]
o+=[use('hill' if random.random()<.45 else 'tuft',p) for p in scatter(moors,4.2,0.45)]
for poly,st in ((chalk,2.3),(qh,2.2)):
    o+=[use('hill',p) for p in sorted(scatter(poly,st,0.3),key=lambda p:-p[1])]
for w,st in zip(woods,(0.95,0.95,0.7)):
    o.append('<path d="%s" fill="#3f8f5c" stroke="#1d4a31" stroke-width="1"/>'%spline(w,True))
    o+=[use('tree',p) for p in sorted(scatter(w,st,0.3),key=lambda p:-p[1])]
def blob(c,rx,ry,rot=0,n=10,amp=.24):
    pts=[];cr,sr=math.cos(math.radians(rot)),math.sin(math.radians(rot))
    for i in range(n):
        a=2*math.pi*i/n;r=1+random.uniform(-amp,amp)
        x,y=math.cos(a)*rx*r,math.sin(a)*ry*r
        pts.append((c[0]+x*cr-y*sr,c[1]+x*sr+y*cr))
    return pts
def onland(p): return (inside(p,main) or inside(p,sland)) and not inside(p,fen)
xwoods=[blob(a[0],a[1]*1.6,a[2]*1.6,a[3],14) for a in (((-28,4),7,4,20),((-35,-10),6,3,-10),((-20,-14),5,3,30),((36,24),8,5,10),((54,27),6,4,-20),((60,-16),5,3.5,40),((31,-17),4,2.4,0),((-2,-17),5,2.8,-30),((50,2),4,3,0),((30,34),6,3.5,15),((-31,22),5,3,0),((66,24),4,6,0),((-12,-45),5,2.6,30),((22,-37.5),3,2,0),((-16,-36.5),4,2.4,-15),((7,10),2.2,1.5,20),((-9,-6),2.6,1.6,0),((22,12),3,1.8,-20))]
xhills=[blob(*a) for a in (((46,15),12,3.6,-8),((-31,-3),8,3,40),((63,-9),6,3,60),((-7,-47),14,3.4,24),((19,-32.5),5,1.6,8),((-38,14),5,8,10),((24,-14),5,2,-35),((58,16),7,2.6,20),((-21,-40),3,6,10),((8,-22),4,1.6,10))]
xpeaks=[blob(*a) for a in (((-38,39),6,3,0),((-22,37.5),7,2.6,-8))]
grass=[p for p in scatter([(-45,43),(85,43),(85,-62),(-45,-62)],2.7,0.45) if onland(p)]
def clear(p): return not any(inside(p,w) for w in xwoods+woods+xhills+[chalk,qh])
o+=[use('lone' if random.random()<.1 else 'grass',p) for p in grass if clear(p)]
for c,rr,k in (((0,0),4.2,9),((14,-16),4,9),((-18.5,17.5),3.6,7),((76,2),4,8),((42,-25),2.6,5),((66,-30),2.6,5),((44,-10),2.4,4),((-20,-50),2.4,4),((7,-7),2.2,3),((30,8),2,3),((16,-27),1.8,3)):
    for _ in range(k):
        a=random.uniform(0,6.283);d=random.uniform(1.2,rr);p=(c[0]+math.cos(a)*d,c[1]+math.sin(a)*d)
        if onland(p) and clear(p):
            x,y=X(p);o.append('<use href="#%s" transform="translate(%s,%s) rotate(%d)"/>'%(random.choice(('field','field2')),f(x),f(y),random.randint(-40,40)))
for poly in xhills:
    o+=[use('hill',p) for p in sorted(scatter(poly,2.1,0.32),key=lambda p:-p[1]) if onland(p)]
for poly in xpeaks:
    o+=[use('peak',p) for p in sorted(scatter(poly,2.6,0.3),key=lambda p:-p[1])]
for w in xwoods:
    w2=rough(w,True,0.14,1,1)
    if not all(onland(p) for p in w2): continue
    o.append('<path d="%s" fill="#3f8f5c" stroke="#1d4a31" stroke-width="1"/>'%spline(w2,True))
    o+=[use('tree',p) for p in sorted(scatter(w2,0.95,0.3),key=lambda p:-p[1])]
o+=['<circle cx="%s" cy="%s" r="0.8" fill="#8a8466"/>'%(f(X(p)[0]),f(X(p)[1])) for p in scatter([(11,-21.5),(21,-21),(26,-24.6),(15,-26.3)],0.8,0.5)]
for st in ([(-28,8),(-24,0),(-17,-9),(-12,-17),(-10,-24.2)],[(46,14),(41,7),(42,-2),(44.2,-9.5)],[(21,-1),(16,-7),(12.2,-13.4)],[(-6,-46),(-3,-39),(2,-33),(4,-30.1)],[(60,9),(64,-1),(69,-9),(72.4,-15)],[(34,22),(30,16),(22,12.5),(14,12.8)],[(-36,12),(-33,2),(-36,-10),(-33,-21.8)],[(-10,-45),(-14,-50),(-13,-54.4)]):
    o.append('<path d="%s" fill="none" stroke="#2f7fb0" stroke-width="1.1" stroke-linecap="round"/>'%spline(rough(st,False,0.09,1,3)))
o.append('<path id="ceyne" d="%s" fill="none" stroke="#2f7fb0" stroke-width="2.6" stroke-linecap="round"/>'%spline(ceyne))
o.append('<path d="%s" fill="none" stroke="#2f7fb0" stroke-width="1.3" stroke-linecap="round"/>'%spline(stream))
skip={8,21,10,47,17}
R[24]=[20,(44.5,-23.5),(46.2,-11.5),(47,-9.6),(50,-13),(54.5,-23),(59,-27.2),21]
for n,seq in R.items():
    if n in skip: continue
    o.append('<path d="%s" fill="none" stroke="#b5271f" stroke-width="1.5" stroke-linecap="round"/>'%spline(rough(res(seq),False,0.05,1,5),False,0.45))
o.append('<path d="%s" fill="none" stroke="#b5271f" stroke-width="1" stroke-dasharray="3 3"/>'%spline(moor_road))
for n,seq in SEA.items():
    if n==38: continue
    o.append('<path d="%s" fill="none" stroke="#f4fbfd" stroke-width="1.3" stroke-dasharray="1.5 5" stroke-linecap="round"/>'%spline(res(seq),False,0.6))
SY={'city':'<path d="M-8,5 V-3 h3 v-4 h3 v4 h4 v-6 h3 v6 h3 V5Z" fill="#b5522a" stroke="INK" stroke-width="1"/><path d="M-1,5 v-3.4 a1.6,1.6 0 0 1 3.2,0 V5" fill="INK"/>',
'town':'<path d="M-6,4 V-1 l3,-3.5 l3,3.5 h1 V-5 l2.5,-3 l2.5,3 V4Z" fill="#c9774a" stroke="INK" stroke-width="0.9"/>',
'manor':'<path d="M-7,5 V-2 h2 v-2 h2 v2 h2 V-7 h2 v-2 h2 v2 h2 V5Z" fill="#e2b44a" stroke="INK" stroke-width="1.1"/><path d="M3,-9 v-5 l5,1.6 l-5,1.6" fill="#b5522a" stroke="INK" stroke-width="0.6"/>',
'village':'<path d="M-3.4,3 V-0.4 L0,-3.6 L3.4,-0.4 V3Z" fill="#c9774a" stroke="INK" stroke-width="0.8"/>',
'inn':'<path d="M-3.4,3 V-0.4 L0,-3.6 L3.4,-0.4 V3Z" fill="#f3ead0" stroke="INK" stroke-width="0.8"/><path d="M3.4,-2 h3.4 v3" fill="none" stroke="INK" stroke-width="0.7"/>',
'stone':'<path d="M-1.6,3 L-1.2,-4 Q0,-5.4 1.2,-4 L1.6,3Z" fill="#cfc7b4" stroke="INK" stroke-width="0.8"/>',
'site':'<circle r="2.6" fill="INK" stroke="#ffffff" stroke-width="1.1"/>'}
def sym(kind,p):
    x,y=X(p);return '<g transform="translate(%s,%s)">%s</g>'%(f(x),f(y),SY[kind].replace('INK',INK))
PL={6:('manor','Greyfall',15,'b',-11,7,'end'),18:('town','Wexbridge',12.5,'',9,4,'start'),14:('city','Dunmore',14,'b',-12,2,'end'),22:('city','Halsmere',14,'b',-11,-8,'end'),
20:('town','Cawl',12,'',0,-10,'middle'),21:('town','Dunsay',12,'',4,-11,'middle'),7:('inn','The Crossed Keys',10.5,'i',8,-5,'start'),15:('inn','The Ram',10,'i',2,-9,'middle'),
12:('site',"Hob's Ford",10,'i',6,-3,'start'),11:('site','Hollins Reach',10,'i',7,7,'start'),37:('site',"Rudds' fold",9.5,'i',-6,-3,'end'),17:('site','The Brenn house',10,'i',7,2,'start'),
26:('site','Sedge Holm',10,'i',7,-3,'start'),19:('stone','The Cold Hearth',10,'i',6,-4,'start'),28:('site',"Tarrant's fold",9.5,'i',2,13,'middle'),38:('site','Saltford',10,'i',-6,-5,'end'),
24:('stone','Stone Cross',11,'i',0,-9,'middle'),27:('village',"Salter's Row",10.5,'',8,-4,'start'),29:('village','The Narrows ferry',10,'',9,-5,'start'),25:('site','Caldmere',10.5,'i',8,11,'start'),
30:('village','Gullhead',10,'',-2,13,'middle'),31:('site','Skerry Head',10,'i',-4,13,'end'),32:('site','The Burn-Crossing',10,'i',-7,3,'end'),23:('manor','Sterncliff',13,'b',10,12,'start'),33:('site','The old quarries',10,'i',-2,-8,'end')}
lab=[]
for n,(k,name,size,st,dx,dy,anchor) in PL.items():
    x,y=X(P[n]);o.append(sym(k,P[n]))
    style=(' font-weight="600"' if 'b' in st else '')+(' font-style="italic"' if 'i' in st else '')
    lab.append('<text x="%s" y="%s" font-size="%s" text-anchor="%s"%s>%s</text>'%(f(x+dx),f(y+dy),size,anchor,style,name))
o.append(sym('stone',(-7,33)));x,y=X((-7,33))
lab.append('<text x="%s" y="%s" font-size="10" font-style="italic">The Last Stone</text>'%(f(x+6),f(y+3)))
def area(txt,p,size,sp,rot=0,fill='#5a4a30',it=False):
    x,y=X(p);return '<text x="%s" y="%s" font-size="%s" letter-spacing="%s" text-anchor="middle" fill="%s"%s transform="rotate(%s %s %s)">%s</text>'%(f(x),f(y),size,sp,fill,' font-style="italic"' if it else '',rot,f(x),f(y),txt)
lab+=[area('THE WEEPING FEN',(11,30),17,5,-8,'#1d4a31'),area('THE CHALK',(-10.5,24.5),14,4,-62,'#8e2f22'),area('THE HIGH MOORS',(-30,38.6),16,6,-3,'#8e2f22'),
 area('The Narrows',(27,-28.3),12,1.5,6,'#3f6470',True),area('The Saltmarsh',(68,-6.5),10,.5,0,'#4c5a4a',True),area('to Hoarfell',(-2.6,41.4),10,.5,0,'#5a4a30',True),
 '<text font-size="12.5" font-style="italic" fill="#35596a" letter-spacing="2" dy="-4"><textPath href="#ceyne" startOffset="5%">The Ceyne</textPath></text>']
o.append('<g fill="%s" stroke="#ffffff" stroke-width="3" stroke-linejoin="round" paint-order="stroke" stroke-opacity=".8">%s</g>'%(INK,''.join(lab)))
rose=''.join('<path d="M0,-58 L7,0 L0,10 L-7,0Z" transform="rotate(%d)" fill="%s" stroke-width=".9"/>'%(a,INK if a%180==0 else '#e9dcb8') for a in (0,90,180,270))
rose+=''.join('<path d="M0,-34 L4,0 L-4,0Z" transform="rotate(%d)" fill="#b5522a" stroke-width=".6"/>'%a for a in (45,135,225,315))
o.append('<g transform="translate(1178,860)" stroke="%s" fill="none"><circle r="46" stroke-width="1"/><circle r="40" stroke-width=".5"/>%s<text y="-64" text-anchor="middle" font-size="18" fill="%s" stroke="none" font-weight="600">N</text></g>'%(INK,rose,INK))
o.append('<g transform="translate(70,%d)" fill="%s" font-size="11"><rect width="100" height="5"/><rect x="100" width="100" height="5" fill="#eadfbf" stroke="%s" stroke-width=".8"/><text y="-5">0</text><text x="100" y="-5" text-anchor="middle">10</text><text x="200" y="-5" text-anchor="middle">20 miles</text></g>'%(H-74,INK,INK))
o.append('<g transform="translate(900,70)"><path d="M-8,-30 h336 q10,26 0,52 h-336 q-10,-26 0,-52Z" fill="#f1e6c6" stroke="%s" stroke-width="1.2"/><path d="M-2,-25 h324 q7,21 0,42 h-324 q-7,-21 0,-42Z" fill="none" stroke="%s" stroke-width=".5"/><text x="160" y="-2" text-anchor="middle" font-size="25" font-weight="600" fill="%s" letter-spacing="1">Greyfall <tspan font-style="italic" font-weight="500">&amp; the</tspan> Ceyne Country</text><text x="160" y="13" text-anchor="middle" font-size="10.5" font-style="italic" fill="#5a4a30" letter-spacing="1.5">as it is known to the House, in the first year</text></g>'%(INK,INK,INK))
o.append('</g>')
o.append('<rect width="%d" height="%d" filter="url(#paper)" pointer-events="none"/><rect width="%d" height="%d" fill="url(#vig)" pointer-events="none"/>'%(W,H,W,H))
o.append('<rect x="14" y="14" width="%d" height="%d" fill="none" stroke="%s" stroke-width="3"/><rect x="26" y="26" width="%d" height="%d" fill="none" stroke="%s" stroke-width="1"/></svg>'%(W-28,H-28,INK,W-52,H-52,INK))
s='\n'.join(o)
open(sys.argv[1],'w',encoding='utf-8').write(s);print(len(s))
