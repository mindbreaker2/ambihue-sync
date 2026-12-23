# Historical 0.8.3-homekit APK baseline

Run only on exact QA branch `qa/homekit-083-baseline`. Hosted CI fetches the
public historical release asset `AmbiHueSync-0.8.3-homekit.apk` (5,573,885 bytes),
pins its SHA-256, installs it on a clean dedicated API 36 Android TV x86_64 emulator,
and checks the original package io.github.doc_clemens.ambihue. No source rebuild,
production-signing secrets, release, transfer to parents' TV or physical device.
The original source inspected was commit 15c60472984a7bffeaf8a1b6d835804c12e3b205.

Checks: actual installed native dashboard foreground, accessible welcome and QR
setup indication, actual configuration socket 8099 serving historical phone UI
and version/state, generated HomeKit PIN label (redacted), started vs waiting
label and TCP listener 51827 on emulator, recovery across force-stop/relaunch.
HomeKit listener verification uses device ss or local TCP connect fallback restricted
to emulator's own 10.0.2.x address. No HAP pairing or remote Apple Home calls.
No mutations of settings, no pairing, discovery, network scans, Hue calls or
HomeKit controller writes. Disposable emulator is uninstalled and shut down.
Actual HomeKit mDNS reachability, authenticated HAP session, Apple Home app,
TV frame capture, Hue Entertainment streaming and physical latency require
separate protocol/physical tests. Legacy baseline has no native SettingsActivity:
the setup UI is the QR-linked phone web page. The harness proves it is served,
not that the phone controls render or that TV quick controls work while paired.

**Known security defect:** exact baseline serves /api/state without credentials,
as verified read-only in disposable emulator; source also lacks authentication
for settings writes. This is not a security pass; never expose or port-forward
this version beyond the isolated emulator. No raw UI XML, logs, pairing code,
IP, response body or snapshots are output or uploaded; temporary XML is removed
after every read, only static test labels go to CI log.

Host tests: `cd android/tests/legacy-runtime && PYTHONDONTWRITEBYTECODE=1 python3 -m unittest -q test_smoke_host.py`.
Actual emulator run pending. CI must fail on checksum, missing KVM, unavailable
TV image, launch/setting socket failures or missing HomeKit indicator/listener.
If socket visibility or WebView/QR accessibility cannot be proven, report not
verified; never downgrade to a false green. A green run means exact historical
APK basic emulator startup/lifecycle only. No UI/UX comparison or real sync
claims. Source uses HomeKit pin and mac persisted locally; this test deliberately
does not read either value directly or test user pairing.

No new tools installed or large downloads on the Mac; official Android SDK CLI
and KVM-backed x86_64 emulator are provisioned only on hosted runner.

CI note: API 34 TV x86 image downloaded successfully but failed to register with ADB on the hosted runner; this gate uses official API 36 TV x86_64. This is a different Android OS from the original APK target 34 and is not a Philips firmware replica.
