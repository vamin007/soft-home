#!/bin/bash
# Downloads the four files build.sh needs into tools/, from Google's and Maven Central's servers, and checks each one.
set -euo pipefail
cd "$(dirname "$0")"
google=https://dl.google.com/dl/android/maven2/com/android/tools
case $(uname -s) in
  Darwin) os=osx aapt2=a43df4c45549e8a877a8d61b130ee255669eec8a36064f2fc8cd58206457f2a3 ;;
  Linux) os=linux aapt2=fa1014cb1431622d292ef55ba870e75882ea19987bec541698b912f446a2d08f ;;
  *) echo "aapt2 is only fetched for macOS and Linux." >&2; exit 1 ;;
esac

get() {                                                  # <file> <SHA-256> <address>
  if [ -f "$1" ]; then return; fi
  echo "Downloading $1"
  curl -fsSL "$3" -o "$1.part"
  if ! echo "$2  $1.part" | shasum -a 256 -c - >/dev/null; then
    rm "$1.part"
    echo "$1 is not the expected file, so it was not kept." >&2
    exit 1
  fi
  mv "$1.part" "$1"
}

get android-all.jar edced221f686f89ad592b3354bb7fbfeca8537268298cc0d8a2b0b62e740316a \
  https://repo1.maven.org/maven2/org/robolectric/android-all/5.1.1_r9-robolectric-r2/android-all-5.1.1_r9-robolectric-r2.jar
get r8.jar 1b6a1ae2e088c7821256c71e1e5df7b0d0b1e4ed397bede779bfe116754895ac "$google/r8/9.6.3/r8-9.6.3.jar"
get apksig.jar 7ae2e5980c77d853e3513074ee7c822bbdcdcde1668889d17faa7fe8bc8aa821 "$google/build/apksig/9.5.3/apksig-9.5.3.jar"
get aapt2.jar "$aapt2" "$google/build/aapt2/9.5.3-16666295/aapt2-9.5.3-16666295-$os.jar"
