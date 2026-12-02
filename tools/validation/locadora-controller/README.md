# Controller navigation regression checks

Run `node tools/validation/locadora-controller/test_controller_navigation.mjs`.

The suite executes production modules in a Node VM with layout/input doubles. It verifies DOM/native focus reconciliation, rejection of background DOM focus during a modal, cardinal alignment, modal confinement, nested overlay return, origin retention after 80 selections, stable identity after DOM replacement, nearest same-group fallback after deletion, dominant analog direction, D-pad precedence, held button handling, native bridge ownership, and neutral deadzones.

Research used to choose behavior:
- Android TV navigation: https://developer.android.com/training/tv/get-started/navigation — predictable directional neighbors, all visible controls reachable, Back returns through the current hierarchy.
- Xbox Accessibility Guideline 112: https://learn.microsoft.com/en-us/xbox/accessibility/xbox-accessibility-guidelines/112 — consistent methods and predictable focus movement throughout menus.
- Xbox Accessibility Guideline 113: https://learn.microsoft.com/en-us/xbox/accessibility/xbox-accessibility-guidelines/113 — visible focus and confinement to interactive controls inside an active dialog.

These tests do not demonstrate physical-controller behavior, actual browser layout, or TV performance. Validate those separately with the real interface. Existing L2/R2, Select and shoulder assignments are preserved.
