"""Pinned Next/GLES3 ARMv7/API23 source build. Never changes other cores."""
import argparse
import hashlib
import json
from pathlib import Path
import shutil
import struct
import subprocess
import tarfile

ROOT = Path(__file__).resolve().parents[1]
PIN = '8623e490a8773fcb6c10f424cebbdb0ac44e88ea'
URL = 'https://github.com/libretro/mupen64plus-libretro-nx.git'
NDK = '27.2.12479018'
LIB = 'libn64_arm32_experimental_libretro_android.so'
ADDED = ['libretro/n64_arm32_diagnostics.c', 'libretro/n64_arm32_diagnostics.h',
         'libretro/jni/generate_asm_defines.py']
HEADER_NOTICES = {
    'custom/dependencies/libpng/png.h',
    'custom/dependencies/libzlib/zlib.h',
    'xxHash/xxhash.h',
    'mupen64plus-core/subprojects/minizip/unzip.h',
    'mupen64plus-core/subprojects/minizip/zip.h',
    'mupen64plus-core/subprojects/minizip/ioapi.h',
    'libretro-common/include/libretro.h',
}

def run(args, **kwargs):
    subprocess.run([x.as_posix() if isinstance(x, Path) else str(x) for x in args], check=True, **kwargs)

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
        raise ValueError(f'Refusing unpinned source {actual}')
    patch = ROOT / 'patches/next-arm32.patch'
    diff = subprocess.check_output(['git', '-C', src, 'diff', '--binary', '--no-ext-diff'])
    if not diff:
        run(['git', '-C', src, 'apply', patch])
        run(['git', '-C', src, 'add', '-N', *ADDED])
    elif diff.replace(b'\r\n', b'\n') != patch.read_bytes().replace(b'\r\n', b'\n'):
        raise ValueError(f'Unreviewed changes in {src}; refusing to overwrite')
    return src

def build(args):
    src = source(args.work_dir)
    ndk = args.sdk / 'ndk' / NDK
    with (args.work_dir / 'build.log').open('w') as log:
        run([ndk / 'ndk-build.cmd', '-C', src / 'libretro/jni',
             'NDK_OUT=' + (args.work_dir / 'obj').as_posix(),
             'NDK_LIBS_OUT=' + (args.work_dir / 'libs').as_posix(),
             'GLES3=1', '-j' + args.jobs], stdout=log, stderr=subprocess.STDOUT)

def package(args):
    src = source(args.work_dir)
    target = ROOT / 'src/main/jniLibs/armeabi-v7a' / LIB
    target.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(args.work_dir / 'libs/armeabi-v7a' / LIB, target)
    notices = []
    for path in src.rglob('*'):
        if not path.is_file() or '.git' in path.parts:
            continue
        if (path.name.upper().startswith(('LICENSE', 'LICENCE', 'COPYING', 'COPYRIGHT', 'NOTICE', 'AUTHORS'))
                or 'license' in path.name.lower() or 'licence' in path.name.lower()
                or path.relative_to(src).as_posix() in HEADER_NOTICES
                or any(part.lower() in ('licenses', 'licences') for part in path.relative_to(src).parts[:-1])):
            dest = ROOT / 'src/main/assets/core-licenses/n64-arm32' / path.relative_to(src)
            dest.parent.mkdir(parents=True, exist_ok=True)
            shutil.copy2(path, dest)
            notices.append(dict(file=dest.relative_to(ROOT).as_posix(), sha256=sha(dest)))
    manifest = dict(source=dict(url=URL, commit=PIN), ndk=NDK, api=23,
        abi='armeabi-v7a', version='8623e49-lemuroid-arm32.1',
        components=dict(cpu='Mupen64Plus new_dynarec ARM', rdp='GLideN64 GLES3', rsp=['HLE', 'CXD4']),
        flags=['-O2', '-fcommon', 'ARM mode', 'NEON', 'c++_static'],
        patch_sha256=sha(ROOT / 'patches/next-arm32.patch'),
        library=dict(file=target.relative_to(ROOT).as_posix(), bytes=target.stat().st_size, sha256=sha(target)),
        licenses=sorted(notices, key=lambda r: r['file']),
        notes='Integration/diagnostic candidate, not a new emulator engine or demonstrated TCL optimization. Diagnostic code emission OFF by default.')
    (ROOT / 'manifest.json').write_text(json.dumps(manifest, indent=2) + '\n')
    verify()

def verify():
    manifest = json.loads((ROOT / 'manifest.json').read_text())
    lib = ROOT / manifest['library']['file']
    data = lib.read_bytes()
    assert data[:4] == b'\x7fELF' and data[4] == 1 and struct.unpack_from('<H', data, 18)[0] == 40
    assert sha(lib) == manifest['library']['sha256']
    assert sha(ROOT / 'patches/next-arm32.patch') == manifest['patch_sha256']
    assert manifest['source']['commit'] == PIN
    assert len(list((ROOT / 'src/main/jniLibs').rglob('*.so'))) == 1
    for row in manifest['licenses']:
        assert sha(ROOT / row['file']) == row['sha256']
    print('PASS pinned ARMv7 ELF, patch/notices hashes, single implemented ABI.')

def archive(args):
    src = source(args.work_dir)
    dest = args.source_archive.resolve()
    dest.parent.mkdir(parents=True, exist_ok=True)
    def clean(info):
        return None if '__pycache__' in Path(info.name).parts or info.name.endswith('.pyc') else info
    with tarfile.open(dest, 'w:gz', compresslevel=1) as tar:
        for path in src.rglob('*'):
            if path.is_file() and '.git' not in path.relative_to(src).parts:
                tar.add(path, arcname='next-source/' + path.relative_to(src).as_posix())
        for name in ['patches', 'tools', 'README.md', 'manifest.json']:
            tar.add(ROOT / name, arcname='lemuroid-core-n64-arm32/' + name, filter=clean)
        tar.add(ROOT.parent / 'tools/n64-arm32-validation', arcname='tools/n64-arm32-validation', filter=clean)
    dest.with_suffix(dest.suffix + '.sha256').write_text(sha(dest) + '  ' + dest.name + '\n')
    print('Corresponding source archive:', dest)

if __name__ == '__main__':
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('--work-dir', type=Path, default=Path('C:/Temp/n64a32-20261210'))
    p.add_argument('--sdk', type=Path, default=Path('C:/Temp/lemuroid-android-sdk'))
    p.add_argument('--jobs', default='4')
    p.add_argument('--build', action='store_true')
    p.add_argument('--package', action='store_true')
    p.add_argument('--verify', action='store_true')
    p.add_argument('--source-archive', type=Path)
    args = p.parse_args()
    args.work_dir.mkdir(parents=True, exist_ok=True)
    if args.build: build(args)
    if args.package: package(args)
    if args.verify: verify()
    if args.source_archive: archive(args)
