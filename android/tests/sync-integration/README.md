# Synchronization regression fixture

The fixture compiles the **actual** production Kotlin SyncService, JointSpace,
Hue (including its DTLS client), Mapper, Prefs, Gradient, and diagnostics
classes on the JVM. Android framework classes and WebConfig are stubbed; all
HTTPS URLs are intercepted by a synthetic Philips/Hue response handler that
**rejects non-loopback hosts**. It does not open a real HTTPS connection, use
real credentials, request hardware pairing, or call a real Hue bridge. The
actual Bouncy Castle DTLS PSK client sends HueStream packets to a synthetic
DTLS server bound **only to 127.0.0.1:2100**. The test aborts if that port is
occupied; it never replaces another service.

Run with Java 17 and local dependencies as described in [the JVM test
instructions](../README.md). In addition, the Bouncy Castle 1.78.1 Maven
artifacts bcprov-jdk18on, bctls-jdk18on, bcutil-jdk18on must be available
under BC_TEST_CACHE (defaults to the same Gradle modules cache).

```sh
export JAVA_HOME=/path/to/jdk17
export KOTLIN_TEST_CACHE=/path/to/gradle/caches/modules-2/files-2.1
export BC_TEST_CACHE=/path/to/gradle/caches/modules-2/files-2.1
android/tests/sync-integration/run-local.sh
```

Coverage:
- Synthetic Hue pairing and actual JointSpace pairing/request and Digest
  authentication flow; preferences persist in a test context.
- Default With Ambilight mode starts using a non-black processed signal
  if the TV cannot report on/off state.
- Actual CLIP start request and real DTLS handshake, HueStream V2 header,
  channel count, and nonblack RGB packet reception by the synthetic bridge.
- Valid black stays in the existing stream while activation is unknown;
  explicit OFF stops it and restores only the selected lamp.
- With AUTO, repeated processed-zero/measured-nonzero disagreement detects
  the TV compatibility issue; explicit Processed sends black instead.
  HTTP source failures age out and restore the owned session.
- Explicit OFF never claims a bridge; foreign active area is neither
  claimed nor stopped.
- CLIP success-code-with-error is rejected, and an HTTPS TLS exception
  is propagated without false success.

## Reproducing the regression

The published alpha.3 code (source commit
78e757f0fd123e31feafd962d14debb70a8cd336, latest docs-only revision
0c9e3bc0ebd980ae853027a2ba34a50449da5ced) can be compiled with the
same test fixture in a separate worktree:

```sh
git worktree add --detach /tmp/ambihue-alpha3 78e757f0fd123e31feafd962d14debb70a8cd336
export SYNC_TEST_SOURCE_DIR=/tmp/ambihue-alpha3/android/app/src/main/java/io/github/doc_clemens/ambihue
android/tests/sync-integration/run-local.sh
# Expected failure: status=WAITING, actions=[]; a valid processed colour
# signal cannot start if the TV does not expose an on/off state.
SYNC_TEST_CASE=source android/tests/sync-integration/run-local.sh
# Expected failure: status=SYNCING, but received HueStream packets remain black.
unset SYNC_TEST_SOURCE_DIR SYNC_TEST_CASE
android/tests/sync-integration/run-local.sh
# Expected success: all integration scenarios pass.
```

The corrected source has independently passed the diagnostics/frame-source
fixtures too. These are software compatibility checks, not physical TV/Hue
results. WebView/Android install, real firmware structures, physical lamp
output and actual network interruptions still need Android emulator/device
validation. TLS rejection is simulated by an exception, not a real HTTPS
server/certificate handshake; the local DTLS PSK handshake is real.
