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
python3 - "$SRC" "$TMP/ProductionPolicy.kt" <<'PYTHON'
import pathlib, sys
src = pathlib.Path(sys.argv[1])
hue = (src / "Hue.kt").read_text()
tv = (src / "JointSpace.kt").read_text()
sync = (src / "SyncService.kt").read_text()
out = "package io.github.doc_clemens.ambihue\nimport org.json.*\ntypealias Zone = Pair<String, Int>\nclass Hue {\n" + hue[hue.index("    data class Resp"):hue.index("    fun streamState")] + "}\n" + tv[tv.index("internal fun parseLayer"):] + sync[sync.index("internal data class ColourFrame"):]
pathlib.Path(sys.argv[2]).write_text(out)
PYTHON
"$JAVA" -Xmx384m -cp "$KCOMP:$STD:$REFLECT:$SCRIPT:$TROVE:$ANN" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler \
  -no-stdlib -no-reflect -classpath "$STD:$JSON" -d "$TMP/tests.jar" \
  "$TMP/ProductionPolicy.kt" "$HERE/LifecycleChecks.kt"
"$JAVA" -Xmx128m -cp "$TMP/tests.jar:$STD:$JSON" io.github.doc_clemens.ambihue.LifecycleChecksKt
