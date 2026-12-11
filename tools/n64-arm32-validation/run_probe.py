"""Build and run isolated ARM32 synthetic N64 diagnostics on an explicit device.

Does not install/launch the application or access player data. CC0.
"""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import sys

ROOT = Path(__file__).resolve().parent


def run(cmd, **kwargs):
    print('RUN', subprocess.list2cmdline([str(x) for x in cmd]), flush=True)
    return subprocess.run([str(x) for x in cmd], check=True, **kwargs)


def main():
    p = argparse.ArgumentParser()
    p.add_argument('--sdk', type=Path, default=Path(os.environ['LOCALAPPDATA'])/'Android/Sdk')
    p.add_argument('--source', type=Path, required=True, help='Pinned Next source tree, for libretro.h')
    p.add_argument('--core', type=Path, required=True)
    p.add_argument('--output', type=Path, required=True)
    p.add_argument('--serial', required=True)
    p.add_argument('--frames', type=int, default=120)
    p.add_argument('--build-only', action='store_true')
    p.add_argument('--baseline', action='store_true', help='Allow uninstrumented existing cores; JIT execution stays unknown')
    a = p.parse_args()
    a.output.mkdir(parents=True, exist_ok=True)
    exe = a.output/'probe'
    compiler = a.sdk/'ndk/27.2.12479018/toolchains/llvm/prebuilt/windows-x86_64/bin/clang++.exe'
    include = a.source/'libretro-common/include'
    run([compiler, '--target=armv7a-linux-androideabi23', '-std=c++17', '-O2', '-static-libstdc++',
         '-I'+str(include), ROOT/'probe.cpp', '-o', exe, '-ldl', '-lEGL', '-lGLESv3'])
    run([sys.executable, ROOT/'fixture.py', a.output/'fixture.z64'])
    adb = [a.sdk/'platform-tools/adb.exe', '-s', a.serial]
    def prop(name):
        return subprocess.check_output([str(x) for x in adb+['shell', 'getprop', name]], timeout=15).decode('utf8').strip()
    device = {} if a.build_only else {name: prop(name) for name in [
        'ro.product.manufacturer', 'ro.product.model', 'ro.build.version.sdk', 'ro.product.cpu.abilist']}
    result = {'device_serial': a.serial, 'tcl': device.get('ro.product.manufacturer', '').lower() == 'tcl',
              'device': device, 'fixture_sha256': hashlib.sha256((a.output/'fixture.z64').read_bytes()).hexdigest(),
              'core_sha256': hashlib.sha256(a.core.read_bytes()).hexdigest(), 'results': []}
    if a.build_only:
        return
    # Fixed dedicated directory; no recursive cleanup and no access to app directories.
    remote = '/data/local/tmp/lemuroid-n64-arm32-probe'
    run(adb+['shell', 'mkdir', '-p', remote])
    for source, name in [(exe, 'probe'), (a.output/'fixture.z64', 'fixture.z64'), (a.core, 'core.so')]:
        run(adb+['push', source, remote+'/'+name])
    run(adb+['shell', 'chmod', '700', remote+'/probe'])
    for cpu in ['cached_interpreter', 'dynamic_recompiler']:
        log = a.output/(cpu+'.log')
        command = adb+['shell', remote+'/probe', remote+'/core.so', remote+'/fixture.z64', remote, cpu, str(a.frames)]
        if a.baseline:
            command.append('baseline')
        with log.open('w', encoding='utf8') as out:
            completed = subprocess.run([str(x) for x in command], stdout=out, stderr=subprocess.STDOUT, timeout=180)
        content = log.read_text(encoding='utf8')
        row = {'cpu': cpu, 'exit_code': completed.returncode, 'log': str(log),
               'pass': completed.returncode == 0 and 'PROBE PASS' in content}
        signature = re.search(r'^SIGNATURE (.+)$', content, re.M)
        counters = re.search(r'^COUNTERS (.+)$', content, re.M)
        if signature: row['signature'] = signature.group(1).split()
        if counters and counters.group(1)[0].isdigit(): row['counters'] = [int(x) for x in counters.group(1).split()]
        result['results'].append(row)
        print(json.dumps(row), flush=True)
    (a.output/'results.json').write_text(json.dumps(result, indent=2)+'\n', encoding='utf8')
    if not all(x['pass'] for x in result['results']):
        raise SystemExit('One or more functional probes failed; inspect raw logs.')
    if result['results'][0]['signature'] != result['results'][1]['signature']:
        raise SystemExit('JIT/interpreter signatures differ.')


if __name__ == '__main__':
    main()
