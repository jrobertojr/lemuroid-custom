"""Verify a local ARM32 test APK, preserving existing native cores and identity."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import zipfile

ROOT = Path(__file__).resolve().parents[2]


def sha(data):
    return hashlib.sha256(data).hexdigest()


parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--apk", required=True, type=Path)
parser.add_argument("--source-checkout", type=Path)
args = parser.parse_args()
manifest = json.loads((ROOT / "lemuroid-core-n64-arm32/manifest.json").read_text())
out = ROOT / "build/n64-arm32-20261210"
out.mkdir(parents=True, exist_ok=True)
verified = []
with zipfile.ZipFile(args.apk) as apk:
    assert apk.testzip() is None
    assert {n.split('/')[1] for n in apk.namelist() if n.startswith('lib/')} == {'armeabi-v7a'}
    # Each pre-existing packaged core must remain byte-for-byte equal to its repository input.
    for module in ['lemuroid-core-alternatives', 'lemuroid-core-psx-n64', 'lemuroid-core-ps1-arm32',
                   'lemuroid-core-noods', 'lemuroid-core-desmume2015', 'lemuroid-core-dsperate',
                   'lemuroid-core-n64-arm32']:
        for lib in (ROOT / module / 'src/main/jniLibs/armeabi-v7a').glob('*.so'):
            entry = 'lib/armeabi-v7a/' + lib.name
            digest = sha(lib.read_bytes())
            assert sha(apk.read(entry)) == digest, entry
            verified.append(dict(module=module, file=entry, sha256=digest))
    lib = manifest['library']
    assert sha(apk.read('lib/armeabi-v7a/' + Path(lib['file']).name)) == lib['sha256']
    for notice in manifest['licenses']:
        entry = notice['file'].removeprefix('src/main/')
        assert sha(apk.read(entry)) == notice['sha256'], entry

bt = Path(os.environ['LOCALAPPDATA']) / 'Android/Sdk/build-tools/35.0.0'
badging = subprocess.check_output([str(bt/'aapt.exe'), 'dump', 'badging', str(args.apk)]).decode('utf8')
assert "name='com.swordfish.lemuroid.debug' versionCode='277' versionName='1.17.25-DEBUG'" in badging.splitlines()[0]
cert = subprocess.check_output([str(bt/'apksigner.bat'), 'verify', '--print-certs', str(args.apk)]).decode('utf8')
signer = 'ce3ebf1d972c09583470e184d9b86edd20eb4679fedc632d31ac9f58e8741fc8'
assert 'certificate SHA-256 digest: ' + signer in cert
target = out / 'VideoGame-N64-ARM32-Experimental-test.apk'
shutil.copy2(args.apk, target)
evidence = dict(file=target.name, bytes=target.stat().st_size, sha256=sha(target.read_bytes()),
                package='com.swordfish.lemuroid.debug', versionCode=277, versionName='1.17.25-DEBUG',
                signerSha256=signer, nativeLibraries=verified, published=False)
(out/'apk-manifest.json').write_text(json.dumps(evidence, indent=2)+'\n')
if args.source_checkout:
    staged = json.loads((out/'isolated-inputs.json').read_text())
    checkout = args.source_checkout.resolve()
    assert subprocess.check_output(['git', '-C', str(checkout), 'rev-parse', 'HEAD']).decode().strip() == staged['base']
    with zipfile.ZipFile(out/'n64-arm32-app-integration-source.zip', 'w', zipfile.ZIP_DEFLATED) as bundle:
        bundle.writestr('README.txt', 'Base Git commit: '+staged['base']+'\n'
            'Apply overlay/ to that clean repository checkout. Build the native module using its recipe\n'
            'and the separately supplied corresponding source archive; native binaries are omitted here.\n'
            'The overlay preserves the exact app integration tested in the isolated checkout.\n')
        for row in staged['files']:
            path = checkout/row['file']
            assert sha(path.read_bytes()) == row['sha256'], row['file']
            if path.suffix != '.so':
                bundle.write(path, 'overlay/'+row['file'])
        bundle.writestr('isolated-inputs.json', json.dumps(staged, indent=2)+'\n')
        bundle.writestr('integration.patch', subprocess.check_output(['git', '-C', str(checkout), 'diff', '--binary', staged['base']]))
        for script in ['package_n64_arm32_test.py', 'stage_n64_arm32_checkout.py']:
            bundle.write(Path(__file__).with_name(script), 'overlay/tools/validation/'+script)
    with zipfile.ZipFile(out/'n64-arm32-app-integration-source.zip') as bundle:
        assert bundle.testzip() is None
print(json.dumps({k: v for k, v in evidence.items() if k != 'nativeLibraries'}))
