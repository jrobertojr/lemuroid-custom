# PS1 ARM32 — Experimental

An additional, manually selected PlayStation Libretro core for **armeabi-v7a
processes only**. It does not replace PCSX ReARMed, SwanStation, DuckStation,
Beetle or their defaults. It is not a TCL/Sony/upstream-certified build.

Source: libretro/SwanStation commit
`631f0fb31b809e0f889d7c551fe695788e39c1d3`, GPL-3.0. The pinned source includes
its dependencies; the APK includes license/notice files retaining their paths,
including VIXL `LICENCE` and Xbyak `COPYRIGHT`. No current non-derivative
DuckStation source, player ROM or Sony BIOS is included.

## Changes

`patches/swanstation.patch` contains every source change:

* Recognize the frontend's `RETRO_HW_CONTEXT_OPENGLES3` preference and request
  GLES3.0 before GLES3.1/3.2. Fix the actual sizes of desktop/GLES version arrays,
  removing unintended zero-initialized attempts. No Vulkan frontend is offered.
* Correct the optional frontend software-framebuffer border writes: Libretro
  pitch is **bytes**, not pixels. Validate data/dimensions/pitch; preserve active
  pixels, row padding and guards. The former top-border path could overwrite
  active pixels and the bottom-border path could write outside the buffer.
  LibretroDroid currently does not supply this optional framebuffer, so no app
  speed improvement is attributed to the change.
* Clear hardware-renderer ownership when releasing the display. An isolated
  GLES test reproduced a null-GPU crash when `context_destroy` arrived after
  `retro_unload_game`; the regression test now covers that order and destruction
  during execution followed by software fallback.
* Guard SRAM access when no memory card exists, use a private shader-cache name
  and native shared-card filename, expose independent identity/version, and
  explicitly link the static Android C++ runtime.

These are integration/correctness fixes, **not a measured optimization claim**.
The upstream AArch32 recompiler is compiled; no global timing, fast-math,
emulated-clock or frame-discard hacks were added. Option keys remain
`swanstation_*` for upstream compatibility; the app isolates stored overrides
with its additional CoreID. The compiled option default `Auto` is overridden
by the app profile's explicit `OpenGL`.

## Data and integration contract

Library `libps1_arm32_experimental_libretro_android.so`, CoreID
`PS1_ARM32_EXPERIMENTAL`, version `631f0fb-lemuroid-arm32.1`. The frontend passes
`saves/ps1_arm32_experimental` as GET_SAVE_DIRECTORY, which the core uses directly
(no duplicate subdirectory). Native shared card is
`ps1_arm32_experimental_card_N.mcd`; cache uses `ps1_arm32_experimental` under
GET_SYSTEM_DIRECTORY. Slot1 uses Libretro SRAM128KiB. The app isolates SRAM and
states and does not import player saves or share binary states with SwanStation.
Native save-state format is57; frontend state namespace/version is independent.
Digital1/analog261 and source BIOS/disc support are retained. No BIOS is shipped.

## Reproduce

Requirements: Python3, Git, NDK27.2.12479018, CMake3.22.1, Ninja, short SDK/source
paths on Windows. The recipe targets Android API23 with the static C++ runtime.

```powershell
python lemuroid-core-ps1-arm32/tools/build_core.py --build --package --verify
python lemuroid-core-ps1-arm32/tools/build_core.py --source-archive C:/Temp/ps1-arm32-corresponding-source.tar.gz
python tools/validation/ps1-arm32/run_native.py --serial DEVICE_SERIAL
```

`--work-dir` and `--sdk` select separate locations. Existing unpinned or modified
sources are rejected rather than reset/deleted. Manifest SHA256 and ELF checks
verify the packaged artifact and notices, not gameplay compatibility. Archive
includes patched source, vendored dependencies, notices, patch, recipe and tests.

## Evidence and limits

MotoG54 in an ARM32 process: v0 options113, init/deinit;64 software border
scenarios; original synthetic BIOS replacement writes GPU flat color and a RAM
counter; software and real EGL/GLES3 pbuffer rendering, state restore,128KiB SRAM
restore, reset and controller callback changes pass. Audio callbacks delivered
zero-valued samples, as expected for this silent fixture. Controller callbacks
are not a game-input or physical-controller test. Recompiler is the requested
option; no JIT execution profiling or CPU/GPU benchmark is claimed.

This does not validate commercial games, optical-disc loading, audible audio,
the TCL Mali driver, sustained speed, temperature or fidelity on the TCL. The
experimental candidate needs same-game/same-scene comparisons on that hardware.
See `docs/PS1-ARM32-TCL-DEVELOPMENT.md` for the complete delivery evidence.
