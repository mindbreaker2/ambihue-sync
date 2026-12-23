#!/bin/sh
set -eu
HERE="$(CDPATH='' cd -- "$(dirname -- "$0")" && pwd -P)"
BASE="$(CDPATH='' cd -- "$HERE/../.." && pwd -P)"
CACHE="${KOTLIN_TEST_CACHE:-${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1}"
if [ -n "${JAVA_HOME:-}" ]; then JAVA="$JAVA_HOME/bin/java"; else JAVA="$(command -v java)"; fi
findjar() { find "$CACHE/$1/$2/$3" -name '*.jar' -type f | head -1; }
STD="$(findjar org.jetbrains.kotlin kotlin-stdlib 1.7.10)"
KCOMP="$(findjar org.jetbrains.kotlin kotlin-compiler-embeddable 1.7.10)"
REFLECT="$(findjar org.jetbrains.kotlin kotlin-reflect 1.7.10)"
SCRIPT="$(findjar org.jetbrains.kotlin kotlin-script-runtime 1.7.10)"
TROVE="$(findjar org.jetbrains.intellij.deps trove4j 1.0.20200330)"
ANN="$(findjar org.jetbrains annotations 13.0)"
JSON="$(findjar org.json json 20180813)"
for J in "$STD" "$KCOMP" "$REFLECT" "$SCRIPT" "$TROVE" "$ANN" "$JSON"; do test -f "$J"; done
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT HUP INT TERM
SRC="$BASE/app/src/main/java/io/github/doc_clemens/ambihue"
"$JAVA" -Xmx384m -cp "$KCOMP:$STD:$REFLECT:$SCRIPT:$TROVE:$ANN" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler     -no-stdlib -no-reflect -classpath "$STD:$JSON" -d "$TMP/tests.jar"     "$HERE/AndroidPrefsStub.kt" "$HERE/HueStub.kt" "$HERE/PositionChecks.kt" "$SRC/Mapper.kt" "$SRC/Prefs.kt"
"$JAVA" -Xmx128m -cp "$TMP/tests.jar:$STD:$JSON" io.github.doc_clemens.ambihue.PositionChecksKt
