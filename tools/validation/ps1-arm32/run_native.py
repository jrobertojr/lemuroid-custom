"""Build and run isolated ARM32 regression probes on an explicitly selected adb device.

Uses an original synthetic BIOS replacement, never player ROMs/BIOS/saves.
Requires the pinned patched source from build_core.py. Output is integration/correctness,
not sustained performance, GPU rendering, audible audio or physical-controller evidence.
"""
import argparse
import os
from pathlib import Path
import subprocess
import sys
from make_test_bios import generate

ROOT=Path(__file__).resolve().parents[3]
def run(cmd, **kwargs):
    print(' '.join(map(str,cmd)), flush=True)
    subprocess.run(list(map(str,cmd)),check=True,**kwargs)

parser=argparse.ArgumentParser(description=__doc__)
parser.add_argument('--serial',required=True)
parser.add_argument('--work',type=Path,default=Path('C:/Temp/ps1a32-20261210'))
parser.add_argument('--sdk',type=Path,default=Path('C:/Temp/lemuroid-android-sdk'))
args=parser.parse_args()
src=args.work/'src'
out=args.work/'probes'
out.mkdir(exist_ok=True)
llvm=args.sdk/'ndk/27.2.12479018/toolchains/llvm/prebuilt/windows-x86_64/bin'
clang=llvm/'clang.exe'
cxx=llvm/'clang++.exe'
ccflags=['--target=armv7a-linux-androideabi23','-fPIE','-pie','-O2']
run([cxx,*ccflags,'-static-libstdc++','-I'+str(src/'src/libretro'),ROOT/'tools/validation/ps1-arm32/border_probe.cpp','-o',out/'border'])
run([cxx,*ccflags,'-static-libstdc++','-I'+str(src/'dep/libretro-common/include'),ROOT/'tools/validation/psx-n64/core_lifecycle_probe.cpp','-ldl','-o',out/'lifecycle'])
run([cxx,*ccflags,'-static-libstdc++','-I'+str(src/'dep/libretro-common/include'),ROOT/'tools/validation/ps1-arm32/runtime_probe.cpp','-ldl','-lEGL','-lGLESv3','-o',out/'runtime'])
generate(out/'bios.bin')
adb=[args.sdk/'platform-tools/adb.exe','-s',args.serial]
remote='/data/local/tmp/ps1-arm32-20261210'
run([*adb,'shell','mkdir','-p',remote])
for name in ['border','lifecycle','runtime']:
    run([*adb,'push',out/name,remote+'/'+name])
lib=ROOT/'lemuroid-core-ps1-arm32/src/main/jniLibs/armeabi-v7a/libps1_arm32_experimental_libretro_android.so'
run([*adb,'push',lib,remote+'/candidate.so'])
run([*adb,'shell','chmod','700',remote+'/border',remote+'/lifecycle',remote+'/runtime'])
run([*adb,'shell',remote+'/border'])
run([*adb,'shell',remote+'/lifecycle',remote+'/candidate.so',remote,'swanstation_CPU_ExecutionMode','swanstation_GPU_Renderer'])
folder=remote+'/synthetic'
run([*adb,'shell','mkdir','-p',folder])
run([*adb,'push',out/'bios.bin',folder+'/bios.bin'])
run([*adb,'shell',remote+'/runtime',remote+'/candidate.so',folder])
run([*adb,'shell',remote+'/runtime',remote+'/candidate.so',folder,'--gles'])
run([*adb,'shell',remote+'/runtime',remote+'/candidate.so',folder,'--gles','--active-destroy'])
