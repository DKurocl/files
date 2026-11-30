# App icons

One look for every owner app, the one Google uses for its own apps today: ONE bold, simple shape with
soft rounded geometry, a flat gradient from strong blue (#3672F6) through light blue (#7EBAF6) with
lilac (#A2A2F6) highlights, on a plain white background. No outline, no text, no shadow, no 3D.

Why this works on the phone:

- The launcher icon is adaptive: a 108 dp canvas, only a 66 dp circle is guaranteed visible. The shape
  is deliberately much smaller than that circle (it fits a 50 dp circle, about 55-60% of the mask width, like Google's own icons), so any mask keeps it whole and the icon does not look crammed.
- Pixel "themed icons" ignore the colour and recolour the `monochrome` layer's alpha to the wallpaper
  palette, so the shape must read as a plain silhouette with real cut-outs (not painted white details).
- Small sizes (48 px) must still read: one shape, thick strokes, no detail thinner than a stroke.

## Sources

`assets/icons/<slug>/color.png` is the coloured picture on white (1254 px square), generated in ChatGPT
from the four reference screenshots plus the prompt below. `mono.png` (black silhouette) is kept next to
it for reference only: the build derives its own monochrome layer from `color.png` so both layers line up.
Stored: music, vpn, books, tv (clapperboard), torrent, battery, files, tools, alerts, pc. Earbuds keeps
its own icon drawn from the case outline (earbuds `docs/icon`).

## Prompt

Attach the reference screenshots first, then:

```
Same style as the reference screenshots (Google app icons): ONE bold simple shape, soft rounded
geometry, flat, very subtle gradient from strong blue #3672F6 to light blue #7EBAF6 with lilac #A2A2F6
highlights, pure white background, no outline, no text, no shadow, no 3D, no gloss. 1024x1024 PNG,
shape centered, about 60% of the canvas.
Subject: <ONE object, with the details as cut-outs>.
Then give the same shape as a solid black silhouette on white, details as cut-outs.
```

Pick a subject that is not a generic player or a generic gear. If the result has a shadow, text or fine
detail, ask for "simpler, fewer details, one flat shape".

## Making the resources

`python3 scripts/make_icon.py <color.png> <module>/src/main/res --preview preview.png`

It cuts the shape from the white, centres it, fits it into a 50 dp circle (`SAFE_RADIUS` in the script), writes
`drawable-nodpi/ic_launcher_foreground.png` and `ic_launcher_monochrome.png`, points
`mipmap-anydpi/ic_launcher.xml` at them (background white), and removes the template vector.
`new_app.py` runs it by itself when `assets/icons/<slug>/color.png` exists. Needs Pillow and numpy.
Look at the preview (circle, squircle, themed dark and light, 96/64/48 px) before accepting an icon.
The splash screen uses the same foreground, so the icon the owner sees at launch is the app icon.
