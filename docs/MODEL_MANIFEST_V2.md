# Model manifest v2

The Android app downloads model weights from the configured Hugging Face repository or mirror. The inventory that selects those weights is published separately at `models/manifest-v2.json`.

The app fetches the manifest from an immutable Git commit URL (`2ef619ec38fe96398bcf37a5b423a4bb54b3d269`) and pins its exact bytes with `EXPECTED_MANIFEST_SHA256`. Future inventory changes require a new explicit manifest revision and matching app update; an installed APK cannot silently follow a moving default branch.

## Inventory provenance

Schema v2 was generated from `AbrahamPJ/facefusion-mobile-models` revision `bf745b3de393a947270a109c10d4d7dfaadbfe26`. The source manifest SHA-256 is `58bb02590be77a7f1ba6776674bf9e7c3d2d4d2a90441d44fea9a22138d757d9`, which matches the manifest digest already pinned in the preceding app implementation. The current moving upstream `manifest.json` is intentionally not used as the source for this conversion.

The v2 source block records the upstream repository, immutable revision and source digest. Model weight downloads also use this exact immutable revision (for both the Hugging Face and configured mirror hosts), rather than the moving `main` branch. This keeps the byte lengths and per-file SHA-256 values in the inventory tied to the files fetched by the app. The old upstream manifest remains untouched so previously released APKs keep their existing endpoint and format.

## Backend contract

Each entry in `variants` has both `backend` and `tier`:

- `qnn`: one of the app's supported QNN arch tiers (`v81s97`, `v81`, `v79`, `v73`, `v68`).
- `ncnn`: the single `ncnn` model set.

The app probes the active backend and its native tier chain while holding `PipeGuard`. It releases that guard before making the manifest network request. The downloader selects only a matching `(backend, tier)` pair; a QNN request cannot consume NCNN files and an NCNN request cannot consume a QNN tier.

Every file entry carries its repository-relative path, byte length and SHA-256. Paths are constrained to safe relative paths, local basenames must be unique within a variant, and each individual weight is verified again after transfer. Unknown schema versions, backend names, tier combinations and duplicate variants fail closed.

The legacy variant-level `bytes` summaries were not carried forward: those summaries do not equal the sum of every optional file in each older QNN entry. Individual file lengths remain authoritative for download verification and progress.

## Updating the inventory

Do not edit only the manifest. Review the exact weight revision and licences, regenerate the schema-v2 document, verify each weight digest and path, publish it in a new immutable repository commit, update both `MODEL_MANIFEST_REVISION` / `MODEL_MANIFEST_URL` and the pinned manifest digest in the app, add parser tests for any new backend/tier, and ship the app with those pins. Do not reinterpret an existing tier as another backend. A new backend or model-family contract requires an explicit app change.
