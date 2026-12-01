"""Podcasts launcher icon exploration, round 1: ten directions.
Each SVG is the 512-unit visible launcher area (the central 72dp of the 108dp adaptive canvas).
Run: python gen.py <outdir>  -> <outdir>/<id>.svg
"""
import math, os, sys

OUT = sys.argv[1] if len(sys.argv) > 1 else 'round-1'

# Podcasts app UI palette (PRODUCT.md): dark neutral grey, orange play, light blue values
UI_BG, UI_ORANGE, UI_BLUE, UI_TEXT = '#191B1E', '#F0A15A', '#B6D7F1', '#EDEAE4'


def svg(body, defs=''):
    return (f'<svg xmlns="http://www.w3.org/2000/svg" width="512" height="512" viewBox="0 0 512 512">'
            f'<defs>{defs}</defs>{body}</svg>')


def arc(cx, cy, r, a0, a1):
    """SVG arc path from angle a0 to a1 (degrees, 0 = +x, clockwise positive like SVG)."""
    x0, y0 = cx + r * math.cos(math.radians(a0)), cy + r * math.sin(math.radians(a0))
    x1, y1 = cx + r * math.cos(math.radians(a1)), cy + r * math.sin(math.radians(a1))
    large = 1 if abs(a1 - a0) > 180 else 0
    sweep = 1 if a1 > a0 else 0
    return f'M{x0:.1f},{y0:.1f} A{r},{r} 0 {large} {sweep} {x1:.1f},{y1:.1f}'


def smooth(pts, closed=False, t=0.5):
    """Catmull-Rom through points -> cubic bezier path data (no M for continuation if cont)."""
    P = pts[:]
    n = len(P)
    d = f'M{P[0][0]},{P[0][1]}'
    rng = range(n if closed else n - 1)
    for i in rng:
        p0 = P[(i - 1) % n] if (closed or i > 0) else P[0]
        p1 = P[i]
        p2 = P[(i + 1) % n]
        p3 = P[(i + 2) % n] if (closed or i + 2 < n) else P[-1]
        c1 = (p1[0] + (p2[0] - p0[0]) * t / 3, p1[1] + (p2[1] - p0[1]) * t / 3)
        c2 = (p2[0] - (p3[0] - p1[0]) * t / 3, p2[1] - (p3[1] - p1[1]) * t / 3)
        d += f' C{c1[0]:.1f},{c1[1]:.1f} {c2[0]:.1f},{c2[1]:.1f} {p2[0]},{p2[1]}'
    return d + (' Z' if closed else '')


icons = {}

# ---------------------------------------------------------------- 1 Two Beans
# Two earbud-like beans (a nod to Galaxy Buds, not a copy) facing each other and talking.
BEAN = ('M-6,-92 C46,-96 80,-52 78,4 C76,60 40,98 -10,96 C-56,94 -80,62 -72,26 '
        'C-67,6 -52,-2 -56,-24 C-60,-46 -74,-60 -62,-78 C-52,-90 -30,-92 -6,-92 Z')


def bean(cx, cy, rot, flip, base, light, dark, gid):
    sx = -1 if flip else 1
    return (f'<g transform="translate({cx},{cy}) rotate({rot}) scale({sx},1)">'
            f'<ellipse cx="4" cy="104" rx="64" ry="9" fill="#000" opacity="0.28"/>'
            f'<path d="{BEAN}" fill="url(#{gid})"/>'
            # soft rim shade on the back
            f'<path d="M-62,-78 C-74,-60 -60,-46 -56,-24 C-52,-2 -67,6 -72,26 C-80,62 -56,94 -10,96 '
            f'C-40,88 -60,62 -56,30 C-52,4 -38,-4 -42,-28 C-46,-52 -60,-62 -52,-80 Z" fill="{dark}" opacity="0.35"/>'
            # ear tip = the mouth
            f'<ellipse cx="80" cy="-6" rx="26" ry="30" fill="{dark}"/>'
            f'<ellipse cx="88" cy="-6" rx="17" ry="22" fill="#2A2D33"/>'
            f'<ellipse cx="92" cy="-6" rx="8" ry="12" fill="#121316"/>'
            # eyes + highlight
            f'<ellipse cx="34" cy="-38" rx="7" ry="10" fill="#121316"/>'
            f'<ellipse cx="2" cy="-40" rx="7" ry="10" fill="#121316"/>'
            f'<path d="M-30,-70 C-10,-82 22,-80 40,-66" stroke="{light}" stroke-width="10" '
            f'stroke-linecap="round" fill="none" opacity="0.9"/>'
            f'</g>')


