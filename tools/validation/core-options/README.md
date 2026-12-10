# Core options native Android probe

Build with `build_probe.py` using JDK 17 and Android SDK 35. Install the generated APK on the authorized device with the matching debug-signed target app, then run `am instrument -w org.lemuroid.validation.coreoptions/org.lemuroid.validation.CoreOptionsProbe`.

The probe opens the TV Activity on the phone and substitutes an in-memory SharedPreferences proxy for the duration of the test. It exercises the actual Android dialog list, value selection, persistence callback, cancel and reset flow. The real preference object is restored in finally. No ROM is loaded; no player saves or preferences are written. Read INSTRUMENTATION_CODE and the result bundle, not only adb exit status.

UiAutomation is connected before opening the Activity, and the first assertion waits for the actual options window. Button text matches case-insensitively because Android themes capitalize actions. Generated output is under build/core-options-20261210. Remove only the temporary validation APK when finished.
