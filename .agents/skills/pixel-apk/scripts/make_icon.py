"""Turns a generated icon picture into the app's adaptive launcher icon.

    python3 scripts/make_icon.py <color.png> <module res dir> [--preview preview.png]

<color.png> is the coloured icon on a white background (the owner's family icons live in
assets/icons/<app>/color.png). The script
  * cuts the shape out of the white background (cut-outs inside the shape become transparent),
  * centres it and scales it into the adaptive-icon safe zone (66 dp circle of the 108 dp canvas),
  * writes drawable-nodpi/ic_launcher_foreground.png (colour) and ic_launcher_monochrome.png (alpha
    only, for Pixel themed icons), removes the template vector foreground, points
    mipmap-anydpi/ic_launcher.xml at them and sets the white background colour,
  * optionally writes a preview sheet: circle, squircle, themed (dark and light) masks.
The monochrome layer comes from the colour picture's own outline so both layers always line up.
Needs Pillow and numpy.
"""
import argparse
import re
import sys
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw

CANVAS = 648            # 108 dp at 6x
SAFE_RADIUS = 25 / 108  # shape fits a 50 dp circle: about 70% of the visible 72 dp, as Google icons


def shape_alpha(rgb: np.ndarray, steep: float) -> np.ndarray:
    """Distance from the white background (estimated from the border), 0 to 1."""
    border = np.concatenate([rgb[0], rgb[-1], rgb[:, 0], rgb[:, -1]])
    bg = np.median(border, axis=0)
    dist = (bg - rgb.astype(float)).max(axis=2)
    return np.clip((dist - 6) / steep, 0.0, 1.0)


def build_layers(src: Path):
    rgb = np.asarray(Image.open(src).convert("RGB"))
    alpha = shape_alpha(rgb, 40.0)
    hard = shape_alpha(rgb, 12.0)
    border = np.concatenate([rgb[0], rgb[-1], rgb[:, 0], rgb[:, -1]])
    bg = np.median(border, axis=0)
    # Un-premultiply from the white background so anti-aliased edges keep their colour.
    a = np.maximum(alpha, 1e-3)[..., None]
    colour = np.clip((rgb - (1 - a) * bg) / a, 0, 255)
    ys, xs = np.nonzero(hard > 0.5)
    if len(xs) == 0:
        sys.exit("No shape found: is the background white?")
    cx, cy = (xs.min() + xs.max()) / 2, (ys.min() + ys.max()) / 2
    radius = float(np.hypot(xs - cx, ys - cy).max())
    scale = SAFE_RADIUS * CANVAS / radius
    out = []
    for layer in (np.dstack([colour, alpha * 255]), np.dstack([np.zeros_like(colour), hard * 255])):
        im = Image.fromarray(layer.astype(np.uint8), "RGBA")
        size = int(round(im.width * scale))
        im = im.resize((size, size), Image.LANCZOS)
        canvas = Image.new("RGBA", (CANVAS, CANVAS), (0, 0, 0, 0))
        canvas.alpha_composite(im, (round(CANVAS / 2 - cx * scale), round(CANVAS / 2 - cy * scale)))
        out.append(canvas)
    return out[0], out[1]


def squircle(size: int) -> Image.Image:
    m = Image.new("L", (size * 4, size * 4), 0)
    ImageDraw.Draw(m).rounded_rectangle((0, 0, size * 4 - 1, size * 4 - 1), radius=size * 4 * 0.3, fill=255)
    return m.resize((size, size), Image.LANCZOS)


def preview(fg: Image.Image, mono: Image.Image, path: Path) -> None:
    tile = 216
    def crop(im):  # visible 72 dp of the 108 dp canvas
        c = CANVAS * 18 // 108
        return im.crop((c, c, CANVAS - c, CANVAS - c)).resize((tile, tile), Image.LANCZOS)
    f, m = crop(fg), crop(mono)
    circle = Image.new("L", (tile * 4, tile * 4), 0)
    ImageDraw.Draw(circle).ellipse((0, 0, tile * 4 - 1, tile * 4 - 1), fill=255)
    masks = [circle.resize((tile, tile), Image.LANCZOS), squircle(tile)]
    sheet = Image.new("RGB", (tile * 4 + 50, tile * 2 + 30), "#e8e8ee")
    x = 10
    for mask in masks:
        base = Image.new("RGBA", (tile, tile), "white")
        base.alpha_composite(f)
        sheet.paste(base.convert("RGB"), (x, 10), mask)
        x += tile + 10
    for bg, tint in (("#2b2f3a", "#aecbfa"), ("#d6e3ff", "#1b3b7a")):
        base = Image.new("RGBA", (tile, tile), bg)
        solid = Image.new("RGBA", (tile, tile), tint)
        solid.putalpha(m.getchannel("A"))
        base.alpha_composite(solid)
        sheet.paste(base.convert("RGB"), (x, 10), masks[0])
        x += tile + 10
    # Small sizes: how it reads at 48 and 36 px, on white and on a dark wallpaper.
    x = 10
    for bg in ("white", "#202124"):
        for s in (96, 64, 48):
            base = Image.new("RGBA", (s, s), bg)
            base.alpha_composite(crop(fg).resize((s, s), Image.LANCZOS))
            sheet.paste(base.convert("RGB"), (x, tile + 20), circle.resize((s, s), Image.LANCZOS))
            x += s + 10
    sheet.save(path)


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("color")
    ap.add_argument("res")
    ap.add_argument("--preview")
    a = ap.parse_args()
    res = Path(a.res)
    fg, mono = build_layers(Path(a.color))
    (res / "drawable-nodpi").mkdir(parents=True, exist_ok=True)
    fg.save(res / "drawable-nodpi" / "ic_launcher_foreground.png", optimize=True)
    mono.save(res / "drawable-nodpi" / "ic_launcher_monochrome.png", optimize=True)
    (res / "drawable" / "ic_launcher_foreground.xml").unlink(missing_ok=True)
    (res / "mipmap-anydpi").mkdir(parents=True, exist_ok=True)
    (res / "mipmap-anydpi" / "ic_launcher.xml").write_text(
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
        '    <background android:drawable="@color/ic_launcher_background" />\n'
        '    <foreground android:drawable="@drawable/ic_launcher_foreground" />\n'
        '    <monochrome android:drawable="@drawable/ic_launcher_monochrome" />\n'
        '</adaptive-icon>\n')
    strings = res / "values" / "strings.xml"
    if strings.exists():
        text = strings.read_text()
        text = re.sub(r'(<color name="ic_launcher_background">)[^<]*(</color>)', r"\1#FFFFFFFF\2", text)
        strings.write_text(text)
    if a.preview:
        preview(fg, mono, Path(a.preview))
    return 0


if __name__ == "__main__":
    sys.exit(main())
