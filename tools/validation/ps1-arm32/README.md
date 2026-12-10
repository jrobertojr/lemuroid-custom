# Isolated ARM32 core probes

`run_native.py --serial SERIAL` builds API23 native executables, pushes only to
`/data/local/tmp/ps1-arm32-20261210`, and runs them on the explicitly named adb
device. It never reads player preferences, saves, ROMs or BIOS. The source must
first be fetched/patched and binary packaged by the module recipe.

The original Python-generated BIOS replacement is512KiB with an OpenBIOS
recognition marker, a RAM marker/counter loop and GPU fill commands. It contains
no Sony or game code and intentionally produces no audio. It is not a full BIOS.

Tests cover the exact compiled border helper64cases, Libretro v0 lifecycle,
synthetic software/GLES3 EGL-pbuffer output with nonblack pixels, RAM advance,
state/RAM/SRAM restore, reset, digital/analog callbacks, context destruction both
after unload and during execution followed by software fallback. The separate
independent GLES probe checks red pixels/first context negotiation more strictly.

Option `Recompiler` is requested and the binary contains the AArch32 JIT;
the probes do not profile its generated-code execution. Zero audio samples are
counted, not characterized as audible audio. No performance/FPS evidence or
commercial-game compatibility follows from these integration tests.
