#!/bin/sh
set -eu
HERE="$(CDPATH='' cd -- "$(dirname -- "$0")" && pwd -P)"

CACHE="${KOTLIN_TEST_CACHE:-${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1}"
BC_CACHE="${BC_TEST_CACHE:-${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1}"
if [ -n "${JAVA_HOME:-}" ]; then JAVA="$JAVA_HOME/bin/java"; else JAVA="$(command -v java)"; fi
findjar() { find "$1/$2/$3/$4" -name '*.jar' -type f | head -1; }
STD="$(findjar "$CACHE" org.jetbrains.kotlin kotlin-stdlib 1.7.10)"
KCOMP="$(findjar "$CACHE" org.jetbrains.kotlin kotlin-compiler-embeddable 1.7.10)"
REFLECT="$(findjar "$CACHE" org.jetbrains.kotlin kotlin-reflect 1.7.10)"
SCRIPT="$(findjar "$CACHE" org.jetbrains.kotlin kotlin-script-runtime 1.7.10)"
TROVE="$(findjar "$CACHE" org.jetbrains.intellij.deps trove4j 1.0.20200330)"
ANN="$(findjar "$CACHE" org.jetbrains annotations 13.0)"
JSON="$(findjar "$CACHE" org.json json 20180813)"
BCPROV="$(findjar "$BC_CACHE" org.bouncycastle bcprov-jdk18on 1.78.1)"
BCTLS="$(findjar "$BC_CACHE" org.bouncycastle bctls-jdk18on 1.78.1)"
BCUTIL="$(findjar "$BC_CACHE" org.bouncycastle bcutil-jdk18on 1.78.1)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT HUP INT TERM
# default: the sources of this checkout; pass another source directory to compare versions
SRC="${1:-$HERE/../../app/src/main/java/io/github/doc_clemens/ambihue}"
test -f "$SRC/SyncService.kt"
CP="$STD:$JSON:$BCPROV:$BCTLS:$BCUTIL"
"$JAVA" -Xmx512m -cp "$KCOMP:$STD:$REFLECT:$SCRIPT:$TROVE:$ANN" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -nowarn \
  -no-stdlib -no-reflect -classpath "$CP" -d "$TMP/tests.jar" \
  "$HERE"/*.kt "$SRC/SyncService.kt" "$SRC/Hue.kt" "$SRC/JointSpace.kt" "$SRC/Mapper.kt" "$SRC/Prefs.kt" "$SRC/Gradient.kt" "$SRC/TvInfo.kt"
"$JAVA" -Xmx256m -cp "$TMP/tests.jar:$CP" io.github.doc_clemens.ambihue.SyncIntegrationKt
