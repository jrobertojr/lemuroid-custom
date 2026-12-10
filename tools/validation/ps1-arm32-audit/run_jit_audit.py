"""Build a disposable instrumented ARM32 core and prove generated blocks execute.

Never packages/replaces the app's candidate. Instrumentation adds a call to every
generated block, so this build must NEVER be used for FPS/performance comparison.
"""
import argparse
import hashlib
import json
from pathlib import Path
import shutil
import subprocess
import sys

ROOT=Path(__file__).resolve().parents[3]
OUTPUT=ROOT/'build/ps1-arm32-audit-20261210'
PRODUCTION=ROOT/'lemuroid-core-ps1-arm32/src/main/jniLibs/armeabi-v7a/libps1_arm32_experimental_libretro_android.so'
def sha(path):return hashlib.sha256(path.read_bytes()).hexdigest()
def run(cmd,**kwargs):subprocess.run(list(map(str,cmd)),check=True,**kwargs)

parser=argparse.ArgumentParser(description=__doc__)
parser.add_argument('--serial',required=True)
parser.add_argument('--sdk',type=Path,default=Path('C:/Temp/lemuroid-android-sdk'))
parser.add_argument('--source',type=Path,default=Path('C:/Temp/ps1a32-20261210/src'))
parser.add_argument('--work',type=Path,default=Path('C:/Temp/ps1a32-audit-20261210'))
args=parser.parse_args()
OUTPUT.mkdir(parents=True,exist_ok=True)
before=sha(PRODUCTION)
manifest=json.loads((ROOT/'lemuroid-core-ps1-arm32/manifest.json').read_text())
assert before==manifest['library']['sha256']
pin=subprocess.check_output(['git','-C',str(args.source),'rev-parse','HEAD']).decode().strip()
assert pin==manifest['source']['commit'], 'Unpinned diagnostic input'
diff=subprocess.check_output(['git','-C',str(args.source),'diff','--binary','--no-ext-diff'])
expected=(ROOT/'lemuroid-core-ps1-arm32/patches/swanstation.patch').read_bytes()
assert diff.replace(b'\r\n',b'\n')==expected.replace(b'\r\n',b'\n'),'Unreviewed source changes'
src=args.work/'src'
if src.exists():raise RuntimeError('Diagnostic source already exists; choose a NEW --work path; never resets another task.')
shutil.copytree(args.source,src,ignore=shutil.ignore_patterns('.git','__pycache__','*.pyc'))
path=src/'src/core/cpu_recompiler_code_generator.cpp'
original=path.read_text()
addition='''
#include <cstdio>
static uint64_t audit_entries=0,audit_compilations=0;
static void AuditGeneratedBlockEntered() { ++audit_entries; }
extern "C" __attribute__((visibility("default"))) const char* lemuroid_jit_audit_snapshot() {
 static char out[1536];
 std::snprintf(out,sizeof(out),"{\\"generated_block_entries\\":%llu,\\"block_compilations\\":%llu,\\"execution_mode\\":\\"%s\\",\\"fastmem_mode\\":\\"%s\\",\\"fastmem_effective\\":%s,\\"block_linking\\":%s,\\"memory_exceptions\\":%s,\\"icache\\":%s,\\"gpu_renderer\\":\\"%s\\",\\"gpu_scale\\":%u,\\"gpu_thread\\":%s,\\"gpu_software_readbacks\\":%s,\\"shader_precompile\\":%u,\\"pgxp\\":%s,\\"cd_readahead\\":%u,\\"gpu_fifo\\":%u,\\"gpu_max_run_ahead\\":%d,\\"overclock_active\\":%s}",
  static_cast<unsigned long long>(audit_entries),static_cast<unsigned long long>(audit_compilations),
  Settings::GetCPUExecutionModeName(g_settings.cpu_execution_mode),Settings::GetCPUFastmemModeName(g_settings.cpu_fastmem_mode),
  g_settings.IsUsingFastmem()?"true":"false",g_settings.cpu_recompiler_block_linking?"true":"false",
  g_settings.cpu_recompiler_memory_exceptions?"true":"false",g_settings.cpu_recompiler_icache?"true":"false",
  Settings::GetRendererName(g_settings.gpu_renderer),g_settings.gpu_resolution_scale,g_settings.gpu_use_thread?"true":"false",
  g_settings.gpu_use_software_renderer_for_readbacks?"true":"false",static_cast<unsigned>(g_settings.gpu_shader_precompile_mode),
  g_settings.gpu_pgxp_enable?"true":"false",g_settings.cdrom_readahead_sectors,g_settings.gpu_fifo_size,g_settings.gpu_max_run_ahead,
  g_settings.cpu_overclock_active?"true":"false");
 return out;
}
'''
assert original.count('namespace CPU::Recompiler {')==1
assert original.count('  EmitBeginBlock(true);\n  BlockPrologue();')==1
modified=original.replace('namespace CPU::Recompiler {',addition+'\nnamespace CPU::Recompiler {')
modified=modified.replace('  EmitBeginBlock(true);\n  BlockPrologue();','  ++audit_compilations;\n  EmitBeginBlock(true);\n  EmitFunctionCall(nullptr, &AuditGeneratedBlockEntered);\n  BlockPrologue();')
assert modified.count('EmitFunctionCall(nullptr, &AuditGeneratedBlockEntered);')==1
path.write_text(modified,newline='\n')
(OUTPUT/'diagnostic-instrumentation.cpp.txt').write_text(addition+'\n// CompileBlock emits EmitFunctionCall(nullptr, &AuditGeneratedBlockEntered) after EmitBeginBlock.\n')
cmake=args.sdk/'cmake/3.22.1/bin/cmake.exe'
ndk=args.sdk/'ndk/27.2.12479018'
out=args.work/'build'
with (OUTPUT/'build.log').open('w') as log:
 run([cmake,'-S',src,'-B',out,'-G','Ninja','-DCMAKE_TOOLCHAIN_FILE='+str(ndk/'build/cmake/android.toolchain.cmake'),
  '-DCMAKE_MAKE_PROGRAM='+str(args.sdk/'cmake/3.22.1/bin/ninja.exe'),'-DANDROID_ABI=armeabi-v7a',
  '-DANDROID_PLATFORM=android-23','-DANDROID_STL=c++_static','-DCMAKE_BUILD_TYPE=Release'],stdout=log,stderr=subprocess.STDOUT)
 run([cmake,'--build',out,'--target','swanstation_libretro','-j','4'],stdout=log,stderr=subprocess.STDOUT)
