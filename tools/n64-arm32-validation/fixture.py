"""Original diagnostic N64 ROM, CC0. No Nintendo IPL/SDK/game data.

Minimal MIPS assembler; boot stub copies our payload from cartridge to RDRAM.
Tests delay slots, 64-bit shift/add and COP1 single addition. A VI framebuffer
and repeating square-wave AI DMA exercise frontend delivery, not RSP graphics.
"""
import argparse
import hashlib
import json
from pathlib import Path
import struct


class Asm:
    def __init__(self, base):
        self.base, self.words, self.labels, self.fixups = base, [], {}, []

    def emit(self, word):
        self.words.append(word & 0xffffffff)

    def label(self, name):
        self.labels[name] = len(self.words)

    def i(self, op, rt, rs, imm):
        self.emit(op << 26 | rs << 21 | rt << 16 | (imm & 0xffff))

    def li(self, rt, value):
        self.i(15, rt, 0, value >> 16)
        self.i(13, rt, rt, value)

    def branch(self, op, rs, rt, label):
        self.fixups.append((len(self.words), label))
        self.i(op, rt, rs, 0)

    def finish(self):
        for pos, label in self.fixups:
            self.words[pos] |= (self.labels[label] - pos - 1) & 0xffff
        return b''.join(struct.pack('>I', x) for x in self.words)


