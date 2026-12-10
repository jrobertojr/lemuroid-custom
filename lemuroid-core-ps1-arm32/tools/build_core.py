"""Reproduce the ARMv7-only experimental core; never changes another core/cache.

Python, Git, CMake3.22.1 and NDK27.2.12479018 required. Use short paths on Windows.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import struct
import subprocess
import tarfile
import tempfile

ROOT = Path(__file__).resolve().parents[1]
PIN = '631f0fb31b809e0f889d7c551fe695788e39c1d3'
URL = 'https://github.com/libretro/swanstation.git'
NDK = '27.2.12479018'
LIB = 'ps1_arm32_experimental_libretro_android.so'

def run(args, **kwargs):
    subprocess.run([str(x) for x in args], check=True, **kwargs)

def sha(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()

def source(work):
    src = work / 'src'
    if not (src / '.git').exists():
        run(['git', 'init', src])
        run(['git', '-C', src, 'remote', 'add', 'origin', URL])
        run(['git', '-C', src, 'fetch', '--depth', '1', 'origin', PIN])
        run(['git', '-C', src, 'checkout', '--detach', 'FETCH_HEAD'])
    actual = subprocess.check_output(['git', '-C', src, 'rev-parse', 'HEAD']).decode().strip()
    if actual != PIN:
        raise ValueError(f'Refusing unpinned source: {actual}')
    patch = ROOT / 'patches/swanstation.patch'
    diff = subprocess.check_output(['git', '-C', src, 'diff', '--binary', '--no-ext-diff'])
    if not diff:
        run(['git', '-C', src, 'apply', patch])
        # Mark only our new tracked header, so future runs compare the complete diff.
        run(['git', '-C', src, 'add', '-N', 'src/libretro/software_framebuffer_border.h'])
    elif diff.replace(b'\r\n', b'\n') != patch.read_bytes().replace(b'\r\n', b'\n'):
        raise ValueError(f'Unreviewed changes in {src}; refusing to overwrite')
    return src

def verify():
    manifest = json.loads((ROOT / 'manifest.json').read_text())
    lib = ROOT / manifest['library']['file']
    data = lib.read_bytes()
    assert data[:4] == b'\x7fELF' and data[4] == 1 and struct.unpack_from('<H', data, 18)[0] == 40
    assert sha(lib) == manifest['library']['sha256']
    assert sha(ROOT / 'patches/swanstation.patch') == manifest['patch_sha256']
    assert manifest['source']['commit'] == PIN
    assert len(list((ROOT / 'src/main/jniLibs').rglob('*.so'))) == 1
    for row in manifest['licenses']:
        assert sha(ROOT / row['file']) == row['sha256']
    print('PASS: pinned ARM32 ELF, patch and license hashes; API23 recipe.')

def build(args):
    src = source(args.work_dir)
    cmake = args.sdk / 'cmake/3.22.1/bin/cmake.exe'
    ndk = args.sdk / 'ndk' / NDK
    out = args.work_dir / 'candidate'
    with (args.work_dir / 'build-candidate.log').open('w') as log:
        run([cmake, '-S', src, '-B', out, '-G', 'Ninja',
             '-DCMAKE_TOOLCHAIN_FILE=' + str(ndk / 'build/cmake/android.toolchain.cmake'),
             '-DCMAKE_MAKE_PROGRAM=' + str(args.sdk / 'cmake/3.22.1/bin/ninja.exe'),
             '-DANDROID_ABI=armeabi-v7a', '-DANDROID_PLATFORM=android-23',
             '-DANDROID_STL=c++_static', '-DCMAKE_BUILD_TYPE=Release'], stdout=log, stderr=subprocess.STDOUT)
        run([cmake, '--build', out, '--target', 'swanstation_libretro', '-j', args.jobs], stdout=log, stderr=subprocess.STDOUT)

def package(args):
    src = source(args.work_dir)
    target = ROOT / 'src/main/jniLibs/armeabi-v7a' / ('lib' + LIB)
    target.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix='ps1-arm32-package-') as temp:
        stage = Path(temp) / 'core.so'
        shutil.copy2(args.work_dir / 'candidate' / LIB, stage)
        run([args.sdk / 'ndk' / NDK / 'toolchains/llvm/prebuilt/windows-x86_64/bin/llvm-strip.exe', '--strip-unneeded', stage])
        shutil.copy2(stage, target)
    notices = []
    for path in src.rglob('*'):
        if not path.is_file() or '.git' in path.parts:
            continue
        if path.name.upper().startswith(('LICENSE', 'LICENCE', 'COPYING', 'COPYRIGHT', 'NOTICE', 'AUTHORS')):
            dest = ROOT / 'src/main/assets/core-licenses/ps1-arm32' / path.relative_to(src)
            dest.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(path, dest)
            notices.append({'file': dest.relative_to(ROOT).as_posix(), 'sha256': sha(dest)})
    manifest = dict(source=dict(url=URL, commit=PIN), ndk=NDK, cmake='3.22.1', api=23,
        abi='armeabi-v7a', version='631f0fb-lemuroid-arm32.1',
        patch_sha256=sha(ROOT / 'patches/swanstation.patch'),
        library=dict(file=target.relative_to(ROOT).as_posix(), bytes=target.stat().st_size, sha256=sha(target)),
        licenses=sorted(notices, key=lambda r: r['file']),
        notes='Integration/correctness candidate. No TCL performance or GPU gameplay certification.')
    (ROOT / 'manifest.json').write_text(json.dumps(manifest, indent=2) + '\n')
    verify()

def archive(args):
    src = source(args.work_dir)
    dest = args.source_archive.resolve()
    dest.parent.mkdir(parents=True, exist_ok=True)
    def source_filter(info):
        parts=Path(info.name).parts
        return None if '__pycache__' in parts or info.name.endswith('.pyc') else info
    with tarfile.open(dest, 'w:gz') as tar:
        for path in src.rglob('*'):
            if path.is_file() and '.git' not in path.relative_to(src).parts:
                tar.add(path, arcname='swanstation-source/' + path.relative_to(src).as_posix())
        for name in ['patches', 'tools', 'README.md', 'manifest.json']:
            tar.add(ROOT / name, arcname='lemuroid-core-ps1-arm32/' + name, filter=source_filter)
        tar.add(ROOT.parent / 'tools/validation/ps1-arm32', arcname='tools/validation/ps1-arm32', filter=source_filter)
        tar.add(ROOT.parent / 'tools/validation/psx-n64/core_lifecycle_probe.cpp', arcname='tools/validation/psx-n64/core_lifecycle_probe.cpp')
    dest.with_suffix(dest.suffix + '.sha256').write_text(sha(dest) + '  ' + dest.name + '\n')
    print('Corresponding patched sources, bundled dependencies, notices and recipe:', dest)

if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--work-dir', type=Path, default=Path('C:/Temp/ps1a32-20261210'))
    parser.add_argument('--sdk', type=Path, default=Path(os.environ.get('ANDROID_HOME', 'C:/Temp/lemuroid-android-sdk')))
    parser.add_argument('--jobs', default='4')
    parser.add_argument('--build', action='store_true')
    parser.add_argument('--package', action='store_true')
    parser.add_argument('--verify', action='store_true')
    parser.add_argument('--source-archive', type=Path)
    args = parser.parse_args()
    args.work_dir.mkdir(parents=True, exist_ok=True)
    if args.build: build(args)
    if args.package: package(args)
    if args.source_archive: archive(args)
    if args.verify or not (args.build or args.package or args.source_archive): verify()