llvm=ndk/'toolchains/llvm/prebuilt/windows-x86_64/bin'
fixture=ROOT/'tools/validation/ps1-arm32/runtime_probe.cpp'
text=fixture.read_text()
text=text.replace('CHECK(counter==restored);','CHECK(counter==restored);\n auto snapshot=reinterpret_cast<const char*(*)()>(dlsym(handle,"lemuroid_jit_audit_snapshot"));CHECK(snapshot);\n std::printf("AUDIT_SNAPSHOT %s\\n",snapshot());')
auditfixture=args.work/'runtime_audit.cpp'
auditfixture.write_text(text,newline='\n')
run([llvm/'clang++.exe','--target=armv7a-linux-androideabi23','-fPIE','-pie','-O2','-static-libstdc++',
 '-I'+str(src/'dep/libretro-common/include'),auditfixture,'-ldl','-lEGL','-lGLESv3','-o',args.work/'runtime_audit'])
sys.path.insert(0,str(ROOT/'tools/validation/ps1-arm32'))
from make_test_bios import generate
generate(args.work/'bios.bin')
adb=[args.sdk/'platform-tools/adb.exe','-s',args.serial]
remote='/data/local/tmp/ps1-arm32-jit-audit-20261210'
run([*adb,'shell','mkdir','-p',remote])
lib=out/'ps1_arm32_experimental_libretro_android.so'
for file,name in [(lib,'diagnostic.so'),(args.work/'runtime_audit','runtime_audit'),(args.work/'bios.bin','bios.bin')]:
 run([*adb,'push',file,remote+'/'+name])
run([*adb,'shell','chmod','700',remote+'/runtime_audit'])
results=[]
for mode in ['Software','GLES3']:
 cmd=[*adb,'shell',remote+'/runtime_audit',remote+'/diagnostic.so',remote]
 if mode=='GLES3':cmd+=['--gles']
 completed=subprocess.run(list(map(str,cmd)),check=True,text=True,capture_output=True)
 (OUTPUT/('runtime-'+mode.lower()+'.log')).write_text(completed.stdout+completed.stderr)
 lines=[line.removeprefix('AUDIT_SNAPSHOT ') for line in completed.stdout.splitlines() if line.startswith('AUDIT_SNAPSHOT ')]
 assert len(lines)==1,completed.stdout
 snapshot=json.loads(lines[0]);assert snapshot['generated_block_entries']>0 and snapshot['block_compilations']>0
 snapshot['configured_gpu_renderer']=snapshot.pop('gpu_renderer')
 assert snapshot['execution_mode']=='Recompiler' and not snapshot['overclock_active']
 results.append(dict(mode=mode,snapshot=snapshot))
assert sha(PRODUCTION)==before,'Production candidate changed during audit'
report=dict(production_sha256=before,diagnostic_sha256=sha(lib),device='Moto G54 ARM32',results=results,
 snapshot_notes='configured_gpu_renderer is g_settings, not live backend. gpu_thread is configured only; fastmem_effective is the IsUsingFastmem settings predicate, not a measured hit rate. Live backend is verified by fixture callbacks/readbacks.',
 limitations='Synthetic fixture only. Per-block instrumentation invalidates timing/FPS comparisons. No TCL, game ranking, audible audio or physical input.')
(OUTPUT/'jit-audit.json').write_text(json.dumps(report,indent=2)+'\n')
print(json.dumps(report,indent=2))
