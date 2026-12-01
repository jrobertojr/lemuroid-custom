"""Build a standalone instrumentation APK; reflective access uses the installed debug app."""
from pathlib import Path
import os
import subprocess
import zipfile

ROOT = Path(__file__).resolve().parents[3]
OUT = ROOT / 'build/five-profiles-20261130/probe'
OUT.mkdir(parents=True, exist_ok=True)
SDK = Path(os.environ['LOCALAPPDATA']) / 'Android/Sdk'
BT = SDK / 'build-tools/35.0.0'
ANDROID = SDK / 'platforms/android-35/android.jar'
JAVA = Path(os.environ['JAVA_HOME']) / 'bin'
manifest = OUT / 'AndroidManifest.xml'
manifest.write_text('''<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="org.lemuroid.validation.profiles"><uses-sdk android:minSdkVersion="26" android:targetSdkVersion="31"/><application android:label="Profile rendering probe" android:debuggable="true"/><instrumentation android:name="org.lemuroid.validation.ProfileRenderingProbe" android:targetPackage="com.swordfish.lemuroid.debug"/></manifest>''', encoding='utf-8')
classes = OUT / 'classes'
classes.mkdir(exist_ok=True)

def run(args):
    subprocess.run([str(x) for x in args], check=True)

run([JAVA/'javac.exe', '-encoding', 'UTF-8', '-source', '8', '-target', '8', '-classpath', ANDROID, '-d', classes, Path(__file__).with_name('ProfileRenderingProbe.java')])
run([BT/'d8.bat', '--lib', ANDROID, '--output', OUT, *classes.rglob('*.class')])
apk = OUT/'unsigned.apk'
run([BT/'aapt.exe', 'package', '-f', '-M', manifest, '-I', ANDROID, '-F', apk])
with zipfile.ZipFile(apk, 'a') as z:
    z.write(OUT/'classes.dex', 'classes.dex')
run([BT/'apksigner.bat', 'sign', '--ks', ROOT/'debug.keystore', '--ks-pass', 'pass:android', '--out', OUT/'probe.apk', apk])
print(OUT/'probe.apk')
