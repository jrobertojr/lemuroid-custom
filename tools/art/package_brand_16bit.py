"""Export generated art to small, lossless Android resources; originals stay untouched."""
from pathlib import Path
from PIL import Image
import hashlib
import json
import shutil

ROOT = Path(__file__).resolve().parents[2]
SOURCE = ROOT / 'art-source/brand-16bit-20261130'
RES = ROOT / 'lemuroid-app/src/main/res/drawable-nodpi'

def export(source, name, size, colors, resource_dir=RES):
    image = Image.open(SOURCE / source).convert('RGB').resize(size, Image.Resampling.NEAREST)
    image = image.quantize(colors=colors, method=Image.Quantize.MEDIANCUT, dither=Image.Dither.NONE).convert('RGB')
    resource_dir.mkdir(parents=True, exist_ok=True)
    target = resource_dir / name
    if target.suffix == '.webp':
        image.save(target, lossless=True, method=6, exact=True)
    else:
        image.save(target, optimize=True)
    return {'file': str(target.relative_to(ROOT)), 'size': list(size), 'colors': len(image.getcolors(1000000)), 'bytes': target.stat().st_size, 'sha256': hashlib.sha256(target.read_bytes()).hexdigest()}

def main():
    records = []
    for key in ['play', 'locadora', 'multiplayer']:
        records.append(export(f'{key}-original.png', f'dashboard_module_{key}.webp', (320, 180), 64))
    records.append(export('splash-original.png', 'splash_videogame.webp', (320, 240), 64))
    records.append(export('splash-portrait-original.png', 'splash_videogame.webp', (216, 480), 64,
                          RES.parent / 'drawable-port-nodpi'))
    records.append(export('play-original.png', 'loading_16bit.webp', (320, 180), 64))
    records.append(export('brand-original.png', 'brand_16bit.png', (128, 128), 48))
    web = ROOT / 'lemuroid-app/src/main/assets/locadoura/assets/img'
    shutil.copyfile(RES / 'loading_16bit.webp', web / 'loading-16bit.webp')
    shutil.copyfile(RES / 'brand_16bit.png', web / 'brand-16bit.png')
    (SOURCE / 'exports.json').write_text(json.dumps(records, indent=2), encoding='utf-8')
    print(json.dumps(records, indent=2))

if __name__ == '__main__':
    main()
