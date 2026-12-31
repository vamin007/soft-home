#!/bin/bash
# Tests Soft Home and builds build/SoftHome.apk. Needs a JDK (17 or newer), and the first time the internet.
#   ./build.sh [folder of app artwork to test with]
set -euo pipefail
cd "$(dirname "$0")"
tools/get.sh
sdk=tools/android-all.jar
out=$(mktemp -d "${TMPDIR:-/tmp}/softhome.XXXXXX")
trap 'rm -rf "$out"' EXIT
mkdir -p "$out"/{desk,classes,dex,res} build

# The tests run while the app is being built, which is only kept if they pass.
(
  javac -nowarn -cp "$sdk" -d "$out/desk" src/dev/softhome/{Item,App,Mark,Browser,Art,Blocker,Host,Links,Maze,Net,Palette,Pen,Pointer,Rank,Rules,Site,Ui,Watch,Wiki}.java preview/*.java test/*.java tools/AdList.java
  java -Djava.awt.headless=true -cp "$out/desk:$sdk" dev.softhome.Tests assets ${1:+"$1"}
) &
tests=$!

javac --release 8 -nowarn -Xlint:-options -cp "$sdk" -d "$out/classes" src/dev/softhome/*.java 2>&1 | { grep -v '^Note' || true; }
java -cp tools/r8.jar com.android.tools.r8.D8 --release --no-desugaring --min-api 22 --lib "$sdk" --output "$out/dex" $(find "$out/classes" -name '*.class')

unzip -qo tools/aapt2.jar aapt2 -d "$out"
chmod +x "$out/aapt2"
"$out/aapt2" compile --dir res -o "$out/res"
"$out/aapt2" link -I "$sdk" --manifest AndroidManifest.xml -A assets -o "$out/raw.apk" "$out"/res/*.flat
(cd "$out/dex" && zip -qX ../raw.apk classes.dex)

if [ ! -f key/softhome.p12 ]; then
  mkdir -p key
  (umask 077; LC_ALL=C tr -dc 'A-Za-z0-9' < /dev/urandom | head -c 24 > key/password.txt) || true
  keytool -genkeypair -storetype PKCS12 -keystore key/softhome.p12 -alias softhome -keyalg RSA -keysize 2048 -validity 10950 \
    -dname "CN=Soft Home" -storepass:file key/password.txt 2>/dev/null
fi
mkdir -p "$out/sign"
javac -cp tools/apksig.jar -d "$out/sign" tools/Sign.java
java -cp "tools/apksig.jar:$out/sign" Sign key/softhome.p12 key/password.txt "$out/raw.apk" "$out/SoftHome.apk"

wait $tests
cp "$out/SoftHome.apk" build/SoftHome.apk
ls -l build/SoftHome.apk | awk '{print "Built build/SoftHome.apk, " $5 " bytes"}'