def beans():
    defs = (f'<radialGradient id="bo" cx="0.35" cy="0.3" r="0.8"><stop offset="0" stop-color="#FFC48C"/>'
            f'<stop offset="1" stop-color="#E07F32"/></radialGradient>'
            f'<radialGradient id="bb" cx="0.35" cy="0.3" r="0.8"><stop offset="0" stop-color="#E4F1FB"/>'
            f'<stop offset="1" stop-color="#86B6DD"/></radialGradient>'
            f'<radialGradient id="bg1" cx="0.5" cy="0.4" r="0.75"><stop offset="0" stop-color="#2A2E34"/>'
            f'<stop offset="1" stop-color="{UI_BG}"/></radialGradient>')
    b = f'<rect width="512" height="512" fill="url(#bg1)"/>'
    b += f'<g transform="translate(256,262) scale(1.06) translate(-256,-262)">'
    b += bean(116, 232, -10, False, UI_ORANGE, '#FFE2C4', '#C86A24', 'bo')
    b += bean(396, 296, 10, True, UI_BLUE, '#FFFFFF', '#6D9DC4', 'bb')
    b += '</g>'
    # left bean talks (orange waves), right bean answers (blue waves), at different heights
    for r, w in ((24, 12), (46, 12)):
        b += f'<path d="{arc(226, 226, r, -40, 40)}" stroke="{UI_ORANGE}" stroke-width="{w}" stroke-linecap="round" fill="none"/>'
        b += f'<path d="{arc(286, 298, r, 140, 220)}" stroke="{UI_BLUE}" stroke-width="{w}" stroke-linecap="round" fill="none"/>'
    return svg(b, defs)


icons['P01-two-beans'] = beans()

# ---------------------------------------------------------------- 2 Sir Knote: Broadcast tux
# Same tux construction as Sir Knote / Sir Kg (100-unit art scaled x5.12). Orange shirt from the
# Podcasts play colour; the knot is a tiny microphone and the bow wings are sound waves.


def tux():
    k = 5.12
    jacket, lapel, shirt, ink = '#17130F', '#3A2F26', '#F2A663', '#17130F'
    b = f'<g transform="scale({k})">'
    b += f'<path d="M0,0H100V100H0Z" fill="{jacket}"/>'
    b += f'<path d="M-6,0H4L50,96H44L-6,28Z" fill="{lapel}"/>'
    b += f'<path d="M106,0H96L50,96H56L106,28Z" fill="{lapel}"/>'
    b += f'<path d="M4,0H96L50,96Z" fill="{shirt}"/>'
    # Sir Knote's own bow wings, sliced into sound bands around the knot
    wings = 'M46.5,29L31,18Q27,16 27,20V38Q27,42 31,40Z M53.5,29L69,18Q73,16 73,20V38Q73,42 69,40Z'
    bands = ''.join(f'M{50 + r},{29} A{r},{r} 0 1 0 {50 - r},{29} A{r},{r} 0 1 0 {50 + r},{29} Z' for r in (10.6, 13.2, 16.4, 19.0))
    b += f'<clipPath id="wb"><path d="M0,0H100V60H0Z {bands}" clip-rule="evenodd"/></clipPath>'
    b += f'<path d="{wings}" fill="{ink}" clip-path="url(#wb)"/>'
    # microphone knot
    b += f'<rect x="45.6" y="20.5" width="8.8" height="17" rx="4.4" fill="{ink}" stroke="{shirt}" stroke-width="1.6"/>'
    for y in (25, 28.4, 31.8):
        b += f'<path d="M47.6,{y}H52.4" stroke="{shirt}" stroke-width="1.2" stroke-linecap="round"/>'
    # shirt studs
    b += f'<circle cx="50" cy="60" r="3.2" fill="{ink}"/><circle cx="50" cy="75" r="3.2" fill="{ink}"/>'
    b += '</g>'
    return svg(b)


