"""Offline analysis of the exact stripped ARM ELF from the captured crash. CC0."""
import argparse
import hashlib
import json
from pathlib import Path
import subprocess

p=argparse.ArgumentParser(description=__doc__)
p.add_argument('--elf',type=Path,required=True)
p.add_argument('--llvm',type=Path,default=Path('C:/Temp/lemuroid-android-sdk/ndk/27.2.12479018/toolchains/llvm/prebuilt/windows-x86_64/bin'))
p.add_argument('--output',type=Path,required=True)
a=p.parse_args();a.output.mkdir(parents=True,exist_ok=True)
pcs=['0x2cc4ac','0x2a8d14','0x243320','0x272ea8','0x2464d8','0x269594','0x3f7f2c','0x470144','0x4731ec']
def capture(name,args):
 result=subprocess.check_output(list(map(str,args)),stderr=subprocess.STDOUT)
 (a.output/name).write_bytes(result)
 return result.decode(errors='replace')
capture('addr2line.txt',[a.llvm/'llvm-addr2line.exe','-Cf','-e',a.elf,*pcs])
for name,start,end in [('shader-save',0x2cc450,0x2cc510),('gl-string-wrapper',0x278430,0x278570),('coroutine-run',0x473150,0x473210),('execute-command',0x470104,0x470160)]:
 capture(name+'.txt',[a.llvm/'llvm-objdump.exe','-d',f'--start-address={start}',f'--stop-address={end}',a.elf])
result=dict(elf=str(a.elf),elf_sha256=hashlib.sha256(a.elf.read_bytes()).hexdigest(),pcs=pcs,
    measured_static=['0x2cc4a0 loads GL_RENDERER enum 0x1f01','0x2cc4a4 calls wrapper 0x278430',
        '0x2cc4a8 retains returned pointer in r6','0x2cc4ac calls strlen; crash registers r0=r6=0',
        '0x2cc4d4 loads GL_VERSION enum 0x1f02 for the following repeated sequence'],
    symbolication_limit='Stripped ELF has no source debug symbols. Function attribution to ShaderStorage::saveShadersStorage is a source-pattern inference, not recovered debug symbols.',
    inference='The instruction sequence matches upstream saveShadersStorage writes of renderer/version identity. Null GL string commonly indicates no current context; lifecycle experiment is required to distinguish that from a driver/wrapper failure.')
(a.output/'analysis.json').write_text(json.dumps(result,indent=2)+'\n')
print(json.dumps(result,indent=2))
