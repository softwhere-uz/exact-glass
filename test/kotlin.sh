#!/bin/sh
# The Android half's pure logic (android/Props.kt, android/Blur.kt, android/Live.kt) on a plain JVM, without Gradle or a device: the
# Kotlin compiler that an Exact Android build has already put in Gradle's cache compiles them with
# test/kotlin/GlassLogicTest.kt, and the test runs. GlassView.kt (PixelCopy, the drawing) is checked on a device
# (test/checklist.md).
#
# usage: sh test/kotlin.sh            KOTLIN_VERSION overrides the compiler version looked for (default: newest cached)
set -eu
here=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
cache=${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1
jar() { # group artifact [version]
  dir="$cache/$1/$2"
  [ -d "$dir" ] || { echo "no $1:$2 in $cache (build any Exact Android app once)" >&2; exit 2; }
  v=${3:-$(ls "$dir" | sort -V | tail -1)}
  find "$dir/$v" -name "$2-$v.jar" | head -1
}
kv=${KOTLIN_VERSION:-$(ls "$cache/org.jetbrains.kotlin/kotlin-compiler-embeddable" | sort -V | tail -1)}
stdlib=$(jar org.jetbrains.kotlin kotlin-stdlib "$kv")
cp="$(jar org.jetbrains.kotlin kotlin-compiler-embeddable "$kv"):$stdlib:$(jar org.jetbrains.kotlin kotlin-script-runtime "$kv")"
cp="$cp:$(jar org.jetbrains.kotlin kotlin-reflect "$kv"):$(jar org.jetbrains.kotlin kotlin-daemon-embeddable "$kv")"
cp="$cp:$(jar org.jetbrains.kotlinx kotlinx-coroutines-core-jvm):$(jar org.jetbrains annotations 13.0)"
out=${KOTLIN_TEST_OUT:-$here/test/.kotlin-out}
rm -rf "$out"; mkdir -p "$out"
java -cp "$cp" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -classpath "$stdlib" -d "$out" \
  "$here/android/Props.kt" "$here/android/Blur.kt" "$here/android/Live.kt" "$here/test/kotlin/GlassLogicTest.kt" 2>&1 | grep -v "^warning:" || true
[ -f "$out/GlassLogicTestKt.class" ] || { echo "FAIL kotlin: the sources did not compile" >&2; exit 1; }
status=0; java -cp "$out:$stdlib" GlassLogicTestKt || status=$?
rm -rf "$out"
exit $status