icons['P02-sir-knote-broadcast'] = tux()

# ---------------------------------------------------------------- 3 Profiles (Readwing-like ink)
# Two ink profiles face each other (Rubin's vase); the space between them is the conversation.
FACE = [(118, -30), (124, 60), (146, 128), (160, 168), (154, 190), (166, 214), (190, 240),
        (210, 262), (198, 272), (184, 274), (188, 286), (198, 294), (182, 302), (180, 308),
        (194, 316), (186, 332), (190, 352), (174, 370), (150, 380), (138, 410), (132, 540)]
PROFILE = 'M-20,-30 L118,-30' + smooth(FACE)[len('M118,-30'):] + ' L-20,540 Z'


def profiles():
    ink, paper = '#151312', '#F4EFE6'
    b = f'<rect width="512" height="512" fill="{paper}"/>'
    b += f'<path d="{PROFILE}" fill="{ink}"/>'
    b += f'<path d="{PROFILE}" fill="{ink}" transform="translate(512,0) scale(-1,1)"/>'
    # waveform between the mouths
    bars = [(214, 8), (229, 20), (244, 34), (256, 46), (268, 34), (283, 20), (298, 8)]
    for x, h in bars:
        b += f'<path d="M{x},{302 - h}V{302 + h}" stroke="{ink}" stroke-width="8" stroke-linecap="round"/>'
    return svg(b)


icons['P03-profiles'] = profiles()

# ---------------------------------------------------------------- 4 Listening ear (Blund sibling)
# Blund's cream line language (same stroke weights, round caps) on a sibling dusk gradient.
# Blund = closed eye; Podcasts = an ear with fanned "lash" strokes as incoming sound.


def ear():
    cream = '#F1E4C8'
    S, s = 16, 11  # Blund lid / lash weights at 512 scale
    defs = ('<linearGradient id="dusk" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#3A1A3F"/>'
            '<stop offset="1" stop-color="#170A1F"/></linearGradient>')
    b = '<rect width="512" height="512" fill="url(#dusk)"/>'
    outer = 'M236,214 C236,166 268,136 308,136 C350,136 378,168 378,212 C378,252 350,268 340,300 C332,326 334,356 306,372 C284,384 262,374 252,358'
    inner = 'M276,222 C276,198 290,184 308,184 C328,184 340,200 338,220 C336,238 318,244 314,262'
    b += f'<path d="{outer}" stroke="{cream}" stroke-width="{S}" stroke-linecap="round" stroke-linejoin="round" fill="none"/>'
    b += f'<path d="{inner}" stroke="{cream}" stroke-width="{s}" stroke-linecap="round" stroke-linejoin="round" fill="none"/>'
    # fanned incoming sound strokes, like Blund's lashes
    cx, cy = 300, 262
    for ang in (-34, -17, 0, 17, 34):
        a = math.radians(180 + ang)
        r0, r1 = 120, 168
        x0, y0 = cx + r0 * math.cos(a), cy + r0 * math.sin(a)
        x1, y1 = cx + r1 * math.cos(a), cy + r1 * math.sin(a)
        b += f'<path d="M{x0:.1f},{y0:.1f}L{x1:.1f},{y1:.1f}" stroke="{cream}" stroke-width="{s}" stroke-linecap="round"/>'
    return svg(b, defs)


