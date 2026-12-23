# Real Android TV emulator gate

This is a test-only companion to the pure-JVM, DOM and mock-hardware suites.
Copy `android/tests/runtime/` and `.github/workflows/runtime-test.yml` to an isolated
review branch `qa/ambihue-runtime-regression`. Its exact branch-push trigger
allows a first isolated run without merging to main. It does not modify app
sources or publish a release.

The hosted workflow uses Android SDK's official emulator and API 34 Android TV
x86_64 image, with mandatory Linux KVM. No Mac emulator installation is necessary.
SDK image availability and KVM are checked by the workflow itself; failure is a
failed gate, never a successful skip. The image identifier must be verified by
the first CI run (if absent choose an actual supported TV image explicitly and
adapt the tested API; never substitute a phone image silently). References:
https://developer.android.com/studio/run/managing-avds
https://developer.android.com/studio/run/emulator-commandline
https://developer.android.com/studio/run/emulator-acceleration

Builds both release code (disposable debug signature, no production key) and debug APKs.
Runs native launcher and D-pad center -> SettingsActivity -> actual authenticated
WebView/accessibility tree -> remote Back; requires the socket on port 8100
and rejects unauthenticated/incorrect-token reads or writes. Both APKs must
survive force-stop/relaunch, closing and reopening the actual socket. Debug
only: fetches its own synthetic disposable token via run-as; changes mode,
brightness and smoothing; verifies mutation, preferences flushed, persisted values
and token after restarting, idle when off. Release API auth covers negative cases
only; no release app-data read, no production signing, no upload, no logs/prefs/token
artifacts. The test refuses physical devices and existing installations.

If an emulator exists already (dedicated, API 34 Android TV, clean app state):

    python3 android/tests/runtime/smoke.py --serial emulator-5556 --variant release --apk android/app/build/outputs/apk/release/app-release.apk
    python3 android/tests/runtime/smoke.py --serial emulator-5556 --variant debug --apk android/app/build/outputs/apk/debug/app-debug.apk

No pairing/discovery calls, no HomeKit/iCloud/physical Hue/TV data. Do **not**
call this a sync test: no actual Entertainment stream, TV TLS/Digest pairing,
mDNS advertising, HomeKit controller or physical event timing is proven.
A separate mock-hardware integration suite should assert TV frames -> actual
Hue packets, all lifecycle transitions, retries, and HomeKit controller protocol
where implemented; the device acceptance test must still verify the real
Philips TV, actual Hue bridge and Home app.

Current status: host Python compilation/logic mock and YAML parsing only.
Hosted emulator boot and the real Android runtime test still require a green CI
run; no emulator or large downloads on Mac. If the branch changes APK package
ID or the app's local HTTP port/endpoint schema, review test contract against
the new implementation instead of bypassing failures.
