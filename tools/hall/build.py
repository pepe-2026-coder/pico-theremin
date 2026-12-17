"""生成「弦月厅」静态网格和烘焙图集。运行 python tools/hall/build.py，需要 numpy、Pillow。
加 --preview 可用 ModernGL 在本机渲染同一网格，预览留在 build/ 下。
"""
import math
import random
import struct
import sys
from math import cos, sin, pi, radians
from pathlib import Path

import numpy as np
from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / "app/src/main/assets/hall"
rng = np.random.default_rng(42)
random.seed(42)
atlas = Image.new("RGB", (2048, 2048))
regions = {}


def bake(name, x, y, w, h, paint):
    # 每块保留四像素出血，图集上下镜像，兼容两种 UV 原点。
    v, u = np.mgrid[0:h-8, 0:w-8].astype(np.float32)
    u /= w - 9
    v /= h - 9
    rgb = paint(u, v)
    tile = np.clip(rgb + rng.normal(0, 1.15, (*u.shape, 1)), 0, 255).astype("uint8")
    atlas.paste(Image.fromarray(np.pad(tile, ((4, 4), (4, 4), (0, 0)), "edge")), (x, y))
    regions[name] = (x + 4.5, y + 4.5, w - 9, h - 9)


def tint(rgb, f):
    return np.asarray(f)[..., None] * rgb


def glow(u, v, x, y, w, h):
    return np.exp(-((u - x) / w)**2 - ((v - y) / h)**2)


def deck(u, v):
    x, z = 9 * (u - .5), 8*v - 4
    plank = np.floor(v * 44)
    rngs = rng.uniform(.83, 1.06, (44, 6))
    s = (u * 4.6 + .5 * np.sin(plank*32))
    wood = rngs[plank.astype(int) % 44, s.astype(int) % 6]
    vein = v * 260 + .6*np.sin(x*2+plank) + .15*np.sin(x*6+v*44)
    wood *= (.97+.035*np.sin(vein*5)+.02*np.sin(vein*23)+.03*np.sin(vein*2))
    wood *= np.where((v*44 % 1 < .045) | (s % 1 < .003), .43, 1.)
    r = np.hypot(x, z)
    spotlight = .07 + .65*glow(x,z,0,-.35,2.45,2.6) + .2*glow(x,z,0,-.55,1.2,1.45)
    col = (14,12,19) + tint((171, 99, 53), wood*spotlight)
    col += tint((48, 36, 19), glow(x,z,0,-1.4,.5,1.05)*wood)
    angle = np.arctan2(x,z)
    inlay = (abs(r-1.61)<.012) | (abs(r-1.67)<.007) | (abs(r-2.37)<.015)
    inlay |= (abs(r-1.73)<.045*np.maximum(0,1-abs((angle*24/pi)%2-1)*4))
    return np.where(inlay[...,None], tint((244,190,92),.45+spotlight*.55), col)


def niche(u,v):
    # 拱顶包厢，壁灯投下的扇形光照
    x = abs(u-.5)*2
    d = np.hypot(x, np.maximum(0,v-.57)*2.52)
    gold = (abs(d-.89)<.012) | (abs(d-.95)<.006) | (abs(d-.77)<.006)
    gold |= (abs(x-.80)<.012) & (v<.56)
    a = np.arctan2(v-.57, x*.395)
    gold |= (d<.883) & (d>.78) & (v>.57) & (np.cos(a*36)>.87)
    light = glow(x,v,0,.53,.54,.46)
    velvet = .85+.12*np.cos(x*34)+.09*np.sin(x*49)
    wall = tint((31,25,42),.42+.75*light) + tint((64,15,15),velvet*(d<.78)*light)
    wall += tint((99,51,13),glow(x,v,0,.48,.33,.19)+.34*glow(x,v,0,.60,.49,.39))
    wall += tint((202,151,66),glow(x,v,0,.48,.145,.077))
    return np.where(gold[...,None],tint((175,105,48),.4+.5*light+.14*np.cos(a*4)),wall)


def rail(u,v):
    x = np.abs(u-.5)
    inset = np.maximum(x*2.16,abs(v-.5)*2.55)
    gold = (abs(inset-.95)<.014) | (abs(inset-.89)<.008)
    gold |= ((abs(x-.115)+abs(v-.5)*.4)<.006)
    for i in range(7):
        gold |= (abs(np.hypot(x,.42*(v-.5))-(.041+i*.012))<.003) & (v>.5) & (x<.1)
    gold |= (abs(abs(v-.5)-.075*np.sin((x-.1)*10))<.01) & (x>.1) & (x<.4)
    col = tint((95,34,29),(.54+.45*v+.079*np.cos(u*83))*(.72+.28*np.sin(pi*u))) + (9,6,12)
    return np.where(gold[...,None],tint((195,137,69),.63+.25*np.cos(u*12)),col)