icons['P04-listening-ear'] = ear()

# ---------------------------------------------------------------- 5 Bloom (One Breath-like scene)
# A morning glory is a little gramophone horn: sound blooms out of it over the grass.


def bloom():
    defs = ('<linearGradient id="sky5" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#86CDF1"/>'
            '<stop offset="1" stop-color="#D6F1FB"/></linearGradient>'
            '<linearGradient id="petal" x1="0" y1="1" x2="0" y2="0"><stop offset="0" stop-color="#4C3FC0"/>'
            '<stop offset="1" stop-color="#8C7BF2"/></linearGradient>'
            '<radialGradient id="throat" cx="0.5" cy="0.5" r="0.5"><stop offset="0" stop-color="#FFF6C8"/>'
            '<stop offset="0.35" stop-color="#FFFFFF"/><stop offset="0.7" stop-color="#B9AEF7"/>'
            '<stop offset="1" stop-color="#7464E4"/></radialGradient>'
            '<linearGradient id="leaf" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#6CC46A"/>'
            '<stop offset="1" stop-color="#2F8A47"/></linearGradient>')
    b = '<rect width="512" height="512" fill="url(#sky5)"/>'
    # sound rings blooming toward the upper right (behind the flower)
    for i, r in enumerate((118, 152, 186)):
        b += (f'<path d="{arc(0, 0, r, -128, -52)}" stroke="#FFFFFF" stroke-width="{16 - 3 * i}" '
              f'stroke-linecap="round" fill="none" opacity="{0.95 - 0.22 * i:.2f}" '
              f'transform="translate(206,378) rotate(28) scale(1.2) translate(0,-150)"/>')
    # stem + heart leaf
    b += '<path d="M206,378 C196,424 176,460 160,530" stroke="#3E9A4E" stroke-width="12" fill="none" stroke-linecap="round"/>'
    b += ('<path d="M178,430 C140,392 92,402 88,436 C84,468 120,486 178,430 Z" fill="url(#leaf)"/>'
          '<path d="M178,430 C150,432 120,440 98,440" stroke="#2F7A3F" stroke-width="4" fill="none" stroke-linecap="round"/>')
    # trumpet flower
    t = 'translate(206,378) rotate(28) scale(1.2)'
    b += (f'<g transform="{t}">'
          f'<path d="M-9,0 C-14,-60 -46,-118 -104,-150 A104,40 0 0 0 104,-150 C46,-118 14,-60 9,0 Z" fill="url(#petal)"/>'
          f'<path d="M0,-6 C-2,-60 -20,-110 -52,-138 M0,-6 C2,-60 20,-110 52,-138" stroke="#A99CF6" stroke-width="4" fill="none" opacity="0.6"/>'
          f'<ellipse cx="0" cy="-150" rx="104" ry="40" fill="url(#throat)"/>'
          + ''.join(f'<path d="M0,-150 L{104 * math.cos(math.radians(a)):.1f},{-150 + 40 * math.sin(math.radians(a)):.1f}" '
                    f'stroke="#FFFFFF" stroke-width="5" stroke-linecap="round" opacity="0.85"/>' for a in (-90, -18, 54, 126, 198))
          + '<ellipse cx="0" cy="-150" rx="16" ry="7" fill="#F7D35C"/>'
          f'<path d="M-9,0 C-6,10 6,10 9,0 Z" fill="#3E9A4E"/>'
          '</g>')
    # grass: curved tapering blades
    import random
    rnd = random.Random(7)
    for i in range(26):
        x = -20 + i * 22 + rnd.uniform(-8, 8)
        h = rnd.uniform(70, 150) * (0.65 if 150 < x < 260 else 1)
        lean = rnd.uniform(-40, 40)
        w = rnd.uniform(12, 20)
        col = rnd.choice(['#3FAE5A', '#4E9A54', '#5DBE63', '#2F8A47', '#6CC46A'])
        tipx, tipy = x + lean, 520 - h
        b += (f'<path d="M{x - w / 2:.1f},520 Q{x - w / 4 + lean * 0.3:.1f},{520 - h * 0.55:.1f} {tipx:.1f},{tipy:.1f} '
              f'Q{x + w / 4 + lean * 0.45:.1f},{520 - h * 0.5:.1f} {x + w / 2:.1f},520 Z" fill="{col}"/>')
    return svg(b, defs)


