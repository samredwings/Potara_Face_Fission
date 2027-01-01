# APK versioning policy

Potara Face Fission APKs use **Semantic Versioning** in the order
`MAJOR.MINOR.PATCH`. The version shown in the app and bug reports is the
authoritative app version; the Android `versionCode` is a separate, strictly
increasing installation/build identifier.

## Increment rules

| Change type | Version increment | Example |
|---|---:|---|
| Small fix | `+0.0.1` | `0.10.0 → 0.10.1` |
| Medium fix or feature | `+0.1.0` | `0.9.60 → 0.10.0` |
| Major change | `+1.0.0` | `0.10.0 → 1.0.0` |

When the minor component increases, reset PATCH to `0`. When the major
component increases, reset MINOR and PATCH to `0`. Do not carry the old
lower-order components forward. Therefore a medium change after `0.9.60`
becomes `0.10.0`, not `0.10.60`.

## Android build identity

- Increment `versionCode` by **exactly one** for each new APK build identity.
  Never reuse a code, even when the semantic version is a prerelease or the APK
  uses a separate developer package ID.
- Increment `versionName` by exactly one permitted SemVer tier for each new
  APK build identity. Do not change only the code, and do not ship changed code
  under the previous version name.
- Keep the same version identity when retrying the same GitHub Actions run;
  a retry is the same build, not a new build identity.
- Developer/debug suffixes such as `-dev-mic-debug` identify the build variant.
  They do not replace or alter the three numeric SemVer components.
- The CI workflow compares the current Gradle version identity with the parent
  commit. It rejects a build unless the versionCode increases by one and the
  SemVer core advances by exactly one patch, minor, or major step.
- Record each APK handoff in `docs/CHANGELOG.md`, including the semantic
  version, versionCode, package ID and relevant fixes.

## Current identity

Current namespace/application ID: `com.potara.facefission`. Debug IDs append `.debug`;
the parallel developer debug package is `com.potara.facefission.dev.debug`.
This is a new Android application identity relative to historical `com.facefusion.mobile`
builds, so in-place upgrade and private-data migration are not supported.

Current committed identity on `main`:

- Version: `0.10.3`, versionCode `142`
- Developer debug versionName: `0.10.3-dev-mic-debug`
- Developer package ID: `com.potara.facefission.dev.debug`
- Exact source commit: `7261d5f88066da3c7ac258144cbd9d75b0642f79`
- Android CPU/JVM, NCNN CPU APK, and NCNN Vulkan APK workflows passed on this commit; see [testing strategy](TESTING_STRATEGY.md) for run IDs, artifact checksums, package identity and handset-acceptance status.

Earlier January 1 audit APKs remain historical: `0.9.60-dev-mic-debug`, versionCode `138`,
package `com.facefusion.mobile.dev.debug`.
