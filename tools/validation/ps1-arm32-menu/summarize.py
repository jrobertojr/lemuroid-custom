"""Collect final local evidence without treating callback frames as a benchmark."""
import json
from pathlib import Path
import xml.etree.ElementTree as ET

root = Path(__file__).resolve().parents[3]
out = root / 'build/ps1-arm32-20261210'
tests = {}
for module, task in [('retrograde-app-shared', 'testDebugUnitTest'),
                     ('lemuroid-app', 'testFreeDynamicDebugUnitTest')]:
    rows = [ET.parse(p).getroot() for p in (root / module / 'build/test-results' / task).glob('TEST-*.xml')]
    assert rows, module
    totals = {k: sum(int(r.get(k, '0')) for r in rows) for k in ['tests', 'failures', 'errors', 'skipped']}
    assert not any(totals[k] for k in ['failures', 'errors', 'skipped']), totals
    tests[module] = totals
lint = ET.parse(root / 'lemuroid-app/build/reports/lint-results-freeDynamicDebug.xml').getroot()
severities = {}
for issue in lint:
    kind = issue.get('severity')
    severities[kind] = severities.get(kind, 0) + 1
assert not severities.get('Error') and not severities.get('Fatal')
menus = {}
for abi in ['armv7', 'arm64']:
    log = (out / f'menu-{abi}.log').read_text(encoding='utf-8-sig')
    assert 'INSTRUMENTATION_CODE: 0' in log and 'result=PASS;' in log
    line = next(l for l in log.splitlines() if l.startswith('INSTRUMENTATION_RESULT: checks='))
    menus[abi] = json.loads(line.split('checks=', 1)[1])
assert 'GLES PASS:' in (out / 'gles-independent.log').read_text(encoding='utf-8-sig')
native = (out / 'native-probes.log').read_text(encoding='utf-8-sig')
assert 'BORDER PASS 64' in native and 'options=113' in native
assert native.count('RUNTIME PASS') == 3 and 'ACTIVE_CONTEXT_DESTROY fallback run passed' in native
result = dict(tests=tests, lint=severities, menuChecks=menus,
              apks=[json.loads((out / f'apk-{abi}.json').read_text()) for abi in ['armeabi-v7a', 'arm64-v8a']],
              core=json.loads((root / 'lemuroid-core-ps1-arm32/manifest.json').read_text()),
              tclPerformanceMeasured=False, commercialGameplayTested=False,
              audibleAudioTested=False, jitExecutionProfiled=False)
(out / 'validation-summary.json').write_text(json.dumps(result, indent=2, ensure_ascii=False) + '\n', encoding='utf-8')
print('PASS: final artifacts/evidence collected; no TCL performance claim.')