icons['P05-bloom'] = bloom()

# ---------------------------------------------------------------- 6 Two Voices (interference)
# Two ripple sources overlap; the app's own orange and light blue on its dark grey.


def two_voices():
    r, c1, c2, cy = 140, 186, 326, 256
    b = f'<rect width="512" height="512" fill="{UI_BG}"/>'
    b += f'<clipPath id="lens"><circle cx="{c1}" cy="{cy}" r="{r}"/></clipPath>'
    b += f'<circle cx="{c1}" cy="{cy}" r="{r}" fill="{UI_ORANGE}"/>'
    b += f'<circle cx="{c2}" cy="{cy}" r="{r}" fill="{UI_BLUE}"/>'
    b += f'<circle cx="{c2}" cy="{cy}" r="{r}" fill="{UI_TEXT}" clip-path="url(#lens)"/>'
    for x, h in ((226, 26), (244, 52), (256, 74), (268, 52), (286, 26)):
        b += f'<path d="M{x},{cy - h}V{cy + h}" stroke="{UI_BG}" stroke-width="10" stroke-linecap="round"/>'
    return svg(b)


icons['P06-two-voices'] = two_voices()

# ---------------------------------------------------------------- 7 Tin cans (disc-golf-like flat + diagonal)
# CloudBreak/Ace Card language: flat sky blue, white + yellow, one bold diagonal.


def can(cx, cy, rot):
    # side-view can along x; open end at local left (outward), closed end at right (string side)
    return (f'<g transform="translate({cx},{cy}) rotate({rot})">'
            f'<rect x="-62" y="-50" width="124" height="100" fill="#F7B500"/>'
            f'<rect x="-62" y="-50" width="124" height="100" fill="url(#canShade)"/>'
            f'<rect x="-62" y="-50" width="18" height="100" fill="#D7DEE6"/>'
            f'<rect x="44" y="-50" width="18" height="100" fill="#D7DEE6"/>'
            f'<path d="M-53,-50V50M53,-50V50" stroke="#AEB9C5" stroke-width="4"/>'
            f'<rect x="-44" y="-12" width="88" height="24" fill="#FFFFFF" opacity="0.9"/>'
            f'<path d="M-30,-50V-12M-14,-50V-12M-30,12V50M-14,12V50" stroke="#FFFFFF" stroke-width="5" opacity="0.3"/>'
            f'<ellipse cx="62" cy="0" rx="13" ry="50" fill="#C3CDD8"/>'
            f'<ellipse cx="-62" cy="0" rx="18" ry="52" fill="#E9EEF3"/>'
            f'<ellipse cx="-62" cy="0" rx="12" ry="43" fill="#4B5866"/>'
            f'</g>')


