"""Package verified GitHub Trees snapshots as deterministic, names-only artwork indexes.

No artwork or ROMs are downloaded. Supply <repo>.json and <repo>.provenance.json
snapshots from the official libretro-thumbnails organization. Records are pinned to
Git tree SHA and input SHA256; truncated trees or inconsistent provenance fail closed.
"""
import argparse
import gzip
import hashlib
import json
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[2]

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--metadata-dir', type=Path, required=True)
    parser.add_argument('--output-dir', type=Path, default=ROOT / 'lemuroid-app/src/main/assets/game-media-index')
    args = parser.parse_args()
    records = []
    for evidence in sorted(args.metadata_dir.glob('*.provenance.json')):
        meta = json.loads(evidence.read_text(encoding='utf-8'))
        repo, kind = meta['repo'], meta['type']
        assert re.fullmatch(r'[A-Za-z0-9_().-]+', repo), repo
        assert kind in ('Named_Boxarts', 'Named_Snaps', 'Named_Titles')
        raw = (args.metadata_dir / f'{repo}.json').read_bytes()
        assert hashlib.sha256(raw).hexdigest() == meta['snapshotSha256']
        tree = json.loads(raw)
        assert tree.get('truncated') is False and tree['sha'] == meta['sha']
        assert meta['url'].startswith(f'https://api.github.com/repos/libretro-thumbnails/{repo}/git/trees/')
        files = sorted({entry['path'] for entry in tree['tree'] if entry.get('type') == 'blob'
            and entry['path'].lower().endswith('.png') and '/' not in entry['path']
            and '\\' not in entry['path'] and '\n' not in entry['path'] and len(entry['path']) <= 1024})
        assert len(files) == meta['pngCount'] and 0 < len(files) < 30000
        plain = ('\n'.join(files) + '\n').encode('utf-8')
        assert len(plain) < 2 * 1024 * 1024
        packed = gzip.compress(plain, mtime=0)
        target = args.output_dir / repo / f'{kind}.idx'
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_bytes(packed)
        records.append({**meta, 'file': f'{repo}/{kind}.idx', 'packedBytes': len(packed),
            'unpackedBytes': len(plain), 'packedSha256': hashlib.sha256(packed).hexdigest()})
    assert records, 'No snapshots supplied'
    (args.output_dir / 'manifest.json').write_text(json.dumps({'version': 1, 'source':
        'https://github.com/libretro-thumbnails', 'contents': 'Filenames only; no third-party image bytes.',
        'indexes': records}, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    print(f"{len(records)} indexes, {sum(r['pngCount'] for r in records)} filenames, {sum(r['packedBytes'] for r in records)} compressed bytes")

if __name__ == '__main__':
    main()
