# Reproducible JVM fixture dependencies

The JVM integration and diagnostics scripts deliberately use a fixed,
standalone Kotlin compiler and libraries rather than an Android Gradle
build. A clean hosted runner has no such Maven cache.

This bootstrap downloads only the ten exact JARs listed in artifacts.json
from the official Maven Central HTTPS repository. Each file has a pinned
byte length and SHA-256; it is checked even when present in the cache.
The SHA-1 fields record independent comparison with the official Maven
Central SHA-1 sidecars when these hashes were captured; SHA-256 is the
actual integrity check. Artifacts total about 65.14 MiB. No dependencies
are resolved transitively, no build plugins execute, no secret or signing
key is needed. The old Kotlin/JSON versions are isolated test dependencies,
not APK runtime dependencies.

From repository root, with Python 3.9+, curl, and Java 17:

```sh
export KOTLIN_TEST_CACHE="$(mktemp -d)"
export BC_TEST_CACHE="$KOTLIN_TEST_CACHE"
python3 android/tests/bootstrap/prepare.py --cache "$KOTLIN_TEST_CACHE"
android/tests/diagnostics/run-local.sh
android/tests/sync-integration/run-local.sh
```

Other fixtures using the same Kotlin/JSON jars (positions and lifecycle)
can run with the same cache. The test scripts use a Gradle-compatible
cache shape; the bootstrap writes to a dedicated directory and never
needs to inspect a preexisting Mac/Android build cache. To verify an
already populated cache without network access:

```sh
python3 android/tests/bootstrap/prepare.py --cache "$KOTLIN_TEST_CACHE" --offline
```

Example GitHub Actions step after setup-java (Temurin 17), on a hosted
Linux runner; do **not** run these loopback port tests in parallel:

```yaml
- name: Prepare pinned JVM fixture dependencies
  run: |
    cache="$RUNNER_TEMP/ambihue-fixture-deps"
    python3 android/tests/bootstrap/prepare.py --cache "$cache"
    printf 'KOTLIN_TEST_CACHE=%s\nBC_TEST_CACHE=%s\n' "$cache" "$cache" >> "$GITHUB_ENV"
- name: Verify source policies and real mock-DTLS lifecycle
  run: |
    android/tests/positions/run-local.sh
    android/tests/lifecycle/run-local.sh
    android/tests/diagnostics/run-local.sh
    android/tests/sync-integration/run-local.sh
```

If the workflow defaults to working-directory android, specify
working-directory: . on the steps or adjust relative paths.
The integration fixture intercepts HTTPS in process and binds the mock
DTLS bridge only to 127.0.0.1:2100; fail if the port is occupied. These
checks do not require a physical TV, and should not be performed against
one. No build/release publication is performed by these steps.