def tin_cans():
    defs = ('<linearGradient id="canShade" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#FFFFFF" stop-opacity="0.35"/>'
            '<stop offset="0.45" stop-color="#FFFFFF" stop-opacity="0"/><stop offset="1" stop-color="#7A4A00" stop-opacity="0.25"/></linearGradient>')
    b = '<rect width="512" height="512" fill="#4DA3E3"/>'
    ang = -34
    ca, sa = math.cos(math.radians(ang)), math.sin(math.radians(ang))
    x0, y0, x1, y1 = 196, 330, 316, 182 - 0
    L = math.hypot(x1 - x0, y1 - y0)
    ux, uy = (x1 - x0) / L, (y1 - y0) / L
    nx, ny = -uy, ux
    pts = []
    for i in range(121):
        t = i / 120
        env = math.sin(math.pi * t) ** 1.2
        w = 26 * env * math.sin(t * math.pi * 9) * (0.6 + 0.4 * math.sin(t * math.pi * 3))
        pts.append(f'{x0 + ux * L * t + nx * w:.1f},{y0 + uy * L * t + ny * w:.1f}')
    b += f'<path d="M{" L".join(pts)}" stroke="#FFFFFF" stroke-width="7" fill="none" stroke-linecap="round" stroke-linejoin="round"/>'
    ad = math.degrees(math.atan2(uy, ux))
    b += can(x0 - ux * 76, y0 - uy * 76, ad)
    b += can(x1 + ux * 76, y1 + uy * 76, ad + 180)
    return svg(b, defs)


icons['P07-tin-cans'] = tin_cans()

# ---------------------------------------------------------------- 8 Pop lips
# Pop-art: halftone yellow, loud red lips, a waveform for teeth.


def pop_lips():
    defs = ('<pattern id="dots" width="28" height="28" patternUnits="userSpaceOnUse" patternTransform="rotate(45)">'
            '<circle cx="14" cy="14" r="5" fill="#FFB400"/></pattern>'
            '<radialGradient id="fade" cx="0.5" cy="0.5" r="0.6"><stop offset="0.45" stop-color="#FFD93D"/>'
            '<stop offset="1" stop-color="#FFD93D" stop-opacity="0"/></radialGradient>')
    b = '<rect width="512" height="512" fill="#FFD93D"/><rect width="512" height="512" fill="url(#dots)"/>'
    b += '<rect width="512" height="512" fill="url(#fade)"/>'
    outer_up = 'M64,266 C110,208 160,170 206,178 C228,182 244,196 256,196 C268,196 284,182 306,178 C352,170 402,208 448,266'
    outer_lo = 'C410,350 340,398 256,398 C172,398 102,350 64,266 Z'
    inner = 'M104,268 C150,246 210,236 256,244 C302,236 362,246 408,268 C362,312 310,330 256,330 C202,330 150,312 104,268 Z'
    b += f'<path d="{outer_up} {outer_lo} {inner}" fill="#E63946" fill-rule="evenodd" stroke="#1A1A1A" stroke-width="10" stroke-linejoin="round"/>'
    b += f'<path d="{inner}" fill="#3A0A12"/>'
    # waveform teeth
    for x, h in ((170, 12), (196, 24), (222, 34), (248, 40), (274, 36), (300, 26), (326, 18), (350, 8)):
        b += f'<path d="M{x},{286 - h}V{286 + h}" stroke="#FFFFFF" stroke-width="13" stroke-linecap="round"/>'
    # gloss + shout lines
    b += '<path d="M150,214 C176,198 200,196 214,200" stroke="#FFFFFF" stroke-width="10" stroke-linecap="round" fill="none" opacity="0.85"/>'
    b += '<path d="M320,370 C350,362 372,350 388,336" stroke="#FFFFFF" stroke-width="8" stroke-linecap="round" fill="none" opacity="0.6"/>'
    for x0, y0, x1, y1 in ((40, 170, 76, 196), (26, 266, 2, 266), (40, 362, 76, 336), (472, 170, 436, 196), (486, 266, 510, 266), (472, 362, 436, 336)):
        b += f'<path d="M{x0},{y0}L{x1},{y1}" stroke="#1A1A1A" stroke-width="10" stroke-linecap="round"/>'
    return svg(b, defs)


icons['P08-pop-lips'] = pop_lips()

# ---------------------------------------------------------------- 9 Echo (paper-cut)
# Nested speech bubbles cut from paper, each casting a hard shadow; a tiny waveform at the core.


