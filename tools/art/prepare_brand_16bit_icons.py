"""Package the generated brand bitmap as Android launcher assets.

This only resizes and masks generated artwork; it does not draw replacement art.
The original is retained outside the APK. Nearest-neighbour sampling preserves
pixel edges, and the adaptive foreground keeps the glyph inside the safe zone.
"""

from pathlib import Path

from PIL import Image, ImageDraw


ROOT = Path(__file__).resolve().parents[2]
RES = ROOT / "lemuroid-app/src/main/res"
SOURCE = RES / "drawable-nodpi/brand_16bit.png"
SPLASH = RES / "drawable-nodpi/splash_videogame.webp"
DENSITIES = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}


def main():
    source = Image.open(SOURCE).convert("RGBA")
    if source.width != source.height:
        raise ValueError("The launcher source must be square; do not crop its artwork")
    for density, scale in DENSITIES.items():
        output = RES / f"mipmap-{density}"
        output.mkdir(parents=True, exist_ok=True)
        size = round(48 * scale)
        icon = source.resize((size, size), Image.Resampling.NEAREST)
        icon.save(output / "lemuroid_launcher.png", optimize=True)

        mask = Image.new("L", (size, size), 0)
        ImageDraw.Draw(mask).ellipse((0, 0, size - 1, size - 1), fill=255)
        rounded = icon.copy()
        rounded.putalpha(mask)
        rounded.save(output / "lemuroid_launcher_round.png", optimize=True)

        # Artwork occupies about 72% of its generated square. At 90/108 of the
        # adaptive layer its visible glyph stays within Android's 66dp safe zone.
        canvas_size = round(108 * scale)
        inset_size = round(90 * scale)
        foreground = Image.new("RGBA", (canvas_size, canvas_size))
        offset = (canvas_size - inset_size) // 2
        foreground.alpha_composite(
            source.resize((inset_size, inset_size), Image.Resampling.NEAREST),
            (offset, offset),
        )
        foreground.save(output / "ic_videogame_fg.png", optimize=True)

    source.resize((512, 512), Image.Resampling.NEAREST).save(
        RES.parent / "lemuroid_launcher-web.png", optimize=True
    )
    splash = Image.open(SPLASH).convert("RGBA")
    for density, size in {"xhdpi": (320, 180), "xxhdpi": (480, 270), "xxxhdpi": (640, 360)}.items():
        # Fit the full splash without trimming its logo in the TV launcher's
        # fixed 16:9 banner. Keep pixel edges instead of a smoothing filter.
        factor = min(size[0] / splash.width, size[1] / splash.height)
        fitted = splash.resize(
            (round(splash.width * factor), round(splash.height * factor)),
            Image.Resampling.NEAREST,
        )
        banner = Image.new("RGBA", size, (2, 4, 49, 255))
        banner.alpha_composite(fitted, ((size[0] - fitted.width) // 2, (size[1] - fitted.height) // 2))
        banner.convert("RGB").save(RES / f"mipmap-{density}/ic_banner.png", optimize=True)
    print("Generated five launcher densities, round icons, adaptive foregrounds and three TV banners")


if __name__ == "__main__":
    main()
