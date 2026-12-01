import os, sys, subprocess
from PIL import Image, ImageDraw, ImageFont
src = sys.argv[1]; out = sys.argv[2]
names = sorted(f[:-4] for f in os.listdir(src) if f.endswith('.svg'))
os.makedirs(src+'/png', exist_ok=True)
for n in names:
    subprocess.run(['rsvg-convert','-w','512','-h','512','-o',f'{src}/png/{n}.png',f'{src}/{n}.svg'],check=True)
def squircle_mask(s):
    m = Image.new('L',(s*4,s*4),0); d = ImageDraw.Draw(m)
    # superellipse n=4-ish
    import math
    pts=[]
    for i in range(720):
        a=2*math.pi*i/720; c,si=math.cos(a),math.sin(a)
        x=abs(c)**(2/4.2)*(1 if c>=0 else -1); y=abs(si)**(2/4.2)*(1 if si>=0 else -1)
        pts.append((s*2+x*s*2, s*2+y*s*2))
    d.polygon(pts, fill=255); return m.resize((s,s), Image.LANCZOS)
def circle_mask(s):
    m = Image.new('L',(s*4,s*4),0); ImageDraw.Draw(m).ellipse((0,0,s*4-1,s*4-1),fill=255); return m.resize((s,s),Image.LANCZOS)
cell=230; small=(64,40); pad=26; lab=30
cols=5; rows=(len(names)+cols-1)//cols
W=cols*(cell+pad)+pad; H=rows*(cell+pad+lab+small[0]+10)+pad
bg=(34,36,40)
im=Image.new('RGB',(W,H),bg); dr=ImageDraw.Draw(im)
font=ImageFont.truetype('/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf',17)
for i,n in enumerate(names):
    x=pad+(i%cols)*(cell+pad); y=pad+(i//cols)*(cell+pad+lab+small[0]+10)
    ic=Image.open(f'{src}/png/{n}.png').convert('RGBA')
    big=ic.resize((cell,cell),Image.LANCZOS); im.paste(big,(x,y),squircle_mask(cell))
    dr.text((x,y+cell+4),n,fill=(225,225,225),font=font)
    sx=x
    for s,mk in ((small[0],circle_mask),(small[1],squircle_mask)):
        t=ic.resize((s,s),Image.LANCZOS); im.paste(t,(sx,y+cell+lab),mk(s)); sx+=s+10
im.save(out); print(out, im.size)