def bubble(cx, cy, w, h, tail):
    x0, x1, y0, y1 = cx - w / 2, cx + w / 2, cy - h / 2, cy + h / 2
    r = h / 2
    tx = cx - w * 0.18
    return (f'M{x0 + r},{y0} H{x1 - r} A{r},{r} 0 0 1 {x1 - r},{y1} H{tx + tail * 0.2} '
            f'L{tx - tail * 0.55},{y1 + tail * 0.8} L{tx - tail * 0.1},{y1} H{x0 + r} A{r},{r} 0 0 1 {x0 + r},{y0} Z')


def echo():
    layers = [('#C9433A', 520, 380, 96), ('#E8664F', 420, 296, 80), ('#F59A6F', 322, 220, 62),
              ('#FBC7A4', 228, 152, 46), ('#FFF1E4', 140, 94, 32)]
    b = '<rect width="512" height="512" fill="#A8302B"/>'
    cx, cy = 262, 244
    for i, (col, w, h, tail) in enumerate(layers):
        d = bubble(cx, cy, w, h, tail)
        b += f'<path d="{d}" fill="#3B0D0B" opacity="0.28" transform="translate(7,10)"/>'
        b += f'<path d="{d}" fill="{col}"/>'
    for x, hh in ((238, 8), (250, 16), (262, 22), (274, 14), (286, 7)):
        b += f'<path d="M{x},{cy - hh}V{cy + hh}" stroke="#C9433A" stroke-width="7" stroke-linecap="round"/>'
    return svg(b)


icons['P09-echo-papercut'] = echo()

# ---------------------------------------------------------------- 10 Reflection
# A voice waveform is mirror-symmetric, so it doubles as mountains reflected in a still lake.


def reflection():
    defs = ('<linearGradient id="sky10" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#2D2B6E"/>'
            '<stop offset="0.55" stop-color="#D8607F"/><stop offset="1" stop-color="#FFB46A"/></linearGradient>'
            '<linearGradient id="lake" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stop-color="#5A4680"/>'
            '<stop offset="1" stop-color="#1E1A3C"/></linearGradient>'
            '<clipPath id="lk"><rect x="0" y="292" width="512" height="220"/></clipPath>')
    H = 292
    b = f'<rect width="512" height="{H}" fill="url(#sky10)"/><rect y="{H}" width="512" height="{512 - H}" fill="url(#lake)"/>'
    b += f'<circle cx="300" cy="{H - 10}" r="74" fill="#FFE4A6"/>'
    # waveform bars, envelope = two peaks
    xs = list(range(44, 472, 22))
    bars = ''
    refl = ''
    for x in xs:
        t = (x - 44) / (472 - 44)
        env = 0.18 + 0.82 * max(math.exp(-((t - 0.3) / 0.16) ** 2), 0.75 * math.exp(-((t - 0.72) / 0.13) ** 2))
        env += 0.08 * math.sin(t * 40)
        h = 150 * max(env, 0.12)
        bars += f'<path d="M{x},{H}V{H - h:.1f}" stroke="#251C46" stroke-width="15" stroke-linecap="round"/>'
        refl += f'<path d="M{x},{H}V{H + h * 0.9:.1f}" stroke="#251C46" stroke-width="15" stroke-linecap="round" opacity="0.55"/>'
    b += bars + refl
    b += f'<rect y="{H - 3}" width="512" height="6" fill="#251C46"/>'
    # sun shimmer on the water
    for i, (y, w) in enumerate(((H + 30, 120), (H + 62, 84), (H + 92, 52))):
        b += f'<path d="M{300 - w / 2},{y}H{300 + w / 2}" stroke="#FFE4A6" stroke-width="7" stroke-linecap="round" opacity="{0.55 - i * 0.12:.2f}"/>'
    return svg(b, defs)


icons['P10-reflection'] = reflection()

if __name__ == '__main__':
    os.makedirs(OUT, exist_ok=True)
    for name, s in icons.items():
        open(os.path.join(OUT, name + '.svg'), 'w').write(s)
    print(len(icons), 'icons ->', OUT)
