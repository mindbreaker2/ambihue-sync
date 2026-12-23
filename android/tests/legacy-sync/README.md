# AmbiHue 0.8.3-homekit historical golden synchronization fixture

Baseline under test: exact recovered source revision
**15c60472984a7bffeaf8a1b6d835804c12e3b205**. This harness is deliberately
outside the recovered checkout. It compiles actual production SyncService,
Hue (including its HueStream DTLS PSK implementation), JointSpace, Mapper,
Prefs, Gradient and TvInfo. Android framework classes, WebConfig and
HomeKitControl are stubs. The latter is not a HomeKit integration test and
does not start mDNS/HAP.

All HTTPS requests are intercepted in the JVM with synthetic responses and
synthetic credentials; the URL handler rejects non-loopback hosts.
The **real** Bouncy Castle DTLS PSK server binds only 127.0.0.1:2100 and
receives actual HueStream v2 packets from the real production client.
If port 2100 is occupied the fixture aborts without replacing any service.
No physical Hue/TV, LAN device, discovery service or production install is
used. No actual TLS HTTPS server or Android installation is exercised;
the fixture tests actual client request paths, Digest retry, pairing flow,
controller logic, colour map, DTLS handshakes and packet data.

## Run

Java 17, Kotlin 1.7.10 compiler, org.json 20180813, BouncyCastle 1.78.1.
Use the separate pinned CI bootstrap for the same ten verified dependencies
or set KOTLIN_TEST_CACHE and BC_TEST_CACHE to equivalent modules-2/files-2.1
roots.

```sh
export JAVA_HOME=/path/to/jdk17
export KOTLIN_TEST_CACHE=/path/to/verified-fixture-cache
export BC_TEST_CACHE="$KOTLIN_TEST_CACHE"
./run-local.sh /path/to/legacy-worktree/android/app/src/main/java/io/github/doc_clemens/ambihue
```

The default golden run includes intentional observations of the historical
implementation's weaknesses. The same positive compatibility cases may
be used in later development with `LEGACY_TEST_MODE=compat ./run-local.sh
/path/to/new-source-directory`. That mode does not require the historical
unsafe stale/unknown-black behavior or blank-style bug; it still checks actual
startup, nonblack output, measured fallback, explicit activation, mode
toggle and unpaired handling. If production interfaces change, adapt the
fixture stubs without weakening these positive invariants.

## Positive golden observations

- Existing pairing flow and persisted credentials; unpaired install does
  not claim a Hue area.
- When the real TV state API is unavailable (HTTP 404 with no body), a nonblack
  processed frame starts the legacy default With Ambilight mode.
- Actual CLIP start + real DTLS handshake + valid HueStream v2 header,
  channel ID and 16-bit RGB data.
- All-zero processed frames fall back to valid measured colour, with actual
  nonblack output. This distinguishes the working historical behavior
  from alpha3's proved all-zero regression.
- Explicit ON allows valid black frames while streaming. Explicit OFF stops
  the session and restores; With Ambilight mode does not start when OFF.
- Explicit Always overrides Ambilight state, and the historical sync toggle
  preserves the previous active mode.

## Observed weaknesses, not acceptance requirements for future releases

- A frame may be sent before the first TV data arrives (initial black).
- Truly unknown activation is inferred from nonblack processed colour:
  both layers black can stop the stream while the TV is still on.
- A readable but blank styleName is interpreted as ON rather than unknown.
- TV colour HTTP errors can become black packets while the app stays SYNCING;
  the old engine has no freshness watchdog.
- Source review: legacy HueStream requests start without proving area is
  inactive, checks HTTP 200 rather than the CLIP error envelope, and sends
  stop unconditionally; the synthetic golden tests deliberately never try
  to claim a foreign/physical stream. Session ownership is not proven.
- The historical WebConfig has an authentication bypass; HomeKit and WebConfig
  are explicitly outside this fixture. Do not expose the historical service
  publicly. Preserve working behavior while security issues are improved in
  a separate version, not by accepting the weaknesses as required behavior.

A measured loopback packet rate is not the physical lamp refresh rate, and
legacy fps counts sender loop iterations. The numeric result is a synthetic
sample, not a performance assertion for a specific television. See
results-summary.txt for the observed baseline run.
