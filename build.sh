#!/usr/bin/env bash
# Builds the Kotlin Nijatva Vault without Gradle:
#   aapt2 (resources) -> kotlinc (classes) -> d8 (dex) -> zipalign -> apksigner
set -euo pipefail
cd "$(dirname "$0")"

JAVA_HOME=${JAVA_HOME:-/scratch/work/jdk}
ANDROID_HOME=${ANDROID_HOME:-/scratch/work/sdk}
KT=${KT:-/scratch/work/kt}
BT="$ANDROID_HOME/build-tools/34.0.0"
AJAR="$ANDROID_HOME/platforms/android-34/android.jar"
JAVA="$JAVA_HOME/bin/java"

NAME=nijatva-vault-kt
VERSION=3.0.0
CODE=4

rm -rf build && mkdir -p build/classes build/dex

echo "== aapt2 compile"
"$BT/aapt2" compile --dir app/res -o build/res.zip

echo "== aapt2 link"
"$BT/aapt2" link -o build/base.apk -I "$AJAR" \
  --manifest app/AndroidManifest.xml -R build/res.zip \
  --min-sdk-version 26 --target-sdk-version 34 \
  --version-code $CODE --version-name $VERSION --auto-add-overlay

echo "== kotlinc"
find app/src/main/java -name '*.kt' > build/sources.txt
"$JAVA" -Xmx700m -XX:MaxMetaspaceSize=256m -cp "$KT/kotlin-compiler.jar:$KT/kotlin-stdlib.jar:$KT/coroutines.jar:$KT/trove.jar:$KT/annotations.jar" \
  org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
  -no-stdlib -jvm-target 1.8 -nowarn \
  -cp "$AJAR:$KT/kotlin-stdlib.jar" \
  -d build/classes @build/sources.txt

echo "== d8"
find build/classes -name '*.class' > build/classes.txt
"$JAVA" -cp "$BT/lib/d8.jar" com.android.tools.r8.D8 \
  --lib "$AJAR" --min-api 26 --output build/dex \
  @build/classes.txt "$KT/kotlin-stdlib.jar"

cd build && zip -q -j base.apk dex/classes.dex && cd ..

echo "== sign"
mkdir -p tools
if [ ! -f tools/debug.keystore ]; then
  "$JAVA_HOME/bin/keytool" -genkeypair -keystore tools/debug.keystore -storetype PKCS12 \
    -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass android -keypass android -dname "CN=Android Debug,O=Android,C=US" >/dev/null 2>&1
fi
"$BT/zipalign" -f -p 4 build/base.apk build/aligned.apk
mkdir -p dist
"$JAVA" -jar "$BT/lib/apksigner.jar" sign --ks tools/debug.keystore --ks-type PKCS12 \
  --ks-pass pass:android --ks-key-alias androiddebugkey --key-pass pass:android \
  --min-sdk-version 26 --v4-signing-enabled false \
  --out "dist/$NAME-$VERSION.apk" build/aligned.apk
echo "== done"
ls -lh "dist/$NAME-$VERSION.apk"
