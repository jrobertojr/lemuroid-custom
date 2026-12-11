"""Verify and copy one signed, single-ABI release APK into the release evidence folder."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import zipfile

ROOT = Path(__file__).resolve().parents[2]
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--apk', required=True, type=Path)
parser.add_argument('--abi', required=True, choices=['armeabi-v7a', 'arm64-v8a'])
parser.add_argument('--version', required=True)
parser.add_argument('--version-code', required=True, type=int)
args = parser.parse_args()
sdk = Path(os.environ['LOCALAPPDATA']) / 'Android/Sdk/build-tools/35.0.0'
rows = json.loads((ROOT / 'lemuroid-core-psx-n64/manifest.json').read_text())['libraries']
candidate_manifest = json.loads((ROOT / 'lemuroid-core-ps1-arm32/manifest.json').read_text())
candidate = [dict(candidate_manifest['library'], abi=candidate_manifest['abi'])]
n64_manifest_path = ROOT / 'lemuroid-core-n64-arm32/manifest.json'
n64_manifest = json.loads(n64_manifest_path.read_text()) if n64_manifest_path.exists() else None
if n64_manifest:
    candidate.append(dict(n64_manifest['library'], abi=n64_manifest['abi']))
with zipfile.ZipFile(args.apk) as archive:
    assert archive.testzip() is None, 'APK ZIP integrity failure'
    assert {n.split('/')[1] for n in archive.namelist() if n.startswith('lib/')} == {args.abi}
    assets = ROOT / 'lemuroid-app/src/main/assets'
    media_assets = [*(assets / 'locadoura').rglob('*'), *(assets / 'game-media-index').rglob('*')]
    expected_catalog_entries = {'assets/' + p.relative_to(assets).as_posix() for p in (assets / 'locadoura').rglob('*') if p.is_file()}
    assert {n for n in archive.namelist() if n.startswith('assets/locadoura/')} == expected_catalog_entries, 'Unexpected or missing Locadora assets'
    expected_index_entries = {'assets/' + p.relative_to(assets).as_posix() for p in (assets / 'game-media-index').rglob('*') if p.is_file()}
    assert {n for n in archive.namelist() if n.startswith('assets/game-media-index/')} == expected_index_entries, 'Unexpected or missing media index assets'
    for source in media_assets:
        if source.is_file():
            entry = 'assets/' + source.relative_to(assets).as_posix()
            assert archive.read(entry) == source.read_bytes(), 'Packaged media asset differs: ' + entry
    for row in rows:
        if row['abi'] == args.abi:
            entry = 'lib/' + args.abi + '/' + Path(row['file']).name
            assert hashlib.sha256(archive.read(entry)).hexdigest() == row['sha256'], entry
    if n64_manifest:
        for notice in n64_manifest['licenses']:
            entry = notice['file'].removeprefix('src/main/')
            assert hashlib.sha256(archive.read(entry)).hexdigest() == notice['sha256'], entry
    for row in candidate:
        entry = 'lib/' + row['abi'] + '/' + Path(row['file']).name
        if row['abi'] == args.abi:
            assert hashlib.sha256(archive.read(entry)).hexdigest() == row['sha256'], entry
        else:
            assert entry not in archive.namelist(), 'Candidate must not leak into another ABI APK'
badging = subprocess.check_output([str(sdk / 'aapt.exe'), 'dump', 'badging', str(args.apk)]).decode('utf-8')
assert f"name='com.swordfish.lemuroid.debug' versionCode='{args.version_code}' versionName='{args.version}-DEBUG'" in badging.splitlines()[0]
certificates = subprocess.check_output([str(sdk / 'apksigner.bat'), 'verify', '--print-certs', str(args.apk)]).decode('utf-8')
signer = 'ce3ebf1d972c09583470e184d9b86edd20eb4679fedc632d31ac9f58e8741fc8'
assert 'certificate SHA-256 digest: ' + signer in certificates
out = ROOT / ('build/release-' + args.version)
out.mkdir(parents=True, exist_ok=True)
target = out / (('VideoGame-' + args.version + '-') + args.abi + '.apk')
shutil.copy2(args.apk, target)
info = dict(file=target.name, abi=args.abi, bytes=target.stat().st_size,
            sha256=hashlib.sha256(target.read_bytes()).hexdigest(), package='com.swordfish.lemuroid.debug',
            versionCode=args.version_code, versionName=args.version + '-DEBUG', signerSha256=signer)
(out / ('apk-' + args.abi + '.json')).write_text(json.dumps(info, indent=2) + '\n')
print(json.dumps(info))
