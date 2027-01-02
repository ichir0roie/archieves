#!/bin/bash
# アプリをビルドし、つないである端末に入れて開く。
#
#   ./.claude/scripts/android-install.sh          # local
#   ./.claude/scripts/android-install.sh dev
#
# 端末が複数あるとき(エミュレータも数える)は ANDROID_SERIAL で指す
set -euo pipefail

SCRIPTS="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ENVIRONMENT="${1:-local}"
PACKAGE="io.github.ichir0roie.archieves"
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"
ADB="$ANDROID_HOME/platform-tools/adb"

case "$ENVIRONMENT" in
  local | dev) ;;
  *)
    echo "android-install.sh: 環境は local か dev($ENVIRONMENT は無い)" >&2
    exit 1
    ;;
esac

if [ -z "${ANDROID_SERIAL:-}" ]; then
  devices="$("$ADB" devices | awk 'NR > 1 && NF')"
  ready="$(awk '$2 == "device" { print $1 }' <<< "$devices")"
  if [ "$(grep -c . <<< "$ready")" -ne 1 ]; then
    echo "android-install.sh: 使える端末が一つに決まらない。無ければつなぎ、複数なら ANDROID_SERIAL で指す" >&2
    echo "${devices:-(端末なし)}" >&2
    echo "unauthorized は端末の画面で許可する。no permissions は .claude/docs/android.md の「実機」" >&2
    exit 1
  fi
  ANDROID_SERIAL="$ready"
fi
export ANDROID_SERIAL

if [ "$ENVIRONMENT" = local ]; then
  # テスト用の API(.claude/docs/android.md の「local の API」)へ、端末の 127.0.0.1:8081 からつなぐ
  "$ADB" reverse tcp:8081 tcp:8081
elif [ ! -f "$SCRIPTS/../../source/android/environments/$ENVIRONMENT.properties" ]; then
  "$SCRIPTS/android-environment.sh" "$ENVIRONMENT"
fi
"$SCRIPTS/android.sh" --console=plain ":app:install${ENVIRONMENT^}Debug"
"$ADB" shell am start -n "$PACKAGE.$ENVIRONMENT/$PACKAGE.MainActivity"