def drape(u,v):
    a = 2*pi*(12*u+.32*np.sin(u*11+v*3)+.15*np.sin(u*34+v))
    folds = (.5+.5*np.cos(a))**2
    light = .13+.9*glow(u,v,.62,.22,.54,.32)+.58*glow(u,v,.4,1,.39,.35)
    return (13,5,16) + tint((164,23,43),(.21+.72*folds+.09*np.sin(a*2))*light)


def vault(u,v):
    w = .5-abs(.5-u)
    line = (abs(w-.07)<.006)|(abs(w-.1)<.004)|(abs(v-.92)<.007)|(abs(v-.86)<.004)
    line |= (abs(abs(u-.5)+abs(v-.55)*1.85-.34)<.012)
    col = (10,11,23)+tint((39,41,61), .65*glow(u,v,.5,.5,.44,.7))
    return np.where(line[...,None],tint((142,89,49),.53+.37*v),col)


bake("deck",0,0,1024,1024,deck)
bake("arch",1024,0,512,512,niche)
bake("silk",1536,0,512,512,drape)
bake("rail",1024,512,512,192,rail)
bake("vault",1536,512,256,384,vault)
bake("lamp",1792,512,256,384,lambda u,v:
     (22,14,22)+tint((155,78,25),glow(u,v,.5,.53,.43,.34))
     +tint((255,206,135),glow(u,v,.5,.53,.15,.14)))
bake("seat",1024,704,256,192,lambda u,v:
     (18,9,19)+tint((67,15,22),v**3*(.48+.48*np.sin(u*pi))+.28*(abs(u-.5)>.46)))
bake("guest",1280,704,256,192,lambda u,v:
     (12,12,23)+tint((29,23,24),v**2)+tint((70,43,24),v**10+.31*abs(2*u-1)**10))
palette = {
    "night":(13,12,23),"dark":(26,19,28),"wine":(54,14,26),"mahogany":(66,34,31),
    "gold":(169,102,45),"rim":(240,174,86),"lampwhite":(255,237,174),"honey":(255,190,81),
    "bronze":(98,57,32),"copper":(142,73,34),"navy":(22,22,40),"silhouette":(16,14,26),
    "amber":(206,139,65),"shadow":(9,8,16),"stair":(44,23,31),"chain":(74,46,36),
}
for i,(name,c) in enumerate(palette.items()):
    bake(name,1024+i*64,896,64,128,lambda u,v: tint(c,.86+.14*v))
atlas.paste(atlas.crop((0,0,2048,1024)).transpose(Image.Transpose.FLIP_TOP_BOTTOM),(0,1024))
vertices, indices = [], []


def surface(tex, nx, ny, point, uv=lambda u,v:(u,v)):
    x,y,w,h = regions[tex]
    base = len(vertices)
    for j in range(ny+1):
        for i in range(nx+1):
            u,v = i/nx,j/ny
            s,t = uv(u,v)
            vertices.append((*point(u,v),(x+s*w)/2048,(y+t*h)/2048))
            if i<nx and j<ny:
                k = base + j*(nx+1)+i
                indices.extend((k,k+1,k+nx+2,k,k+nx+2,k+nx+1))


def polar(a,r,y):
    return (sin(a)*r,y,-cos(a)*r)


def band(tex,r,y,r2,y2,start=-pi/2,end=pi/2,n=64):
    surface(tex,n,1,lambda u,v:polar(start+(end-start)*u,r+(r2-r)*v,y+(y2-y)*v))


def lathe(tex,x,z,profile,n=12):
    def pos(u,v):
        r,y = profile[round(v*(len(profile)-1))]
        return x+r*sin(u*2*pi),y,z+r*cos(u*2*pi)
    surface(tex,n,len(profile)-1,pos)


def medallion(x,z,y,scale):
    lathe("gold",x,z,[(0,y-.31*scale),(.12*scale,y-.09*scale),(.14*scale,y-.06*scale)],8)
    lathe("lampwhite",x,z,[(.065*scale,y-.06*scale),(.108*scale,y+.22*scale),(.058*scale,y+.29*scale),(0,y+.31*scale)],8)


# 台板和脚灯，脚下以外另有一层完整的暗色地面。
surface("deck",1,1,lambda u,v:(9*u-4.5,-.006,8*v-4))
band("night",0,-1.1,11,-1.1,-pi,pi)
for z,y,t in [(-3.98,.012,"gold"),(-3.94,.02,"bronze"),(-3.91,.014,"rim")]:
    surface(t,1,1,lambda u,v:(9*u-4.5,y,z+.033*v))