def make_rom():
    boot = Asm(0xa4000040)
    boot.li(8, 0xb0001000)
    boot.li(9, 0x80000400)
    boot.li(10, 1024)
    boot.label('copy')
    boot.i(35, 11, 8, 0)
    boot.i(43, 11, 9, 0)
    boot.i(9, 8, 8, 4)
    boot.i(9, 9, 9, 4)
    boot.i(9, 10, 10, -1)
    boot.branch(5, 10, 0, 'copy')
    boot.emit(0)
    boot.li(8, 0x80000400)
    boot.emit(8 << 21 | 8)  # jr t0
    boot.emit(0)
    a = Asm(0x80000400)
    a.li(16, 0x80010000)
    a.li(8, 0x4e363454)
    a.i(43, 8, 16, 0)
    a.li(8, 5)
    a.li(9, 0)
    a.label('sum')
    a.emit(9 << 21 | 8 << 16 | 9 << 11 | 0x21)  # addu t1,t1,t0
    a.i(9, 8, 8, -1)
    a.branch(5, 8, 0, 'sum')
    a.i(9, 10, 10, 1)  # deliberate delay slot; reset separately below
    a.i(43, 9, 16, 4)
    a.li(8, 1)
    a.emit(8 << 16 | 8 << 11 | 0x3c)  # dsll32 t0,t0,0
    a.i(25, 8, 8, -1)  # daddiu -> 0x00000000ffffffff
    a.emit(8 << 16 | 9 << 11 | 0x3e)  # dsrl32 t1,t0,0
    a.i(43, 8, 16, 8)
    a.i(43, 9, 16, 12)
    a.li(8, 0x3fc00000)  # 1.5
    a.li(9, 0x40100000)  # 2.25
    a.emit(0x44880000)  # mtc1 t0,f0
    a.emit(0x44890800)  # mtc1 t1,f1
    a.emit(0x46010080)  # add.s f2,f0,f1
    a.emit(0x440a1000)  # mfc1 t2,f2
    a.i(43, 10, 16, 16)
    # Explicit branch delay-slot count, independent of boot register contents.
    a.li(8, 5)
    a.li(10, 0)
    a.label('delay')
    a.i(9, 8, 8, -1)
    a.branch(5, 8, 0, 'delay')
    a.i(9, 10, 10, 1)
    a.i(43, 10, 16, 20)
    # Explicit IEEE operations: round-to-nearest-even and truncation of +1.5.
    a.emit(0x4600008c)  # round.w.s f2,f0
    a.emit(0x440a1000)
    a.i(43, 10, 16, 24)
    a.emit(0x4600008d)  # trunc.w.s f2,f0
    a.emit(0x440a1000)
    a.i(43, 10, 16, 28)
    # Unaligned big-endian word assembled through the architected LWL/LWR pair.
    a.li(8, 0x11223344)
    a.i(43, 8, 16, 128)
    a.li(8, 0x55667788)
    a.i(43, 8, 16, 132)
    a.li(10, 0)
    a.i(34, 10, 16, 129)  # lwl t2,129(s0)
    a.i(38, 10, 16, 132)  # lwr t2,132(s0)
    a.i(43, 10, 16, 32)
    # Unordered comparison with an original NaN bit pattern, condition bit23.
    a.li(8, 0x7fbfffff)
    a.emit(0x44880800)  # mtc1 t0,f1
    a.emit(0x46010031)  # c.un.s f0,f1
    a.emit(0x444af800)  # cfc1 t2,f31
    a.emit(10 << 16 | 10 << 11 | 23 << 6 | 2)  # srl t2,t2,23
    a.i(12, 10, 10, 1)
    a.i(43, 10, 16, 36)
    # Configure native NTSC VI; color from RDRAM, no copyrighted microcode.
    a.li(17, 0xa4400000)
    for off, value in [(0, 0x00003202), (4, 0x20000), (8, 320), (12, 2),
                       (20, 0x3e52239), (24, 525), (28, 0xc15), (32, 0xc150c15),
                       (36, 0x006c02ec), (40, 0x002501ff), (44, 0x000e0204),
                       (48, 0x200), (52, 0x400)]:
        a.li(8, value)
        a.i(43, 8, 17, off)
    a.li(8, 0x80020000)
    a.li(9, 320 * 240 // 2)
    a.li(10, 0xf80107c1)  # opaque red/green RGBA5551
    a.label('paint')
    a.i(43, 10, 8, 0)
    a.i(9, 8, 8, 4)
    a.i(9, 9, 9, -1)
    a.branch(5, 9, 0, 'paint')
    a.emit(0)
    # Stereo square wave, 32-sample period; 4096-byte DMA buffer.
    a.li(8, 0x80050000)
    a.li(9, 1024)
    a.label('audiofill')
    a.li(11, 0x10001000)
    a.i(12, 10, 9, 16)
    a.branch(4, 10, 0, 'positive')
    a.emit(0)
    a.li(11, 0xf000f000)
    a.label('positive')
    a.i(43, 11, 8, 0)
    a.i(9, 8, 8, 4)
    a.i(9, 9, 9, -1)
    a.branch(5, 9, 0, 'audiofill')
    a.emit(0)
    a.li(18, 0xa4500000)
    for off, value in [(8, 1), (16, 1103), (20, 15)]:
        a.li(8, value)
        a.i(43, 8, 18, off)
    a.li(19, 0)
    a.label('loop')
    a.i(9, 19, 19, 1)
    a.i(43, 19, 16, 64)
    a.i(35, 8, 18, 12)
    a.li(9, 0x80000000)
    a.emit(8 << 21 | 9 << 16 | 8 << 11 | 0x24)  # and
    a.branch(5, 8, 0, 'loop')
    a.emit(0)
    a.li(8, 0x50000)
    a.i(43, 8, 18, 0)
    a.li(8, 4096)
    a.i(43, 8, 18, 4)
    a.branch(4, 0, 0, 'loop')
    a.emit(0)
    rom = bytearray(0x200000)
    struct.pack_into('>IIII', rom, 0, 0x80371240, 0xf, 0x80000400, 0x00001444)
    rom[0x20:0x34] = b'ORIGINAL N64 PROBE'.ljust(20, b' ')
    rom[0x3e] = ord('E')
    bootstrap, payload = boot.finish(), a.finish()
    assert len(bootstrap) < 0xfc0 and len(payload) <= 4096
    rom[0x40:0x40 + len(bootstrap)] = bootstrap
    rom[0x1000:0x1000 + len(payload)] = payload
    return rom


EXPECTED = [0x4e363454, 15, 0xffffffff, 0, 0x40700000, 5, 2, 1, 0x22334455, 1]
if __name__ == '__main__':
    parser = argparse.ArgumentParser()
    parser.add_argument('output', type=Path)
    args = parser.parse_args()
    data = make_rom()
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_bytes(data)
    print(json.dumps({'file': str(args.output), 'sha256': hashlib.sha256(data).hexdigest(),
                      'bytes': len(data), 'expected_words_at_0x10000': EXPECTED}))
