#!/usr/bin/env bash
# Build full offline NearTalk APK (bundled OPUS-MT + SenseVoiceSmall INT8) for HarmonyOS 4 / Android without GMS
set -euo pipefail

export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home}"
export ANDROID_HOME="${ANDROID_HOME:-/opt/homebrew/share/android-commandlinetools}"
export PATH="$JAVA_HOME/bin:$ANDROID_HOME/platform-tools:$PATH"

ROOT="$(cd "$(dirname "$0")" && pwd)"
OPUS_DIR="${NT_OPUS_ASSETS:-$HOME/NearTalkBuild/opus-assets-0.4.2}"
VOICE_DIR="${NT_VOICE_ASSETS:-$HOME/NearTalkBuild/voice-assets-0.4.2}"

python3 "$ROOT/checks/prepare_opus.py" --out "$OPUS_DIR" --verify-only || python3 "$ROOT/checks/prepare_opus.py" --out "$OPUS_DIR"
python3 "$ROOT/checks/prepare_voice.py" --out "$VOICE_DIR" --verify-only || python3 "$ROOT/checks/prepare_voice.py" --out "$VOICE_DIR"

"$ROOT/android/gradlew" -p "$ROOT/android" \
  "-PntOpusAssets=$OPUS_DIR" \
  "-PntVoiceAssets=$VOICE_DIR" \
  :app:testDebugUnitTest :app:assembleDebug --console=plain

echo "APK ready: $ROOT/android/app/build/outputs/apk/debug/app-debug.apk"
