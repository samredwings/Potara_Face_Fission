# Signed release procedure

A manual GitHub Actions workflow is provided at `.github/workflows/signed-cpu-release.yml`. It builds the stable `com.potara.facefission` ARM64 NCNN CPU release, signs it with a repository-controlled Android upload key, verifies alignment and APK signature, records the certificate and APK SHA-256, and uploads the signed artifact. It does not publish a GitHub Release or Play Store listing.

The package identity has changed from `com.facefusion.mobile`. Android treats the new package as a separate application; private model files, preferences and jobs are not transferred automatically. Keep the legacy installation until the new package's model inventory and exported user data have been verified.

## Required setup

1. Create or select the long-term Android signing key. Keep an offline, encrypted backup. Losing this key can permanently prevent updates to installations signed with it.
2. In GitHub, configure the following secrets in the `production-release` environment (preferred) or repository secrets:
   - `ANDROID_KEYSTORE_BASE64`: Base64 encoding of the `.jks` file.
   - `ANDROID_KEYSTORE_PASSWORD`: keystore password.
   - `ANDROID_KEY_ALIAS`: key alias.
   - `ANDROID_KEY_PASSWORD`: key password.
3. Configure required reviewers on the GitHub `production-release` environment if release approval is desired.
4. Complete the separate licence/redistribution review. The workflow has a required `confirm_distribution_rights` dispatch input, defaulting to false. Do not set it to true until the intended distribution and every included dependency have been cleared.

The workflow writes the keystore and `keystore.properties` only into its ephemeral runner workspace. Both paths are gitignored; neither is included in the uploaded artifact.

## Run it

Open **Actions → Signed CPU Release (manual) → Run workflow** on `main`. Confirm distribution rights only after the legal review is complete. A missing or invalid signing secret fails before compilation. A successful run uploads the signed APK, certificate verification output, package identity, build configuration and APK checksum as a 30-day artifact.

This workflow intentionally uses `-PcpuOnly=true`: it builds the NCNN CPU runtime appropriate to the Unisoc-based realme C71 (RMX5303) target. It does not validate or package Qualcomm QNN/HTP. The separate QNN hardware/backend gate remains open. The workflow is manual and does not release automatically.

## Local equivalent

Place the private keystore and a `keystore.properties` file under `work/android/` (both gitignored), then stage an NCNN CPU build and run:

```sh
cd work/android
./gradlew :app:assembleRelease -PcpuOnly=true --no-daemon
```

Verify the APK with Android Build Tools `apksigner verify --verbose --print-certs` and record its SHA-256 before distribution. Never commit the keystore, keystore properties, passwords, model weights or user media.
