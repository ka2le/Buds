"""Podcasts launcher icon exploration, round 2: five minimal bean takes and zoomed-in profiles.
Same conventions as gen.py (512-unit box = the visible 72dp). Run: python gen2.py round-2"""
import math, os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from gen import svg, arc, smooth, UI_BG, UI_ORANGE, UI_BLUE, UI_TEXT

OUT = sys.argv[1] if len(sys.argv) > 1 else 'round-2'
if __name__ == '__main__':
    os.makedirs(OUT, exist_ok=True)
icons = {}

# A plain kidney bean, ~200 x 128, the hilum (dent) at the middle of the lower edge.
BEAN = ('M-98,6 C-100,-42 -56,-66 0,-64 C58,-62 100,-40 98,4 C96,44 66,64 36,60 '
        'C18,58 10,44 0,44 C-10,44 -18,58 -36,60 C-66,64 -96,46 -98,6 Z')
HILUM = (0, 44)  # where the dent is: mouth / sound source


def bean(x, y, rot, fill, extra='', sx=1, k=1.0):
    return f'<g transform="translate({x},{y}) rotate({rot}) scale({sx * k},{k})"><path d="{BEAN}" fill="{fill}"/>{extra}</g>'


def waves(cx, cy, facing, col, radii=(30, 56), span=38, w=13, op=1):
    return ''.join(f'<path d="{arc(cx, cy, r, facing - span, facing + span)}" stroke="{col}" stroke-width="{w}" '
                   f'stroke-linecap="round" fill="none" opacity="{op}"/>' for r in radii)


# Two beans standing up, dents facing each other. rot 90 puts the dent on the bean's left side.
L = (122, 222, -80)   # left bean: dent faces right
R = (390, 290, 80)    # right bean: dent faces left
BS = 1.04


def dent_point(bx, by, rot, d=50):
    a = math.radians(rot)
    hx, hy = HILUM[0], d
    return bx + hx * math.cos(a) - hy * math.sin(a), by + hx * math.sin(a) + hy * math.cos(a)


# ------------------------------------------------ B1 just sound
def b1():
    b = f'<rect width="512" height="512" fill="{UI_BG}"/>'
    b += bean(*L, UI_ORANGE, k=BS) + bean(*R, UI_BLUE, k=BS)
    lx, ly = dent_point(*L, d=56); rx, ry = dent_point(*R, d=56)
    b += waves(lx + 4, ly - 6, 0, UI_ORANGE, radii=(30, 56), span=34, w=14)
    b += waves(rx - 4, ry + 6, 180, UI_BLUE, radii=(30, 56), span=34, w=14)
    return svg(b)


# ------------------------------------------------ B2 the mouth
def b2():
    ink = '#191B1E'
    b = f'<rect width="512" height="512" fill="#F4EFE6"/>'
    b += bean(132, 240, -84, UI_ORANGE, k=1.12) + bean(380, 272, 84, UI_BLUE, k=1.12)
    # left bean talks (open mouth), right bean listens (closed smile); one eye each
    b += f'<circle cx="160" cy="196" r="11" fill="{ink}"/>'
    b += f'<path d="M140,256 C150,248 178,248 186,256 C184,282 144,284 140,256 Z" fill="{ink}"/>'
    b += f'<circle cx="352" cy="228" r="11" fill="{ink}"/>'
    b += f'<path d="M330,292 C340,302 360,302 370,292" stroke="{ink}" stroke-width="9" stroke-linecap="round" fill="none"/>'
    return svg(b)


# ------------------------------------------------ B3 two black beans
def b3():
    b = f'<rect width="512" height="512" fill="{UI_ORANGE}"/>'
    # black turtle beans with their white hilum line, which doubles as the mouth
    hil = '<path d="M-16,40 C-8,34 8,34 16,40" stroke="#F4EFE6" stroke-width="8" stroke-linecap="round" fill="none"/>'
    gloss = '<path d="M-40,-46 C-20,-56 10,-56 30,-50" stroke="#FFFFFF" stroke-width="9" stroke-linecap="round" fill="none" opacity="0.18"/>'
    b += bean(*L, '#16171A', hil + gloss, k=BS)
    b += bean(*R, '#16171A', hil + gloss, k=BS)
    lx, ly = dent_point(*L, d=56); rx, ry = dent_point(*R, d=56)
    b += waves(lx + 4, ly - 6, 0, '#16171A', radii=(30, 56), span=34, w=14)
    b += waves(rx - 4, ry + 6, 180, '#FFF4E8', radii=(30, 56), span=34, w=14)
    return svg(b)


