#!/bin/sh
set -eu
HERE="$(CDPATH='' cd -- "$(dirname -- "$0")" && pwd -P)"
BASE="$(CDPATH='' cd -- "$HERE/../.." && pwd -P)"
CACHE="${GRADLE_USER_HOME:-$HOME/AmbiHueBuild/gradle-cache}/caches/modules-2/files-2.1"
JAVA="${JAVA_HOME:-/Library/Java/JavaVirtualMachines/jdk-17.jdk/Contents/Home}/bin"
APP="$BASE/app/build/tmp/kotlin-classes/debug"
HAP="$BASE/app/build/intermediates/javac/debug/compileDebugJavaWithJavac/classes"
test -f "$APP/io/github/doc_clemens/ambihue/HomeKitIdentity.class"
test -f "$HAP/io/github/hapjava/server/impl/HomekitServer.class"
CP="$APP:$HAP"
for group in org.jetbrains.kotlin/kotlin-stdlib com.nimbusds net.vrallev.ecc net.i2p.crypto org.jmdns org.slf4j org.glassfish/javax.json org.bouncycastle/bcprov-jdk18on/1.78.1 org.bouncycastle/bcutil-jdk18on/1.78.1 org.bouncycastle/bctls-jdk18on/1.78.1; do
  if [ -d "$CACHE/$group" ]; then
    for jar in $(find "$CACHE/$group" -type f -name '*.jar'); do CP="$CP:$jar"; done
  fi
done
for jar in $(find "$CACHE/io.netty" -path "*/4.1.142.Final/*/*.jar" -type f); do CP="$CP:$jar"; done
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT HUP INT TERM
"$JAVA/javac" -cp "$CP" -d "$TMP" "$HERE/android/content/Context.java" "$HERE/android/content/SharedPreferences.java" "$HERE/android/util/Base64.java" "$HERE/IdentityChecks.java" "$HERE/LoopbackRoot.java" "$HERE/LoopbackFixture.java"
"${HAP_TEST_PYTHON:-python3}" "$HERE/loopback_client.py" "$TMP" "$JAVA/java" -cp "$TMP:$CP" LoopbackFixture "$TMP"
