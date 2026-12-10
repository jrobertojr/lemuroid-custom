# ARM32 JIT execution audit

`run_jit_audit.py --serial SERIAL` builds a **separate diagnostic library** in a
new short work directory (`--work`). It refuses to overwrite an existing source
directory. Production library SHA256 is recorded before/after and must match.
No APK installation, app settings, ROM, BIOS or player-save changes are made.

The diagnostic adds a C++ counter call to the ARM code emitted at each generated
block entry. A positive entry count therefore proves execution of generated
blocks, rather than merely presence of JIT symbols or selection of an option.
Compilation counts and settings are obtained through a new diagnostic-only
export. The original synthetic BIOS fixture verifies RAM advance, nonblack GPU
output and state/SRAM restore on both software and EGL/GLES3 paths.

**Do not benchmark this diagnostic library.** A C++ call per block substantially
alters host cost, code size and register saving. No wall-time or FPS comparison
is reported. Counts are not PS1 frames, instructions or percentages of time.
Neither counts nor the small fixture establish behavior of commercial games.
`fastmem_effective` records `g_settings.IsUsingFastmem()`; this setting predicate
does not measure fastmem hit rate, page-fault cost or successful mapping coverage.

The production source/build selects AArch32/VIXL and `WITH_RECOMPILER=1`. It
does not define `WITH_MMAP_FASTMEM`; AArch32 supports LUT/Disabled, while MMap is
exposed only on64bit builds. Block linking defaults true, instruction-cache
simulation false, memory exceptions false and fastmem rewrite false. The code
cache reserves16MiB near +8MiB far on AArch32. These are capabilities/defaults,
not proof that a game spends all its CPU time in JIT code.

`gpu_renderer` in the snapshot is the **g_settings configuration field**, not an
introspection of the live renderer. In this fixture it reports OpenGL even in
the software run; live software/GLES paths are distinguished by callbacks and
pixel-readback assertions. Likewise `gpu_thread` is its configured switch, not
proof that every renderer uses a GPU worker. Shader-precompile enum2 is Lazy.

GPU shader programs have a disk cache in the candidate's private namespace.
Lazy shader compilation can cause cold-cache spikes; measuring cold/warm runs
on the TCL is still necessary. Software GPU workers, hardware readbacks, PGXP,
scale, FIFO and run-ahead limits remain settings-dependent. This audit does not
change clocks, frame discard, emulated timing, renderer defaults or profiles.

Evidence goes to `build/ps1-arm32-audit-20261210`: build log, diagnostic
instrumentation, software/GLES logs and `jit-audit.json`. It describes the Moto
G54 ARM32 process only. The TV is unavailable; no TCL throughput, sustained
performance, Mali behavior or cross-core game ranking is established.

On10December2026 the diagnostic measured12,739,571 generated-block entries and
3block compilations in each software/GLES synthetic run. Requested and actual
CPU setting was Recompiler; LUT, block-linking on, memory exceptions/ICache off,
scale1, PGXP off and overclock inactive were recorded. Production SHA256 stayed
`82c37f5d6bc02dbe81367e989d236a69ac5bfda378cae6fd7b47e8689a4280ff`.
The separate diagnostic SHA256 is
`6cd5c0f059a7ef2ce9803f877a80978bb817f1ebf8cb3bf14aa482a96c89074d`.
