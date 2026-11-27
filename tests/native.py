"""The Apple and Android checks of customer-wallet.

Usage: python3 tests/native.py apple|android

apple: compiles every Swift source with tests/apple/main.swift for this Mac and runs it from the package root against
the shared fixtures, then type-checks the sources for the iOS simulator, Mac Catalyst and the Apple TV simulator, the
targets the application compiles them for.
android: copies the Gradle project in tests/android/gradle to a temporary folder and runs it: every Kotlin source, its
Android calls compiled against the Android SDK's android.jar, with the checks in tests/android, run on the JVM against
the same fixtures. Gradle takes the Kotlin plugin from its cache or downloads it.
"""
import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile

root = Path(__file__).resolve().parents[1]
ANDROID_PLATFORM = "android-36"
# Kotlin files the JVM check leaves out (they need more than android.jar).
JVM_EXCLUDED = []


def sdk_path(sdk):
    return subprocess.run(["xcrun", "--sdk", sdk, "--show-sdk-path"], capture_output=True, text=True, check=True).stdout.strip()


def apple():
    sources = sorted(str(path) for path in (root / "implementation/apple/Sources").glob("*.swift"))
    with tempfile.TemporaryDirectory() as directory:
        program = Path(directory) / "check"
        subprocess.run(["swiftc", *sources, str(root / "tests/apple/main.swift"), "-o", str(program)], check=True)
        subprocess.run([str(program)], cwd=root, check=True)
    mac = sdk_path("macosx")
    targets = {
        "iOS simulator": ["-sdk", sdk_path("iphonesimulator"), "-target", "arm64-apple-ios17.0-simulator"],
        "Mac Catalyst": ["-sdk", mac, "-target", "arm64-apple-ios17.0-macabi", "-Fsystem", f"{mac}/System/iOSSupport/System/Library/Frameworks",
                         "-I", f"{mac}/System/iOSSupport/usr/lib/swift"],
        "Apple TV simulator": ["-sdk", sdk_path("appletvsimulator"), "-target", "arm64-apple-tvos17.0-simulator"],
    }
    for name, flags in targets.items():
        subprocess.run(["swiftc", "-typecheck", *flags, *sources], check=True)
        print(f"{name} type-check passed")


def android_sdk():
    # sdkmanager sits in <SDK>/cmdline-tools/<version>/bin; ANDROID_HOME and the usual folders come after it.
    sdkmanager = shutil.which("sdkmanager")
    candidates = [str(Path(sdkmanager).resolve().parents[3]) if sdkmanager else None, os.environ.get("ANDROID_HOME"), os.environ.get("ANDROID_SDK_ROOT"),
                  "/opt/homebrew/share/android-commandlinetools", str(Path.home() / "Library/Android/sdk"), "/usr/local/share/android-commandlinetools"]
    for candidate in candidates:
        if candidate and (Path(candidate) / "platforms" / ANDROID_PLATFORM / "android.jar").is_file():
            return Path(candidate)
    sys.exit(f"no Android SDK with platforms/{ANDROID_PLATFORM}/android.jar: set ANDROID_HOME")


def gradle(project, scratch, properties, *tasks, sdk=None):
    environment = {**os.environ, "GRADLE_OPTS": f"-Djava.io.tmpdir={scratch}"}
    if sdk is not None:
        environment["ANDROID_HOME"] = str(sdk)
    arguments = [f"-P{key}={value}" for key, value in properties.items()]
    subprocess.run(["gradle", "--no-daemon", "--console=plain", "--quiet", "-p", str(project), f"-Dorg.gradle.jvmargs=-Xmx2g -Djava.io.tmpdir={scratch}",
                    *arguments, *tasks], check=True, env=environment)


def android():
    sdk = android_sdk()
    with tempfile.TemporaryDirectory() as directory:
        scratch = Path(directory)
        project = scratch / "jvm"
        shutil.copytree(root / "tests/android/gradle", project)
        gradle(project, scratch, {"sources": root / "implementation/android/src/main/java", "checks": root / "tests/android",
                                  "androidJar": sdk / "platforms" / ANDROID_PLATFORM / "android.jar", "packageRoot": root,
                                  "buildRoot": scratch / "build", "exclude": ",".join(JVM_EXCLUDED)}, "run")


{"apple": apple, "android": android}.get(sys.argv[1] if len(sys.argv) > 1 else "", lambda: sys.exit("expected apple or android"))()
