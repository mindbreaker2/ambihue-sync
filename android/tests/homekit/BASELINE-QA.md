# Historical 0.8.3-homekit baseline: local golden test

Source: commit 15c60472984a7bffeaf8a1b6d835804c12e3b205, exported by git archive into this isolated staging directory. The old worktree and APK were not modified or deployed. Compiled exact historical Kotlin and Java source using Android SDK 34 and original Netty 4.1.118.Final. This verifies compiled source, not a byte-identical rebuild of the published historical APK.

| Check | Result |
| --- | --- |
| Android debug Kotlin/Java compilation | PASS |
| Production HomeKitIdentity persists identity/credentials across synthetic restart, controller administration/public-key storage/remove | PASS |
| HAP anonymous GET /accessories returns intentional 404 | PASS |
| HAP real SRP pair setup (aiohomekit 4.0.1) | PASS |
| Actual encrypted pair verify | PASS |
| Authenticated ON and readback on synthetic switch | PASS |
| Server restart, same in-memory persisted HomeKit identity | PASS |
| Reconnect without re-pairing, authenticated OFF and readback | PASS |
| Child process ended; no permanent listener | PASS |

Protocol fixture uses compiled historical HAP library and actual historical HomeKitIdentity; the switch is synthetic and mDNS intentionally stubbed out. Server bound only 127.0.0.1 with an OS-assigned ephemeral port, no LAN discovery or actual Philips/Hue/Apple device access. Test-only pairing details remain in temporary private files and memory, deleted after test. Existing test venv was reused. No actual user credentials were opened or copied.

Evidence: compile.log, identity.log, loopback.log. Repeat from this stage with the locally provided Android SDK/Gradle setup, then `android/tests/homekit/run-local.sh` and `HAP_TEST_PYTHON=/tmp/ambihue-hap-test-venv/bin/python android/tests/homekit/run-loopback.sh`.

Scope exclusions: not a test of original Android service boot/off behavior, foreground/background permissions, real TV Ambilight endpoints, network discovery, DTLS Hue streaming, or Apple Home on iPhone. The old web API remains intentionally unauthenticated in the historical baseline; this is **not** a desired behavior for future test assertions. Future releases should keep secure web auth, patched dependencies and test these protocol invariants before asking the user to install on the parents' TV.
