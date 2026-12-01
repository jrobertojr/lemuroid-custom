"""Map the requested PSP catalogs to existing Libretro thumbnail filenames.

Reads JSON metadata and a complete GitHub tree only; never downloads games or
copies third-party artwork into the APK. Matching uses the full normalized title,
prefers the same region and does not infer ROM revision or CRC compatibility.
"""
import argparse
from collections import defaultdict
import json
from pathlib import Path
import re

ROOT = Path(__file__).resolve().parents[2]
REPO = 'Sony_-_PlayStation_Portable'
REGION = re.compile(r'\((USA|Europe|Japan|Asia|World)(?:\)|,)', re.I)


def title_key(name):
    name = re.sub(r'\([^)]*\)|\[[^]]*\]', '', name).casefold()
    return ''.join(char for char in name if char.isalnum())


def region(name):
    match = REGION.search(name)
    return match.group(1).casefold() if match else ''


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--metadata-dir', type=Path, required=True)
    args = parser.parse_args()
    tree = json.loads((args.metadata_dir / 'libretro-psp-tree.json').read_text(encoding='utf-8'))
    if tree.get('truncated'):
        raise ValueError('Refuse an incomplete thumbnail tree')
    indexes = {kind: defaultdict(list) for kind in ['Named_Boxarts', 'Named_Snaps', 'Named_Titles']}
    for entry in tree['tree']:
        path = entry['path'].split('/')
        if len(path) == 2 and path[0] in indexes and path[1].endswith('.png'):
            stem = path[1][:-4]
            indexes[path[0]][title_key(stem)].append(stem)

    def match(kind, title):
        choices = indexes[kind].get(title_key(title), [])
        choices = sorted(choices, key=lambda name: (region(name) != region(title), len(name), name))
        return choices[0] if choices else ''

    entries = {}
    for identifier, extension in [('psp-cso-collection', '.cso'), ('PSNCollectionByGhostware', '.iso')]:
        metadata = json.loads((args.metadata_dir / f'{identifier}.json').read_text(encoding='utf-8'))
        for file in metadata.get('files', []):
            name = file.get('name', '')
            if not name.lower().endswith(extension) or file.get('private') in [True, 1, 'true', '1']:
                continue
            title = name.rsplit('/', 1)[-1][:-len(extension)]
            mapped = [match(kind, title) for kind in indexes]
            if any(mapped):
                entries[name] = mapped
    output = ROOT / 'lemuroid-app/src/main/assets/locadoura/data/art/psp.json'
    payload = {'id': 'psp', 'repo': REPO, 'sourceCommit': tree['sha'], 'entries': entries}
    output.write_text(json.dumps(payload, ensure_ascii=False, separators=(',', ':')), encoding='utf-8')
    print(f'Mapped {len(entries)} PSP filenames; {sum(bool(v[0]) for v in entries.values())} with boxart; {output.stat().st_size} bytes')


if __name__ == '__main__':
    main()
