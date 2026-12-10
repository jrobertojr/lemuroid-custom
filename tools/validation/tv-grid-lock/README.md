# TV grid focus probes

Build with JDK17/Android SDK35 via build_probe.py and build_locadora_probe.py. Generated APKs stay under build/tv-grid-lock-20261210. Install only on an explicitly identified authorized device with the matching debug target app signature.

TVGridLockProbe covers eight Compose themes and native Essential, repeated directional boundaries, native View focus inside BaseGridView, Start/B and section shortcuts. Temporary theme changes use Compose state and a read-only SharedPreferences proxy; persisted settings are never edited. Use -e nativeOnly true for the focused native check. Synthetic key Down/Up events share downTime and source GAMEPAD.

LocadoraGridLockProbe targets the actual :locadora process and packaged WebView. It checks native menu/details return to the same card and directional boundaries stay in #tv-game-grid. It performs no ROM download/delete or preference writes.

The probes save JSON and PNG evidence in target filesDir. Inspect INSTRUMENTATION_RESULT and INSTRUMENTATION_CODE; adb exit status alone does not prove test success. Uninstall only these temporary probe packages after collecting evidence; preserve the target app and its data. These probes do not replace physical TV/controller/gameplay validation.