for x in range(-4,5):
    lathe("bronze",x,-3.87,[(.14,0),(.09,.065),(.04,.077)])
    lathe("honey",x,-3.87,[(.065,.07),(.04,.106),(0,.112)])

# 半圆形厅堂，楼下和楼上的拱顶、金属柱脚、灯盏和包厢围板。
band("night",10,-1.1,10,6.6,-pi,pi,96)
for y0,y1,count,r in [(-.55,2.85,13,9.67),(3.04,6.36,13,9.65)]:
    for i in range(count):
        a,b = (i/count-.5)*pi,((i+1)/count-.5)*pi
        band("arch",r,y0,r,y1,a,b,8)
        x,_,z = polar(a,r-.14,0)
        lathe("mahogany",x,z,[(.165,y0),(.106,y0+.38),(.103,y1-.31),(.17,y1-.23),(.18,y1)])
        for y in (y0+.4,y1-.3,y1-.18):
            lathe("gold",x,z,[(.13,y),(.182,y+.032),(.183,y+.074)],10)
        x,_,z = polar((a+b)/2,r-.23,0)
        medallion(x,z,y0+(y1-y0)*.48,1.0)
for r,y,h,t in [(7.6,2.36,.085,"bronze"),(7.56,2.445,.045,"rim"),(7.6,2.49,.06,"mahogany"),
                (7.53,2.55,.036,"gold"),(7.6,3.31,.035,"rim"),(7.54,3.345,.10,"mahogany"),
                (7.52,3.445,.042,"gold"),(9.38,6.19,.085,"gold"),(9.31,6.28,.13,"mahogany"),
                (9.25,6.41,.04,"rim")]:
    band(t,r,y,r,y+h)
    band("bronze",r,y,r+.45,y)
band("dark",7.6,2.36,10,2.36)
band("night",7.6,3.31,10,3.31)
for i in range(13):
    a,b=(i/13-.5)*pi,((i+1)/13-.5)*pi
    band("rail",7.6,2.58,7.6,3.31,a,b,8)
    x,_,z=polar(a,7.56,0)
    lathe("gold",x,z,[(.08,2.55),(.041,2.71),(.042,3.18),(.08,3.34)],8)
    for k in range(5):
        x,_,z=polar(a+(b-a)*(k+.5)/5,7.55,0)
        lathe("honey",x,z,[(0,2.30),(.035,2.33),(.038,2.36)],6)

# 错落的丝绒座椅和无五官剪影。头肩的切面带顶光，不做持续晃动。
def chair(a,r,y):
    def local(dx,dy,dz):
        return (sin(a)*(r+dz)+cos(a)*dx,y+dy,-cos(a)*(r+dz)+sin(a)*dx)
    surface("seat",6,2,lambda u,v:local((u-.5)*.54,(.96-.18*(2*u-1)**4)*v,.16+.06*v-.08*(2*u-1)**2))
    if random.random()<.22:
        return
    h=random.uniform(.83,1.065)
    lean=random.uniform(-.04,.04)
    for profile in [
        [(.20,.02),(.23,.64),(.19,.75),(.075,.805),(.065,.86)],
        [(.065,.802),(.108,.90),(.112,.99),(.08,1.085),(.03,1.11),(0,1.116)],
    ]:
        def body(u,v):
            width,height=profile[round(v*(len(profile)-1))]
            return local(width*sin(2*pi*u)+lean*height,h*height,width*cos(2*pi*u))
        surface("guest",8,len(profile)-1,body,lambda u,v:(abs(sin(2*pi*u))*.5+.5,v))


for row in range(7):
    r,y=(4.64+row*.8,-.61+row*.195) if row<6 else (8.42,2.94)
    band("stair",r-.4,y,r+.4,y)
    band("dark",r-.4,y-.21,r-.4,y)
    n=int(1.42*r/.61)
    for side in (-1,1):
        for i in range(n):
            a=(i+.64+(row%2)*.36)*.61/r
            if .55<a<.71 or r*cos(a)<4.07:
                continue
            chair(side*a,r,y)
        for a in (.55,.71):
            x,_,z=polar(side*a,r-.31,y)
            lathe("amber",x,z,[(.027,y),(.026,y+.026),(0,y+.027)],5)

# 剧场后方和侧幕，收腰处有双道金绳。顶部垂幔分为三瓣。
for i in range(6):
    start=pi/2+i*pi/6
    surface("silk",90,10,lambda u,v:polar(start+u*pi/6,4.95+.064*cos(u*24*pi),-.15+7.5*v))
    band("gold",4.84,.12,4.84,.16,start,start+pi/6,20)
