# N64 ARM32 synthetic functional diagnostics

These original CC0 fixtures and frontend run outside the app. They never launch/install the APK, read its preferences, or read/write player ROMs or saves. The explicit `--serial` is required. Remote files stay only in `/data/local/tmp/lemuroid-n64-arm32-probe`; no recursive cleanup is performed.

## Reproduce

Use NDK27.2.12479018 and the pinned Next source from the module manifest:

```powershell
python tools/n64-arm32-validation/run_probe.py --source C:/Temp/n64a32-20261210/src --core lemuroid-core-n64-arm32/src/main/jniLibs/armeabi-v7a/libn64_arm32_experimental_libretro_android.so --output build/n64-arm32-validation/new-attempt --serial YOUR_SERIAL --frames 120
```

`--baseline` permits old cores without the diagnostic exports. In that mode runtime JIT execution remains **unknown**, regardless of requested option or successful CPU output. One core/mode runs in each fresh process; use a different output directory for every investigation. Both requested CPU modes run even if one exits with a test failure; `results.json` is emitted and the runner exits nonzero if either fails. Default `--frames 120` is a functional sample, not a sustained benchmark.

## Original fixture

`fixture.py` creates a2MiB big-endian ROM without Nintendo bootcode, SDK or game content. An original boot stub copies the payload to RDRAM. Ten words at0x10000 check a magic marker, integer loop sum, high/low result of `(1ULL<<32)-1`, COP1 `1.5f+2.25f`, branch delay-slot count, explicit round/trunc of1.5, a big-endian LWL/LWR pair, and unordered NaN comparison. The test loops independently to let VI events run. Exception/TLB handling, all rounding modes, NaN payload propagation, self-modification and every64-bit/FPU operation are **not** covered.

CPU writes an RGBA5551 red/green framebuffer to RAM and configures VI. No RSP microcode or RDP display list runs. A repeating stereo square wave exercises AI DMA and audio delivery. This synthetic sound is not audible-gameplay validation. The frontend samples the center pixel of its own FBO with `glReadPixels` and requires color before/after EGL recreation. This proves a narrow VI presentation path and does not establish pixel-perfect RDP rendering or broad graphics compatibility.

## Candidate results on10/12/2026

Actual target was USB MotoG54, with an ARM32 executable process, EGL3 pbuffer and PowerVR B-Series BXM-8-256/OpenGL ES3.2. It was **not the TCL/Mali-G57**. Published candidate ELF SHA256: `78660112f4e690f9f78984336e70ee2dbb70ac474f12291d17bd10359cbe968e`. Expanded ROM SHA256: `da35d1781865ac99a5c0c307d9e04cbd4edc12986b83ede1e12b5627f85aead8`.

Both cached interpreter and dynarec passed all ten CPU words, progressed RAM, serialized/restored its counter, delivered nonzero audio, rendered colored pixels before/after replacing the EGLContext, and unloaded. State size16,793,412 bytes; save aggregate296,960 bytes. Dynarec emitted-code entry counter6,794,829, compilation calls2, invalidation calls8; cached interpreter0. Counters were explicitly enabled before load; the module default is disabled. These are entries (modulo2^32), not unique blocks, and compilation/invalidation are call counts.

The save check directly changes the exported Libretro aggregate, writes/reads its bytes in the probe directory and restores the original aggregate. It proves the aggregate/file transport roundtrip. It does **not** exercise actual EEPROM/SRAM/FlashRAM/Pak commands, cold persistence, AtomicFile app handling or player saves. Four controller port types are registered, but fixture has no PIF/SI controller command: actual input callback counts were0. Physical buttons, analog axes, rumble and Pak operations remain pending.

## Existing cores: same expanded CPU fixture

The options in each raw log are **synthetic probe defaults/overrides**, not the user's preferences. Common overrides: requested CPU, GLideN64/HLE (where offered), threaded renderingFalse,320x240. ParaLLEl specifically requests Rice/HLE/320x240. Other options remain the exact core-provided defaults printed in the log, and plugin sets differ. These are diagnostic comparisons, not calibrated equivalent game settings.

| Core | CPU words cached / requested dynarec | VI pixel sample before / after recreation | Interpretation |
| --- | --- | --- | --- |
| New candidate |10/10;10/10 |121/9 both modes | Narrow complete probe passed |
| Existing Next GLES3 |10/10;10/10 |121/0 both modes | Synthetic context-recreation sample failed; investigate frontend/core contract |
| Existing Mupen legacy |10/10;8/10 |120/9 cached;120/10 dynarec | Dynarec high32 DADDIU result and NaN condition differed; narrow reproducible diagnostic, not a TCL gameplay result |
| Existing ParaLLEl Rice320x240 |10/10;10/10 |0/10 both modes | Initial sample failed; Rice/FBO contract requires investigation; do not generalize to app rendering |

All four cores delivered nonzero audio and roundtripped state/RAM counter and save aggregate during these attempts. Failures are preserved; no assertion was relaxed. Current cores lack the custom runtime counter, so executing JIT remains **unproven** in these baselines. An old core's CPU-option name alone is not evidence.

`SYNTHETIC_RUN_NS` is inclusive wall time around `retro_run`, with synchronous GPU pixel reads and candidate instrumentation. It records raw timing for diagnosis, including overhead; it must **not** be used to claim an optimization or compare sustained speed. There are no3repetitions, warmup/thermal stability, real game workloads or TCL measurements. RSP-task counter0 is expected for this fixture and does not validate HLE.

Raw expanded-attempt logs/results are retained under `evidence/20261210`. Earlier six-word exploratory attempts remain in workspace `build/n64-arm32-validation` and are superseded by the expanded fixture. The authoritative runtime finding is functional JIT execution on Moto ARM32; optimization for TCL, gameplay accuracy, audible audio, saves by each chip, app lifecycle/controller behavior and sustained comparison remain pending.
