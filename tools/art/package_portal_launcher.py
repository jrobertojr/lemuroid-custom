"""Package image_gen artwork for launcher masks without changing other app art.

Nearest sampling and palette reduction normalize the generated bitmap. Adaptive
layers use the same opaque background beyond the visible mask, with no inset
frame or transparent outer margin. Source and previews stay outside the APK.
"""
from collections import Counter
from pathlib import Path

from PIL import Image, ImageDraw

ROOT = Path(__file__).resolve().parents[2]
SOURCE = ROOT / "art-source/launcher-portal-20261201"
RES = ROOT / "lemuroid-app/src/main/res"
DENSITIES = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}


def main():
    original = Image.open(SOURCE / "portal-original.png").convert("RGB")
    assert original.width == original.height
    icon = original.resize((64, 64), Image.Resampling.NEAREST)
    icon = icon.quantize(colors=24, method=Image.Quantize.FASTOCTREE).convert("RGBA")
    icon.save(SOURCE / "portal-64.png", optimize=True)
    background = Counter(icon.crop((0, 0, 64, 4)).get_flattened_data()).most_common(1)[0][0]
    (RES / "drawable/ic_videogame_bg.xml").write_text(
        '<?xml version="1.0" encoding="utf-8"?>\n'
        '<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">\n'
        f'    <solid android:color="#{background[0]:02X}{background[1]:02X}{background[2]:02X}" />\n'
        '</shape>\n', encoding="utf-8")
    for density, scale in DENSITIES.items():
        out = RES / f"mipmap-{density}"
        size = round(48 * scale)
        legacy = icon.resize((size, size), Image.Resampling.NEAREST)
        legacy.save(out / "lemuroid_launcher.png", optimize=True)
        mask = Image.new("L", (size, size))
        ImageDraw.Draw(mask).ellipse((0, 0, size - 1, size - 1), fill=255)
        rounded = legacy.copy()
        rounded.putalpha(mask)
        rounded.save(out / "lemuroid_launcher_round.png", optimize=True)
        layer_size = round(108 * scale)
        art_size = round(78 * scale)
        layer = Image.new("RGBA", (layer_size, layer_size), background)
        offset = (layer_size - art_size) // 2
        layer.paste(icon.resize((art_size, art_size), Image.Resampling.NEAREST), (offset, offset))
        assert layer.getextrema()[3] == (255, 255)
        layer.save(out / "ic_videogame_fg.png", optimize=True)
    icon.resize((512, 512), Image.Resampling.NEAREST).save(
        RES.parent / "lemuroid_launcher-web.png", optimize=True)

    # The static Android viewport is the central 72dp of the 108dp layer.
    layer = Image.open(RES / "mipmap-xxxhdpi/ic_videogame_fg.png")
    viewport = layer.crop((72, 72, 360, 360))
    preview = Image.new("RGB", (864, 288), "#242735")
    preview.paste(viewport.convert("RGB"), (0, 0))
    for index, radius in [(1, 144), (2, 65)]:
        mask = Image.new("L", (288, 288))
        ImageDraw.Draw(mask).rounded_rectangle((0, 0, 287, 287), radius=radius, fill=255)
        preview.paste(viewport.convert("RGB"), (index * 288, 0), mask)
    preview.save(SOURCE / "android-mask-preview.png", optimize=True)
    print("Packaged full-bleed portal launcher: five densities, round and adaptive masks; other artwork preserved")


if __name__ == "__main__":
    main()
