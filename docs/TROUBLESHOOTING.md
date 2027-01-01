# Troubleshooting

## Debug/Release APK assembly fails in a clean checkout

The native CPU build requires the staged NCNN Android archive described in BUILD_INSTRUCTIONS.md. It is intentionally not committed as a large binary. QNN staging additionally requires the proprietary Qualcomm SDK; do not infer that QNN is available from a successful CPU-only build.

## Model missing or rejected

Open the in-app Model Manager and check the expected backend, manifest filename and SHA-256. A correctly named file with the wrong bytes must fail integrity verification. Model files are not supplied by this source repository. Check MODEL_MANAGEMENT.md and LICENSE_AUDIT.md before copying weights manually.

## API works on the phone but not from another device

The API binds to 127.0.0.1 by default. Use adb forward for development, or explicitly enable LAN access in Settings. LAN mode is token-authenticated for protected routes: it generates a fresh per-start token, allow-lists accepted Host authorities and requires matching POST Origin headers. Loopback/USB clients remain on the loopback/host contract and do not receive a LAN security bypass.

LAN mode still uses cleartext HTTP without TLS. The token and Origin/Host checks do not encrypt traffic or create a trust boundary against an observer on the network. Enable LAN mode only on a trusted network and stop the service when finished. Android `exported=false` does not protect the TCP socket.

## Hosted BFS reports an incompatible revision

The public Space changed from the reviewed pin. This is fail-closed behavior: no user photos are copied/uploaded after the mismatch. Review the new Space source, licence terms, /config shape and output URL host, then deliberately update the expected SHA and its regression. Do not bypass the pin or accept a new revision automatically.

## Release APK is unsigned

The generated Release artifact is the unsigned APK. No production signing key is available in this workspace. Do not distribute it as a signed production build; sign it only with the authorized project keystore in the release environment.

## Lint reports warnings

Current full lint has 0 errors and 69 warnings. Inspect the report and fix applicable issues; no blanket lint suppression is used. CI's JVM/lint command skips QNN staging because it has no proprietary SDK dependency available.
