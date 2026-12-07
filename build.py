"""Build a locally signed debug APK on Windows with JDK 17 and Android SDK 35."""

import argparse
import os
from pathlib import Path
import shutil
import subprocess
import zipfile


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--sdk', type=Path, help='Android SDK root (defaults to ANDROID_HOME)')
    args = parser.parse_args()
    sdk_value = args.sdk or os.environ.get('ANDROID_HOME') or os.environ.get('ANDROID_SDK_ROOT')
    if not sdk_value:
        parser.error('Set ANDROID_HOME or pass --sdk')
    sdk = Path(sdk_value).resolve()
    android_jar = sdk / 'platforms/android-35/android.jar'
    tools = sdk / 'build-tools/35.0.0'
    if not android_jar.is_file():
        android_jar = sdk / 'platform/android-35/android.jar'
        tools = sdk / 'tools/android-15'
    if not android_jar.is_file() or not (tools / 'aapt2.exe').is_file():
        parser.error('Android SDK Platform 35 and Build Tools 35.0.0 are required')

    env = os.environ.copy()
    java_home = env.get('JAVA_HOME')
    if not java_home:
        javac = shutil.which('javac.exe')
        if not javac:
            parser.error('Set JAVA_HOME to JDK 17 or put its bin directory on PATH')
        java_home = Path(javac).resolve().parent.parent
    jdk = Path(java_home).resolve()
    env['JAVA_HOME'] = str(jdk)
    env['PATH'] = str(jdk / 'bin') + os.pathsep + env['PATH']

    root = Path(__file__).resolve().parent
    out = root / 'build'
    classes = out / 'classes'
    classes.mkdir(parents=True, exist_ok=True)

    def run(*command):
        subprocess.run([str(arg) for arg in command], check=True, cwd=root, env=env)

    sources = sorted((root / 'src').rglob('*.java'))
    classes_jar = out / 'classes.jar'
    run(jdk / 'bin/javac.exe', '-encoding', 'UTF-8', '--release', '8', '-classpath',
        android_jar, '-d', classes, *sources)
    run(jdk / 'bin/jar.exe', 'cf', classes_jar, '-C', classes, '.')
    run(tools / 'd8.bat', '--lib', android_jar, '--min-api', '23', '--output', out, classes_jar)

    unsigned = out / 'unsigned.apk'
    aligned = out / 'aligned.apk'
    run(tools / 'aapt2.exe', 'link', '-o', unsigned, '-I', android_jar, '--manifest',
        root / 'AndroidManifest.xml', '--min-sdk-version', '23', '--target-sdk-version', '35')
    with zipfile.ZipFile(unsigned, 'a', zipfile.ZIP_DEFLATED) as archive:
        archive.write(out / 'classes.dex', 'classes.dex')
    run(tools / 'zipalign.exe', '-f', '4', unsigned, aligned)

    key = root / 'debug.keystore'
    if not key.exists():
        run(jdk / 'bin/keytool.exe', '-genkeypair', '-keystore', key, '-storepass', 'android',
            '-keypass', 'android', '-alias', 'androiddebugkey', '-dname',
            'CN=TGAM Debug,O=TGAM,C=CN', '-keyalg', 'RSA', '-keysize', '2048', '-validity', '10000')
    apk = root / 'TGAM-Receiver.apk'
    run(tools / 'apksigner.bat', 'sign', '--ks', key, '--ks-pass', 'pass:android', '--key-pass',
        'pass:android', '--out', apk, aligned)
    run(tools / 'apksigner.bat', 'verify', '--verbose', apk)
    print('APK', apk)


if __name__ == '__main__':
    main()
