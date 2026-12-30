#!/bin/bash
# Installs build/SoftHome.apk on one Fire TV Stick over Wi-Fi.   ./install.sh 192.168.1.23
set -euo pipefail
cd "$(dirname "$0")"
ip=${1:?"Usage: ./install.sh <the stick's IP address>"}
adb connect "$ip:5555" >/dev/null
stick() { adb -s "$ip:5555" "$@" </dev/null | tr -d '\r'; }

echo "$ip is \"$(stick shell settings get global device_name)\", model $(stick shell getprop ro.product.model)."
read -r -p "Is that the right TV? (yes/no) " ok
[ "$ok" = yes ] || { echo "Nothing was changed."; exit 1; }

result=$(stick install -r build/SoftHome.apk 2>&1 || true)
if [[ $result != *Success* ]]; then
  echo "$result"
  echo "If it says the signatures don't match, an older Soft Home with another key is installed. Remove it first:"
  echo "  adb -s $ip:5555 uninstall dev.softhome"
  exit 1
fi
stick shell pm grant dev.softhome android.permission.READ_LOGS            # to notice the Home button
stick shell appops set dev.softhome GET_USAGE_STATS allow                 # to rank apps by use
stick shell am force-stop dev.softhome                                    # permissions apply from the next start
stick shell am start -n dev.softhome/.HomeActivity >/dev/null
echo "Installed. Press Home."
