"""Original freely reusable synthetic PS1 BIOS replacement, no Sony code.

Writes a RAM marker/counter and a GPU flat-color rectangle, then loops. It is
an integration fixture, not a game or real BIOS and does not exercise CD/audio.
"""
from pathlib import Path
import struct
import sys

def generate(path):
    data=bytearray(512*1024)
    data[0x78:0x80]=b'OpenBIOS'
    # j BFC00200; nop
    struct.pack_into('<II',data,0,0x0BF00080,0)
    code=[]
    def li(reg,value):
        code.extend([0x3C000000|(reg<<16)|(value>>16),0x34000000|(reg<<21)|(reg<<16)|(value&0xffff)])
    def sw(value,addrreg,offset=0):
        code.append(0xAC000000|(addrreg<<21)|(value<<16)|offset)
    li(8,0x1f801814) # t0 GPU control port
    for value in [0,0x03000000,0x08000001,0x06C60260,0x07042018]:
        li(9,value); sw(9,8)
    li(8,0x1f801810) # GPU command port
    for value in [0x020000ff,0,0x00f00140]:
        li(9,value); sw(9,8)
    li(8,0x80000000)
    li(9,0x12345678); sw(9,8)
    li(9,0)
    loop=0xBFC00200+len(code)*4
    code.extend([0x25290001,0xAD090004,0x08000000|((loop>>2)&0x03ffffff),0])
    struct.pack_into('<'+'I'*len(code),data,0x200,*code)
    Path(path).write_bytes(data)

if __name__=='__main__': generate(sys.argv[1])
