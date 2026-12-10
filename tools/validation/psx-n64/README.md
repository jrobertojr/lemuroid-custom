# PS1 / N64 core admission checks

`core_lifecycle_probe.cpp` is an isolated Android executable. It loads one core per process, checks required API exports, registers all frontend callbacks before init, collects core option definitions using the original option API implemented by LibretroDroid 0.14, initializes, exercises controller callbacks and deinitializes. It never loads a ROM/BIOS, edits player preferences or reads/writes player saves. Its directory argument must be a temporary directory dedicated to the probe.

Build with NDK 27.2.12479018 Clang++, `--target=aarch64-linux-android23` or `--target=armv7a-linux-androideabi23`, `-std=c++17 -static-libstdc++ -O2 -ldl`, and `-I` pointing to the pinned Beetle source's `libretro-common/include`. Copy the executable and the selected library to a dedicated `/data/local/tmp` subdirectory, make the executable executable and run:

```
probe /data/local/tmp/isolated/core.so /data/local/tmp/isolated duckstation_GPU.WidescreenHack duckstation_Display.AspectRatio
```

Arguments after the directory are required core option keys; missing keys fail the probe. DuckStation should report `default=true` / `default=16:9` for those keys. Beetle's option namespace is `beetle_psx_` or `beetle_psx_hw_` in this pinned source, not the older `mednafen_psx_` option prefix. Mupen legacy uses `mupen64plus-`.

Eight final cases (four cores × ARM32/ARM64), all using option API v0, are recorded in `build/psx-n64-20261210/native-lifecycle.json`. All were executed on the USB Moto G54, including ARM32 executable processes, against the stripped ELF files identified by the module manifest. This establishes load/init/deinit and option-registration compatibility on that phone; it does not establish gameplay, SRAM roundtrips, physical controls, hardware-renderer operation or performance on the TCL TV. x86/x86_64 have static ELF/dependency checks only.

Unit coverage is in `PsxN64CoreConfigsTest` and the existing multiplayer resolver test. Build verification must inspect the APK ZIP for the intended ABI and all four new libraries and verify the existing package/signature before an in-place installation.
