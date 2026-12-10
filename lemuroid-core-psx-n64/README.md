# Additional PlayStation and Nintendo 64 cores

Four independent source builds, appended to the existing catalogue without changing its original defaults or saved selections:

| Core | Source | Android integration |
| --- | --- | --- |
| Beetle PSX | libretro/beetle-psx-libretro `f7878da1395dafc42c1d096d71956c67e152bbeb` | Native software rendering; interpreter build, no unvalidated Lightrec JIT |
| Beetle PSX HW | Same pin | GLES3 on all four ABIs; no Vulkan backend; 1× native in Balanced/fast profiles, 2× Quality and 4× Maximum Quality |
| DuckStation (legacy Libretro) | stenzek/duckstation `573c8370d75d38e922fa7b9f99d9c87c1f913c5d` | Last upstream revision before removal of Libretro; software renderer/native resolution by default; manual GLES renderer available, ARM32/ARM64/x64 recompilers where upstream supports them |
| Mupen64Plus legacy | libretro/mupen64plus-libretro `ab8134ac90a567581df6de4fc427dd67bfad1b17` | GLES3; ARM32/ARM64/x64 dynarec; x86 cached interpreter |

DuckStation is **not** the current standalone application, and is not SwanStation renamed. Its own upstream source identifies the removal of Libretro in commit `419726f4cca2a3e054d99e374b384966713c736c`. The displayed legacy label is intentional. Its modified build reports `573c837-lemuroid3` instead of an empty version produced by the upstream shell version generator during Windows cross-compilation.

DuckStation's `duckstation_GPU.WidescreenHack=true` and `duckstation_Display.AspectRatio=16:9` are defaults both in the frontend configuration and compiled option definitions. All five profiles retain those defaults; a manually stored setting wins. Widescreen is a geometry enhancement and can produce distortion in 2D/pre-rendered content; it is exposed in core settings and can be disabled. This does not set a global stretch mode, change other cores or turn on PGXP/overclocking.

## Controllers, BIOS and saves

Beetle uses digital device 257 and DualShock 517. DuckStation's original controller callback only logged its arguments; the patch now maps digital 1 / analog 261 into persistent controller choices across settings reloads. The original input layouts remain intact.

Beetle requires regional PS1 BIOS files `scph5500.bin` (Japan), `scph5501.bin` (USA), `scph5502.bin` (Europe). The app's existing filename-region policy requests all three when the title does not identify a region. Japanese/European hashes have been added to the existing BIOS importer; no BIOS is shipped or downloaded. DuckStation uses existing USA BIOS management and upstream BIOS discovery.

Beetle exposes the standard 128 KiB first memory card through Libretro SRAM. DuckStation's patch exposes its first card through the same API (the original port exposed system RAM only); native secondary cards/cache files live under `saves/duckstation`. State files remain separated by CoreID using the existing state pipeline. No automatic state migration or copying of incompatible state files is introduced. Existing player data was not used by the isolated native lifecycle probes.

The old DuckStation reader supports CUE/BIN/ISO/CHD/M3U; PBP is not implemented in that source revision. The app's shared PS1 catalogue can contain PBP, so that format requires another PS1 core. No conversion is performed.

## Rebuild and integrity

`tools/build_cores.py --build --package` fetches exact commits, applies the tracked patches, builds for `armeabi-v7a`, `arm64-v8a`, `x86`, `x86_64`, strips debug symbols and creates `manifest.json`. `--verify` validates ELF class/machine, all 16 SHA256 pins and integration patches. The SDK/work paths must have no spaces for ndk-build on Windows. Requirements: NDK 27.2.12479018, CMake 3.22.1, Git and Python. Options `--sdk`, `--work-dir`, `--cores`, `--abis`, `--jobs` allow bounded rebuilds. Packaging requires all four ABIs; none is silently substituted.

Patches cover Android API23 minizip file APIs, explicit static C++ runtime linkage, DuckStation input/SRAM/options/version and conversion to the original Libretro option API supported by LibretroDroid 0.14, fixed-width Xbyak enum representation for modern Clang, GLES3 Beetle builds and Mupen's Android build recipe. Legacy Mupen additionally needs current resampler callback signatures, historical common-symbol behavior, NEON audio assembly on ARM32 and a word-load/zero-extension sequence replacing out-of-range ARM halfword loads. No compiler errors are globally suppressed.

Third-party license notices are packaged under `src/main/assets/core-licenses/psx-n64`, with original dependency paths retained. Exact upstream sources plus all modifications and build instructions are provided above and in `patches`; any public binary release should also attach corresponding source archives. SHA256 establishes artifact identity, not an upstream signature or game compatibility certification.

Graphics options update: the legacy DuckStation context negotiation now recognizes the frontend OPENGLES3 preference and requests GLES 3.0 first. OpenGL renderer and resolution choices are exposed through the shared core options UI, with saved per-core/system overrides and reset. Vulkan/Direct3D choices are excluded by this GLES frontend. No GPU gameplay/performance result on the TCL is claimed. See `../docs/CORE-GRAPHICS-OPTIONS-2026-12-10.md`.
