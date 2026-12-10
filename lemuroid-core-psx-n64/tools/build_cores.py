"""Build the four pinned Android cores. Run --verify to check packaged ELF hashes.

Requires Git, Python, Android NDK 27.2.12479018 and CMake 3.22.1.
Use an SDK junction/work directory without spaces on Windows (ndk-build requirement).
The sources are fetched only from their original repositories at exact commits.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import struct
import subprocess
import tempfile

ROOT = Path(__file__).resolve().parents[1]
SOURCES = {
    'duckstation': ('https://github.com/stenzek/duckstation.git', '573c8370d75d38e922fa7b9f99d9c87c1f913c5d'),
    'beetle': ('https://github.com/libretro/beetle-psx-libretro.git', 'f7878da1395dafc42c1d096d71956c67e152bbeb'),
    'mupen-legacy': ('https://github.com/libretro/mupen64plus-libretro.git', 'ab8134ac90a567581df6de4fc427dd67bfad1b17'),
}
ABIS = {'armeabi-v7a': (1, 40), 'arm64-v8a': (2, 183), 'x86': (1, 3), 'x86_64': (2, 62)}
CORES = ['mednafen_psx', 'mednafen_psx_hw', 'duckstation', 'mupen64plus_legacy']


def run(args, **kwargs):
    subprocess.run([str(x) for x in args], check=True, **kwargs)


def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()


def source(work, name):
    folder = work / name
    url, commit = SOURCES[name]
    if not (folder / '.git').exists():
        run(['git', 'init', folder])
        run(['git', '-C', folder, 'remote', 'add', 'origin', url])
        run(['git', '-C', folder, 'fetch', '--depth', '1', 'origin', commit])
        run(['git', '-C', folder, 'checkout', '--detach', 'FETCH_HEAD'])
    actual = subprocess.check_output(['git', '-C', str(folder), 'rev-parse', 'HEAD']).decode().strip()
    if actual != commit:
        raise ValueError(f'Unexpected source commit in {folder}: {actual}')
    patch = ROOT / 'patches' / (name + '.patch')
    changes = subprocess.check_output(['git', '-C', str(folder), 'diff', '--binary', '--no-ext-diff'])
    if not changes:
        run(['git', '-C', folder, 'apply', patch])
    elif changes.replace(b'\r\n', b'\n') != patch.read_bytes().replace(b'\r\n', b'\n'):
        raise ValueError(f'Unreviewed source changes in {folder}; refusing to overwrite')
    if name == 'mupen-legacy':
        shutil.copytree(ROOT / 'patches/mupen-jni', folder / 'jni', dirs_exist_ok=True)
    return folder


def verify():
    manifest = json.loads((ROOT / 'manifest.json').read_text())
    for row in manifest['libraries']:
        path = ROOT / row['file']
        data = path.read_bytes()
        assert digest(path) == row['sha256'], path
        assert data[:4] == b'\x7fELF', path
        assert (data[4], struct.unpack_from('<H', data, 18)[0]) == ABIS[row['abi']], path
    assert {(r['core'], r['abi']) for r in manifest['libraries']} == {(c, a) for c in CORES for a in ABIS}
    for name, expected in manifest['patches'].items():
        assert digest(ROOT / name) == expected, name
    print('Verified 16 pinned ELF libraries and integration patches.')


def build(args):
    work = args.work_dir.resolve()
    sdk = args.sdk.resolve()
    ndk = sdk / 'ndk/27.2.12479018'
    cmake = sdk / 'cmake/3.22.1/bin/cmake.exe'
    ninja = sdk / 'cmake/3.22.1/bin/ninja.exe'
    for core in args.cores:
        name = 'beetle' if core.startswith('mednafen') else 'duckstation' if core == 'duckstation' else 'mupen-legacy'
        src = source(work, name)
        for abi in args.abis:
            log = work / (core + '-' + abi + '.log')
            with log.open('w') as output:
                if core == 'duckstation':
                    build_dir = work / ('build-duck-' + abi)
                    run([cmake, '-S', src, '-B', build_dir, '-G', 'Ninja',
                         '-DCMAKE_TOOLCHAIN_FILE=' + str(ndk / 'build/cmake/android.toolchain.cmake'),
                         '-DCMAKE_MAKE_PROGRAM=' + str(ninja), '-DANDROID_ABI=' + abi,
                         '-DANDROID_PLATFORM=android-23', '-DANDROID_STL=c++_static',
                         '-DCMAKE_BUILD_TYPE=Release', '-DBUILD_LIBRETRO_CORE=ON', '-DUSE_EGL=OFF'], stdout=output, stderr=subprocess.STDOUT)
                    run([cmake, '--build', build_dir, '--target', 'duckstation_libretro', '-j', args.jobs], stdout=output, stderr=subprocess.STDOUT)
                else:
                    command = [ndk / 'ndk-build.cmd', '-C', src, 'APP_ABI=' + abi, 'APP_PLATFORM=android-23', '-j' + args.jobs]
                    if name == 'beetle':
                        command += ['HAVE_LIGHTREC=0']
                        if core.endswith('_hw'):
                            command += ['HAVE_HW=1', 'NDK_OUT=' + str(work / 'beetle-hw-obj'), 'NDK_LIBS_OUT=' + str(work / 'beetle-hw-libs')]
                    run(command, stdout=output, stderr=subprocess.STDOUT)
            print('Built', core, abi, flush=True)


def package(args):
    work = args.work_dir.resolve()
    ndk = args.sdk.resolve() / 'ndk/27.2.12479018/toolchains/llvm/prebuilt/windows-x86_64/bin'
    rows = []
    for core in CORES:
        for abi in ABIS:
            if core == 'duckstation':
                build_dir = work / ('build-duck-' + abi)
                if abi == 'arm64-v8a' and not build_dir.exists():
                    build_dir = work / 'build-duck-arm64'
                original = build_dir / 'duckstation_libretro_android.so'
            elif core == 'mednafen_psx':
                original = work / 'beetle/libs' / abi / 'libretro.so'
            elif core == 'mednafen_psx_hw':
                original = work / 'beetle-hw-libs' / abi / 'libretro.so'
            else:
                original = work / 'mupen-legacy/libs' / abi / 'libmupen64plus_legacy_libretro_android.so'
            target = ROOT / 'src/main/jniLibs' / abi / ('lib' + core + '_libretro_android.so')
            target.parent.mkdir(parents=True, exist_ok=True)
            # LLVM's Windows file replacement can fail beyond MAX_PATH. Strip in
            # a short temporary directory, then publish only the completed ELF.
            with tempfile.TemporaryDirectory(prefix='core-package-') as temporary:
                staged = Path(temporary) / 'core.so'
                shutil.copy2(original, staged)
                run([ndk / 'llvm-strip.exe', '--strip-unneeded', staged])
                shutil.copy2(staged, target)
            rows.append(dict(core=core, abi=abi, file=target.relative_to(ROOT).as_posix(), sha256=digest(target), bytes=target.stat().st_size))
    patches = {p.relative_to(ROOT).as_posix(): digest(p) for p in (ROOT / 'patches').rglob('*') if p.is_file()}
    manifest = dict(retrieved_utc='2026-12-10', sources=SOURCES, ndk='27.2.12479018', api=23,
                    notes='Source builds with reviewed Android compatibility patches. No publisher signature or gameplay certification implied.',
                    patches=patches, libraries=rows)
    (ROOT / 'manifest.json').write_text(json.dumps(manifest, indent=2) + '\n')
    verify()


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--verify', action='store_true')
    parser.add_argument('--build', action='store_true')
    parser.add_argument('--package', action='store_true')
    parser.add_argument('--work-dir', type=Path, default=Path('C:/Temp/lemuroid-psx-n64-20261210'))
    parser.add_argument('--sdk', type=Path, default=Path(os.environ.get('ANDROID_HOME', 'C:/Temp/lemuroid-android-sdk')))
    parser.add_argument('--abis', nargs='+', choices=ABIS, default=list(ABIS))
    parser.add_argument('--cores', nargs='+', choices=CORES, default=CORES)
    parser.add_argument('--jobs', default='4')
    args = parser.parse_args()
    if args.build: build(args)
    if args.package: package(args)
    if args.verify or not (args.build or args.package): verify()