# ------------------------------------------------ B4 two beans in a pod
def b4():
    b = f'<rect width="512" height="512" fill="{UI_BG}"/>'
    shell = 'M36,270 C110,412 402,412 476,270 C392,350 120,350 36,270 Z'
    inside = 'M36,270 C120,330 392,330 476,270 C402,300 110,300 36,270 Z'
    flap = 'M36,270 C70,160 250,84 440,96 C286,116 124,184 36,270 Z'
    b += f'<path d="{flap}" fill="#5FA455"/>'
    b += f'<path d="M36,270 C110,404 402,404 476,270 C392,300 120,300 36,270 Z" fill="#C9E8B4"/>'
    b += bean(184, 286, -8, UI_ORANGE, k=0.7) + bean(328, 286, 8, UI_BLUE, sx=-1, k=0.7)
    b += f'<path d="{shell}" fill="#86C76F"/>'
    b += '<path d="M476,270 C490,258 498,240 498,220" stroke="#86C76F" stroke-width="12" stroke-linecap="round" fill="none"/>'
    b += waves(256, 230, -90, UI_TEXT, radii=(40, 74), span=30, w=14)
    return svg(b)


# ------------------------------------------------ B5 yin-yang beans
def b5():
    r = 168
    b = f'<rect width="512" height="512" fill="{UI_BG}"/>'
    cx, cy = 256, 256
    # each half of a yin-yang is bean-shaped; separated by a thin gap
    half = (f'M{cx},{cy - r} A{r},{r} 0 0 1 {cx},{cy + r} A{r / 2},{r / 2} 0 0 1 {cx},{cy} '
            f'A{r / 2},{r / 2} 0 0 0 {cx},{cy - r} Z')
    g = '<g transform="rotate(-30 256 256)">'
    g += f'<path d="{half}" fill="{UI_BLUE}" stroke="{UI_BG}" stroke-width="10"/>'
    g += f'<path d="{half}" fill="{UI_ORANGE}" stroke="{UI_BG}" stroke-width="10" transform="rotate(180 256 256)"/>'
    # mouths: small open mouths where the eyes would sit
    g += f'<circle cx="{cx}" cy="{cy + r / 2}" r="20" fill="{UI_ORANGE}"/>'
    g += f'<circle cx="{cx}" cy="{cy - r / 2}" r="20" fill="{UI_BLUE}"/>'
    g += '</g>'
    b += g
    return svg(b)


icons['B1-just-sound'] = b1()
icons['B2-mouths'] = b2()
icons['B3-black-beans'] = b3()
icons['B4-beans-in-a-pod'] = b4()
icons['B5-yin-yang-beans'] = b5()

# ------------------------------------------------ zoomed-in profiles
# A proper profile (facing right): brow, bridge, nose, open lips, chin, throat. Units: face space.
FACE = [(0, 40), (9, 95), (3, 118), (24, 152), (46, 178), (51, 191), (42, 203), (21, 207),
        (27, 222), (31, 233), (16, 242), (27, 251), (22, 265), (9, 282), (18, 302), (16, 322),
        (-12, 344), (-48, 362), (-60, 420), (-64, 560)]


def face_path(scale, x0, y0, mirror=False):
    pts = []
    for fx, fy in FACE:
        x, y = x0 + fx * scale, y0 + fy * scale
        if mirror:
            x = 512 - x
        pts.append((round(x, 1), round(y, 1)))
    edge = 532 if mirror else -20
    d = smooth(pts, t=0.55)
    return f'M{edge},-20 L{pts[0][0]},-20 L{pts[0][0]},{pts[0][1]}' + d[len(f'M{pts[0][0]},{pts[0][1]}'):] + f' L{edge},560 Z', pts


def profiles(paper, left, right, wave, name, line=False, s=2.2):
    # zoom: mouth at y ~ 262, nose tips ~ 96 px apart
    x0 = 212 - 52 * s
    y0 = 262 - 242 * s
    b = f'<rect width="512" height="512" fill="{paper}"/>'
    dl, pl = face_path(s, x0, y0)
    dr, pr = face_path(s, x0, y0, mirror=True)
    if line:
        b += f'<path d="{smooth(pl, t=0.55)}" stroke="{left}" stroke-width="16" fill="none" stroke-linecap="round" stroke-linejoin="round"/>'
        b += f'<path d="{smooth(pr, t=0.55)}" stroke="{right}" stroke-width="16" fill="none" stroke-linecap="round" stroke-linejoin="round"/>'
    else:
        b += f'<path d="{dl}" fill="{left}"/><path d="{dr}" fill="{right}"/>'
    mx = x0 + 31 * s  # lip line x
    xs = [mx + 26 + i * ((512 - 2 * (mx + 26)) / 6) for i in range(7)]
    hs = [10, 26, 44, 60, 44, 26, 10]
    for x, h in zip(xs, hs):
        b += f'<path d="M{x:.1f},{y0 + 242 * s - h:.1f}V{y0 + 242 * s + h:.1f}" stroke="{wave}" stroke-width="13" stroke-linecap="round"/>'
    icons[name] = svg(b)


profiles('#F4EFE6', '#151312', '#151312', '#151312', 'R1-profiles-ink-zoomed')
profiles(UI_BG, UI_ORANGE, UI_BLUE, UI_TEXT, 'R2-profiles-app-colours')
profiles('#F4EFE6', '#151312', '#151312', '#C8552B', 'R3-profiles-brush-line', line=True)

if __name__ == '__main__':
    for name, s in icons.items():
        open(os.path.join(OUT, name + '.svg'), 'w').write(s)
    print(len(icons), 'icons ->', OUT)
