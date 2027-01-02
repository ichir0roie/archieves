#!/bin/bash
# source/android の Gradle を、手元の JDK・SDK とメモリの上限を付けて回す。引数はそのまま Gradle に渡す。
#
#   ./.claude/scripts/android.sh :core:test :app:testLocalDebugUnitTest
#
# JDK は JAVA_HOME、無ければ Android Studio に入っているもの。SDK は ANDROID_HOME、無ければ ~/Android/Sdk
set -euo pipefail

REPO="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
STUDIO_JDK="$HOME/Programs/android-studio/jbr"

if [ -z "${JAVA_HOME:-}" ] && [ -x "$STUDIO_JDK/bin/java" ]; then
  export JAVA_HOME="$STUDIO_JDK"
fi
export ANDROID_HOME="${ANDROID_HOME:-$HOME/Android/Sdk}"

if [ ! -x "${JAVA_HOME:-}/bin/java" ]; then
  echo "android.sh: JDK が無い。JAVA_HOME で JDK 25 を指す" >&2
  exit 1
fi
if [ ! -d "$ANDROID_HOME" ]; then
  echo "android.sh: Android の SDK が無い($ANDROID_HOME)。ANDROID_HOME で指す" >&2
  exit 1
fi

# daemon はスレッドが多く、glibc の既定だとスレッドごとの領域(arena)にヒープの外のメモリが溜まって戻らない
export MALLOC_ARENA_MAX="${MALLOC_ARENA_MAX:-2}"

cd "$REPO/source/android"
# 足りなくなっても、止まるのをこの枠の中だけにする(.claude/docs/testing.md の「手元のメモリ」)
if command -v systemd-run >/dev/null && [ -z "${CI:-}" ]; then
  exec systemd-run --user --scope -q -p MemoryMax=8G -p MemorySwapMax=0 ./gradlew "$@"
fi
exec ./gradlew "$@"
