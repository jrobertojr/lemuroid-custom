"""Verify and copy one signed, single-ABI 1.17.23 APK into the release evidence folder."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import zipfile

ROOT = Path(__file__).resolve().parents[3]
parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument('--apk', required=True, type=Path)
parser.add_argument('--abi', required=True, choices=['armeabi-v7a', 'arm64-v8a'])
args = parser.parse_args()
sdk = Path(os.environ['LOCALAPPDATA']) / 'Android/Sdk/build-tools/35.0.0'
rows = json.loads((ROOT / 'lemuroid-core-psx-n64/manifest.json').read_text())['libraries']
with zipfile.ZipFile(args.apk) as archive:
    assert archive.testzip() is None, 'APK ZIP integrity failure'
    assert {n.split('/')[1] for n in archive.namelist() if n.startswith('lib/')} == {args.abi}
    for row in rows:
        if row['abi'] == args.abi:
            entry = 'lib/' + args.abi + '/' + Path(row['file']).name
            assert hashlib.sha256(archive.read(entry)).hexdigest() == row['sha256'], entry
badging = subprocess.check_output([str(sdk / 'aapt.exe'), 'dump', 'badging', str(args.apk)]).decode('utf-8')
assert "name='com.swordfish.lemuroid.debug' versionCode='275' versionName='1.17.23-DEBUG'" in badging.splitlines()[0]
certificates = subprocess.check_output([str(sdk / 'apksigner.bat'), 'verify', '--print-certs', str(args.apk)]).decode('utf-8')
signer = 'ce3ebf1d972c09583470e184d9b86edd20eb4679fedc632d31ac9f58e8741fc8'
assert 'certificate SHA-256 digest: ' + signer in certificates
out = ROOT / 'build/core-options-20261210'
out.mkdir(parents=True, exist_ok=True)
target = out / ('VideoGame-1.17.23-' + args.abi + '.apk')
shutil.copy2(args.apk, target)
info = dict(file=target.name, abi=args.abi, bytes=target.stat().st_size,
            sha256=hashlib.sha256(target.read_bytes()).hexdigest(), package='com.swordfish.lemuroid.debug',
            versionCode=275, versionName='1.17.23-DEBUG', signerSha256=signer)
(out / ('apk-' + args.abi + '.json')).write_text(json.dumps(info, indent=2) + '\n')
print(json.dumps(info))
