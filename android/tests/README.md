# Tests (no TV, Hue Bridge or iPhone needed)

- `gradle testDebugUnitTest` (in `android/`): HomeKit supervision and the real HAP/mDNS server on loopback.
- `tests/homekit/run-loopback.sh`: real encrypted Apple Home pairing, switching and reconnect after a restart.
  Needs a debug build and `HAP_TEST_PYTHON` pointing to a venv with `aiohomekit==4.0.1`.
- `tests/sync/run-local.sh [source dir]`: real sync worker against a simulated TV and Hue Bridge (real DTLS on
  127.0.0.1:2100), including a dropped bridge session and a TV that stops answering. Run
  `python3 tests/bootstrap/prepare.py --cache DIR` first and set `KOTLIN_TEST_CACHE` and `BC_TEST_CACHE` to DIR.
