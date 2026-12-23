# Local checks

These tests use synthetic fixtures only. They do not contact a physical TV or Hue bridge.

- `cd android/tests/ui && npm ci && node config-ui.cjs` (Node 18+, jsdom; mocked API and synthetic focus rectangles, not Android/WebView instrumentation).
- `android/tests/positions/run-local.sh` (pure JVM mapping and preference checks against Android/Hue stubs).
- `android/tests/lifecycle/run-local.sh` (pure JVM checks of the extracted production frame parser, ownership predicate and freshness logic; no DTLS session).

For the JVM fixture scripts set `JAVA_HOME` to JDK 17 and, if needed, `KOTLIN_TEST_CACHE` to a Gradle Maven artifact cache (`modules-2/files-2.1`) containing:

- org.jetbrains.kotlin: kotlin-stdlib, kotlin-compiler-embeddable, kotlin-reflect, kotlin-script-runtime 1.7.10
- org.jetbrains.intellij.deps:trove4j:1.0.20200330
- org.jetbrains:annotations:13.0
- org.json:json:20180813

The actual Android app is separately compiled with its own configured Kotlin/AGP versions.

These checks do not prove physical Hue synchronization, pairing, Android TV remote/keyboard events or Android boot behavior.
