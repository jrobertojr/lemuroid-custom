# N64 ARM32 — Experimental

Optional ARMv7/API23 Libretro integration of Mupen64Plus-Next, pinned at
`8623e490a8773fcb6c10f424cebbdb0ac44e88ea`. This is an integration and diagnostic
candidate using an existing emulator engine, not a demonstrated sustained TCL
optimization. Existing cores, defaults, user selections and saves remain separate.

The single packaged ABI is `armeabi-v7a`; there are no placeholder binaries for
other processes. Native identity/version is `N64 ARM32 Experimental (Next)` /
`8623e49-lemuroid-arm32.1`. CPU is Mupen's ARM new_dynarec; graphics is GLideN64
GLES3; RSP supports HLE and CXD4. ParaLLEl-RDP, ParaLLEl-RSP, Angrylion and Vulkan
are not included in this candidate. Threaded rendering is unavailable: the option
catalog offers only `False`, and an externally injected `True` fails loading with
an explicit log. Single-context rendering keeps the upstream lifecycle pipeline.

## Changes and persistence

All source changes are in `patches/next-arm32.patch`: dedicated identity/library,
ARMv7/API23 NDK recipe, portable target-object extraction of assembly offsets,
v0 default-first Libretro options for LibretroDroid0.14, isolated native
config/cache paths, unsupported threading rejection and opt-in diagnostics.
No emulated-clock, cycle-count, frame-discard or global fast-math change was made.
`-O2`, ARM/NEON, static C++ runtime and `-fcommon` are explicit build choices;
they have no attributed TCL performance gain.

Frontend CoreID isolates SRAM/states; GET_SAVE_DIRECTORY is
`saves/n64_arm32_experimental`. Upstream Libretro exposes a single aggregate
`save_memory_data` containing EEPROM, four Controller Paks, SRAM and FlashRAM.
These are not interchangeable binary states with Next/ParaLLEl/legacy. No player
save or ROM is imported. Config, shader and texture-cache directory under
GET_SYSTEM_DIRECTORY is `n64_arm32_experimental/`; caches may be deleted without
deleting saves. Aggregate read/write in a fixture does not validate a real game's
EEPROM/FlashRAM/Pak command protocol.

## Reproduce

Requirements: Python3, Git, Windows NDK27.2.12479018 and a short work path.
The components used by this build are vendored. The unused ParaLLEl-RSP gnulib
gitlink is not fetched or compiled.

```powershell
python lemuroid-core-n64-arm32/tools/build_core.py --build --package --verify
python lemuroid-core-n64-arm32/tools/build_core.py --source-archive C:/Temp/n64-arm32-source.tar.gz
python tools/n64-arm32-validation/run_probe.py --help
```

Use `--work-dir`/`--sdk` to override defaults. The script refuses unpinned or
unexpectedly modified sources instead of resetting them. Manifest records source,
toolchain, patches, library SHA256 and retained notices/licenses. Identified GPL
and component notices remain under their source-relative paths in APK assets,
including exact source headers carrying libpng/zlib/xxHash/minizip/Libretro notices.
This inventory does not claim to enumerate every copyright in every source file;
the full corresponding source preserves those notices. The corresponding
source archive includes the patched tree, vendored dependencies, recipe and tests.

## Diagnostics and limits

Diagnostics are OFF by default. Call
`retro_n64_arm32_set_diagnostics_enabled(true)` before `retro_load_game` on the
emulation thread. This enables emission of counting instructions into newly
compiled ARM code. Changing the flag does not rewrite already compiled code:
unload/reload before comparing disabled versus enabled. Enabling diagnostics adds
PUSH/MOVW/MOVT/LDR/ADD/STR/POP at compiled entry points and must not be mixed with
uninstrumented sustained performance samples. The stub preserves r0/r1 and flags,
makes no C call and touches no VFP register. OFF emits none of those instructions.

`retro_n64_arm32_get_diagnostics(uint64_t *out, size_t count)` requires ten slots;
call only between retro_run calls, with no concurrent reader. Reset via
`retro_n64_arm32_reset_diagnostics()` at the same boundary. Counters are:

| Index | Meaning |
| --- | --- |
| 0 | Actual emitted-code entry executions, uint32 modulo2^32; use modular deltas |
| 1 | `new_recompile_block` calls; not proof of executed JIT |
| 2 | `invalidate_block` calls |
| 3 | Cached-interpreter helper calls while CPU mode is dynarec |
| 4 | retro_run calls |
| 5 | Inclusive retro_run CLOCK_MONOTONIC wall nanoseconds |
| 6 | RSP task calls |
| 7 | Inclusive RSP task wall nanoseconds, including graphics processing/waits |
| 8–9 | Reserved zero |

Neither inclusive timer isolates GPU time, VI speed, audio underruns or unique
images. Production OFF still checks diagnostic flags at stage boundaries; no
claim of zero instrumentation overhead is made. Original synthetic CPU/VI fixture
checks real ARM JIT execution versus cached interpreter, bounded arithmetic,
delay-slot/FPU signatures, state/aggregate memory and GLES context lifecycle on a
Moto G54 ARM32 process. It does not exercise RSP tasks or commercial gameplay,
audible sound, physical controls, thermal behavior, Mali or TCL sustained speed.
The TCL was unavailable; all TCL approval remains pending.
