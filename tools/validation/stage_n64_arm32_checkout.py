"""Copy only this task's owned inputs into an existing clean baseline worktree."""
import hashlib
import json
from pathlib import Path
import shutil
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[2]
TARGET = Path(sys.argv[1]).resolve()
BASE = 'd4aac16706c5e58264aabef8ca992adf29cc9464'
assert TARGET != ROOT
assert subprocess.check_output(['git', '-C', str(TARGET), 'rev-parse', 'HEAD']).decode().strip() == BASE
files = [
    'settings.gradle.kts', 'lemuroid-app/build.gradle.kts',
    'lemuroid-app-ext-free/src/main/java/com/swordfish/lemuroid/ext/feature/core/CoreUpdaterImpl.kt',
    'lemuroid-app-ext-play/src/main/java/com/swordfish/lemuroid/ext/feature/core/CoreUpdaterImpl.kt',
    'lemuroid-app/src/main/java/com/swordfish/lemuroid/app/shared/game/GameLauncher.kt',
    'lemuroid-app/src/main/java/com/swordfish/lemuroid/app/shared/game/viewmodel/GameViewModelRetroGameView.kt',
    'lemuroid-app/src/main/java/com/swordfish/lemuroid/app/shared/gamepreferences/GamePreferencesActivity.kt',
    'lemuroid-app/src/main/java/com/swordfish/lemuroid/app/shared/hub/MultiplayerContracts.kt',
    'lemuroid-app/src/test/java/com/swordfish/lemuroid/app/shared/hub/MultiplayerRomSyncTest.kt',
    'retrograde-app-shared/src/main/java/com/swordfish/lemuroid/lib/core/CoreVariablesManager.kt',
    'retrograde-app-shared/src/main/java/com/swordfish/lemuroid/lib/library/CoreCompatibility.kt',
    'retrograde-app-shared/src/main/java/com/swordfish/lemuroid/lib/library/CoreID.kt',
    'retrograde-app-shared/src/main/java/com/swordfish/lemuroid/lib/library/GameSystem.kt',
    'retrograde-app-shared/src/main/java/com/swordfish/lemuroid/lib/library/PsxN64CoreConfigs.kt',
    'retrograde-app-shared/src/main/java/com/swordfish/lemuroid/lib/library/N64Arm32CoreConfig.kt',
    'retrograde-app-shared/src/test/java/com/swordfish/lemuroid/lib/core/N64Arm32CoreConfigTest.kt',
    'retrograde-app-shared/src/test/java/com/swordfish/lemuroid/lib/core/Ps1Arm32CoreConfigTest.kt',
    'retrograde-app-shared/src/test/java/com/swordfish/lemuroid/lib/core/PsxN64CoreConfigsTest.kt',
]
files += [p.relative_to(ROOT).as_posix() for p in (ROOT/'lemuroid-core-n64-arm32').rglob('*')
          if p.is_file() and not {'build', '__pycache__'}.intersection(p.relative_to(ROOT).parts)]
rows = []
for name in files:
    source, dest = ROOT/name, TARGET/name
    dest.parent.mkdir(parents=True, exist_ok=True)
    shutil.copy2(source, dest)
    rows.append(dict(file=name, sha256=hashlib.sha256(dest.read_bytes()).hexdigest()))
out = ROOT/'build/n64-arm32-20261210'
out.mkdir(parents=True, exist_ok=True)
(out/'isolated-inputs.json').write_text(json.dumps(dict(base=BASE, checkout=str(TARGET), files=rows), indent=2)+'\n')
print('Staged', len(rows), 'owned inputs; concurrent Multiplayer UI files were not copied.')
