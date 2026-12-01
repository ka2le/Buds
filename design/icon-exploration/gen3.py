"""Podcasts icon exploration, round 3: variations on B3 (two black beans). Run: python gen3.py round-3"""
import os, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from gen import svg, UI_ORANGE, UI_BLUE
from gen2 import bean, waves, dent_point

OUT = sys.argv[1] if len(sys.argv) > 1 else 'round-3'
os.makedirs(OUT, exist_ok=True)
BLACK, KIDNEY, CREAM = '#16171A', '#7E1F2C', '#F4EFE6'
icons = {}


def two_beans(name, bg, fill, wave_l, wave_r, k=1.04, sym=False, hilum=CREAM, gloss_op=0.18):
    if sym:
        L, R = (120, 256, -90), (392, 256, 90)
    elif k > 1.1:
        L, R = (116, 214, -80), (396, 298, 80)
    else:
        L, R = (122, 222, -80), (390, 290, 80)
    hil = f'<ellipse cx="0" cy="34" rx="15" ry="5.5" fill="{hilum}"/>'
    gloss = (f'<path d="M-40,-46 C-20,-56 10,-56 30,-50" stroke="#FFFFFF" stroke-width="9" stroke-linecap="round" '
             f'fill="none" opacity="{gloss_op}"/>')
    b = f'<rect width="512" height="512" fill="{bg}"/>'
    b += bean(*L, fill, hil + gloss, k=k) + bean(*R, fill, hil + gloss, k=k)
    lx, ly = dent_point(*L, d=54 * k); rx, ry = dent_point(*R, d=54 * k)
    if sym:
        b += waves(lx, ly, 0, wave_l, radii=(28, 54), span=36, w=14)
        b += waves(rx, ry, 180, wave_r, radii=(28, 54), span=36, w=14)
    else:
        b += waves(lx + 4, ly - 6, 0, wave_l, radii=(30, 56), span=34, w=14)
        b += waves(rx - 4, ry + 6, 180, wave_r, radii=(30, 56), span=34, w=14)
    icons[name] = svg(b)


two_beans('C1-kidney-beans', CREAM, KIDNEY, KIDNEY, KIDNEY, gloss_op=0.25)
two_beans('C2-same-colour-sound', UI_ORANGE, BLACK, BLACK, BLACK)
two_beans('C3-light-blue', UI_BLUE, BLACK, BLACK, BLACK)
two_beans('C4-cream', CREAM, BLACK, BLACK, BLACK)
two_beans('C5-larger', UI_ORANGE, BLACK, BLACK, BLACK, k=1.24)
two_beans('C6-symmetric', UI_ORANGE, BLACK, BLACK, BLACK, sym=True)
two_beans('C7-symmetric-larger-cream', CREAM, BLACK, BLACK, BLACK, sym=True, k=1.18)
two_beans('C8-kidney-larger-orange', UI_ORANGE, KIDNEY, CREAM, CREAM, k=1.24, gloss_op=0.25)

for n, s in icons.items():
    open(os.path.join(OUT, n + '.svg'), 'w').write(s)
print(len(icons), 'icons ->', OUT)