for side in (-1,1):
    def wing(u,v,offset=0):
        gather=math.exp(-((v-.28)/.24)**2)
        x=2.51+.96*gather+u*(2.32-.83*gather)
        z=-3.5+.167*cos(24*pi*u)*(.88-.5*gather)+.20*sin(pi*v)
        return side*x,7.3*v,z+offset
    surface("silk",116,32,wing)
    for t in (.263,.278):
        surface("gold",116,1,lambda u,v:wing(u,t+.008*v-.025*sin(u*pi),.14))
    for i in range(3):
        x=side*(3.73+.28*i)
        surface("silk",48,1,lambda u,v:(x+.09*cos(u*24*pi),v*7.4,4.5*u-3.2))
for i in range(3):
    def swag(u,v):
        return -4.6+(u+i)*9.2/3,4.53+.66*(2*u-1)**2+v*2.85,-3.3+.084*cos(24*pi*u)
    surface("silk",96,1,swag)
    surface("rim",96,1,lambda u,v:swag(u,v*.021)[:2]+(-3.16,))

# 放射状穹顶、同心灯盘和垂坠的灯管。
for i in range(32):
    a=i*pi/16
    band("vault",1.5,7.52,9.5,6.43,a,a+pi/16,6)
band("dark",9.32,6.43,10.15,6.43,-pi,pi,96)
band("gold",1.52,7.52,1.52,7.31,-pi,pi)
band("navy",0,7.4,1.52,7.4,-pi,pi)
for r,y,n in [(1.07,5.48,36),(.66,5.12,24),(.35,4.88,14)]:
    for t,dy,h in [("gold",0,.10),("rim",.1,.024),("bronze",-.025,.025)]:
        lathe(t,0,-1.68,[(r,y+dy),(r,y+dy+h)],64)
    for i in range(n):
        a=2*pi*i/n
        x,z=r*sin(a),-1.68+r*cos(a)
        bottom=y-random.uniform(.13,.25)
        lathe("lampwhite" if i%2 else "honey",x,z,[(0,bottom),(.028,bottom+.06),(.028,y)],5)
        if i%6==0:
            lathe("chain",x,z,[(.009,y+.1),(.009,7.48)],4)

OUT.mkdir(exist_ok=True,parents=True)
atlas.save(OUT/"moon.png")
vbo=np.asarray(vertices,dtype="<f4")
ibo=np.asarray(indices,dtype="<u4")
assert np.isfinite(vbo).all() and ibo.max()<len(vbo)
print(f"{len(vertices)} vertices, {len(indices)//3} triangles")
with (OUT/"moon.mesh").open("wb") as f:
    f.write(struct.pack("<II",len(vertices),len(indices)))
    f.write(vbo.tobytes())
    f.write(ibo.tobytes())


def preview():
    import moderngl as gl
    ctx=gl.create_standalone_context()
    shader=ctx.program(vertex_shader="""
        #version 330
        in vec3 p; in vec2 uv;
        uniform float pitch, yaw;
        out vec2 st;
        void main(){
            vec3 t=p-vec3(0.,1.58,0.);
            t.xz=mat2(cos(yaw),-sin(yaw),sin(yaw),cos(yaw))*t.xz;
            t.yz=mat2(cos(pitch),-sin(pitch),sin(pitch),cos(pitch))*t.yz;
            gl_Position=vec4(t.x*.73,t.y*1.298,-t.z*1.002-.06,-t.z);
            st=uv;
        }""",fragment_shader="""
        #version 330
        in vec2 st;
        uniform sampler2D surface;
        out vec4 color;
        void main(){ color=texture(surface,st); }
    """)
    tex=ctx.texture(atlas.size,3,atlas.tobytes())
    tex.build_mipmaps()
    tex.use()
    model=ctx.vertex_array(shader,[(ctx.buffer(vbo.tobytes()),"3f 2f","p","uv")],ctx.buffer(ibo.tobytes()))
    ctx.enable(gl.DEPTH_TEST)
    buf=ctx.simple_framebuffer((2400,1350))
    buf.use()
    (ROOT/"build").mkdir(exist_ok=True)
    for name,pitch,yaw in [("hall",0,0),("deck",-.86,0),("balcony",.47,.74),("roof",1.37,0),("rear",0,pi)]:
        buf.clear(.05,.95,.3)
        shader["pitch"]=pitch
        shader["yaw"]=yaw
        model.render()
        frame=Image.frombytes("RGB",buf.size,buf.read()).transpose(Image.Transpose.FLIP_TOP_BOTTOM)
        frame.resize((1200,675),Image.Resampling.LANCZOS).save(ROOT/f"build/{name}.png")


if "--preview" in sys.argv:
    preview()
