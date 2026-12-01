# Podcasts icon exploration

Brief: the icon is about talking and sound, not the RSS symbol. Diverse on purpose; only one option joins the Sir Knote family and only one uses beans. Read `../../../Icon Reference/README.md` first for how the existing icons relate.

## Round 1: ten directions

![Round 1](round-1/sheet.png)

| ID | Direction | Borrowed from | Idea |
|---|---|---|---|
| P01 | Two Beans | Podcasts UI palette | Two earbud-like beans (a nod to Galaxy Buds) talking: the ear tip is the mouth, orange and blue waves at different heights like a dialogue |
| P02 | Sir Knote Broadcast | Sir Knote family | The tux in podcast orange; the knot is a tiny microphone and Sir Knote's own bow wings are sliced into sound waves |
| P03 | Profiles | Readwing | Ink on paper: two faces in profile (Rubin's vase), a waveform between their mouths |
| P04 | Listening Ear | Blund (pair) | Blund's cream line glyph and stroke weights on a sibling dusk gradient: Blund is a closed eye, Podcasts an ear with fanned "lash" sound strokes |
| P05 | Bloom | One Breath | A morning glory is a little gramophone horn: sound blooms out of it over the grass |
| P06 | Two Voices | Podcasts UI palette | Two overlapping circles in the app's orange and light blue; the waveform lives where they overlap |
| P07 | Tin Cans | CloudBreak / Ace Card | Tin-can telephone on the disc-golf sky blue with the disc yellow, one bold diagonal; the string is a waveform |
| P08 | Pop Lips | new | Pop-art halftone, loud red lips, a waveform for teeth |
| P09 | Echo | new | Nested speech bubbles cut from paper with hard shadows (VectorDrawable-friendly), a tiny waveform at the core |
| P10 | Reflection | new | A voice waveform is mirror-symmetric, so it doubles as mountains reflected in a lake at sunset |

## Round 2: minimal beans and zoomed-in profiles

Feedback on round 1: make the beans more bean-like and minimal (five takes: one with just sound, one with mouths, one with two black beans); keep the profiles idea but zoom in and fix the heads.

![Round 2](round-2/sheet.png)

| ID | Direction | Idea |
|---|---|---|
| B1 | Just sound | Two plain kidney beans in the app's orange and blue, dents facing; each speaks a pair of waves at a different height |
| B2 | Mouths | The same beans on paper with one eye each: orange talks (open mouth), blue listens (smile) |
| B3 | Black beans | Two glossy black beans on the app's orange; the white hilum line doubles as the mouth |
| B4 | Beans in a pod | Two beans in an open pea pod (pod-cast), waves rising out of the pod |
| B5 | Yin-yang beans | Each half of a yin-yang is a bean: two voices in balance |
| R1 | Profiles, ink | Zoomed to brow-to-throat, redrawn faces (nose, open lips, chin), waveform between the mouths |
| R2 | Profiles, app colours | R1 with an orange and a light blue face on the app's dark grey |
| R3 | Profiles, line | R1 as two ink lines with an orange waveform |

## Round 3: variations on B3 (black beans)

Feedback on round 2: take B3 as the base; try kidney beans, sound in the beans' own colour, other backgrounds, larger beans, and a symmetric layout. The white hilum is now a small oval so it no longer reads as an extra sound wave.

![Round 3](round-3/sheet.png)

| ID | Variation |
|---|---|
| C1 | Red kidney beans on paper, waves in kidney red |
| C2 | B3 with both beans' waves in black |
| C3 | Black beans and black waves on the app's light blue |
| C4 | Black beans and black waves on paper |
| C5 | C2 with larger beans |
| C6 | Symmetric: both beans level and mirrored, waves meeting in the middle |
| C7 | Symmetric and larger, on paper |
| C8 | Larger kidney beans on orange, cream waves |

## Files

- `round-N/<id>.svg`: editable 512-unit SVGs; the 512 box is the visible 72dp of the launcher.
- `round-N/png/<id>.png`: 512 px renders. `round-N/sheet.png`: squircle previews plus circle/squircle at 64/40 px.
- `gen.py` (round 1), `gen2.py` (round 2) and `gen3.py` (round 3): all geometry and colours. `python gen.py round-1` / `python gen2.py round-2` / `python gen3.py round-3` regenerate the SVGs; `python preview.py round-2 round-2/sheet.png` re-renders the PNGs and sheet (needs `rsvg-convert` and Pillow).
- Way of working: each sheet is sent into the chat as soon as it renders, so feedback can come mid-round.

**Chosen: C5 (round 3), larger black beans on orange.** `to_launcher.py` converts it into the app's adaptive icon: `res/mipmap-anydpi-v26/ic_launcher.xml`, `res/drawable/ic_launcher_foreground.xml` (beans, hilums, gloss, waves), `res/drawable/ic_launcher_monochrome.xml` (beans + waves for themed icons) and background `#F0A15A` in `res/values/ic_launcher_background.xml`. `round-3/C5-launcher-check.png` shows the converted drawables against the squircle and the 66dp safe circle. Regenerate with `python to_launcher.py ../../app/src/main/res/drawable` (then move `ic_launcher.xml` and `ic_launcher_background.xml` to `mipmap-anydpi-v26` and `values`).
