# Potara Upgrade Execution Log

**Updated:** 2026-12-08  
**Working branch:** \`main\`  
**Starting revision for this slice:** \`3ce9f492de6537381c30270b5c5f1843bd591127\`

This log records implementation and verification evidence for [the upgrade blueprint](UPGRADE_BLUEPRINT.md). It distinguishes compile/package checks from actual face inference.

## Completed in this slice

### Native graph ownership and repeat initialization

The pipeline owns ten independently opened graph handles: detector, FAN, FAN685, ArcFace, swapper, lip sync, enhancer, and the three LivePortrait graphs. They are now released by \`Pipeline::Impl::~Impl()\`.

This is intentionally an ownership fix, not just an expanded outer destructor. \`Pipeline::init()\` replaces \`p_\` with \`p_.reset(new Impl())\`; ownership in \`Impl\` means that the previous ten graph handles are released both when the whole pipeline is destroyed and when the same \`Pipeline\` object is initialized again. The outer \`Pipeline\` destructor is defaulted, avoiding a second release path.

Regression coverage in \`work/android/tests/test_pipeline_lifecycle.py\` checks that all ten handles are released from the \`Impl\` owner and that \`init()\` replaces the old owner. A separate destructor loop is not maintained.

### Regression suite maintenance

Two older branding assertions were stale relative to the current application resources. The current \`versionCode\` is 120, and the manifest points to adaptive mipmap launcher icons whose foreground references \`@drawable/ic_potara_mark\`. The tests now assert that real resource chain rather than an obsolete direct drawable manifest reference. No app branding behavior was changed.

## Verification evidence

| Check | Result | Scope / limitation |
|---|---|---|
| Lifecycle Python regression | 2/2 passed | Static source contract for ten graph handles and re-init owner |
| Full Python source regression suite | 69/69 passed | \`python3 -m unittest discover -s work/android/tests -p 'test_*.py' -v\` |
| Kotlin/JUnit/Robolectric | 18/18 passed | \`:app:testDebugUnitTest -x qnnStage --no-daemon\`; 18 cases in Gradle XML |
| Host C++ syntax check | Passed | \`c++ -std=c++17 -fsyntax-only .../ffpipe.cpp\`; this is syntax validation, not an Android ABI build |
| Android ARM64 CPU-only Debug APK | \`BUILD SUCCESSFUL\` | Pinned NCNN \`e8a008917ed6e477b14abf48ccb3a95fe6a778f6\`, \`NCNN_OPENMP=ON\`, \`NCNN_VULKAN=OFF\`, \`FF_QNN=OFF\`, \`FF_NCNN=ON\` |
| APK SHA-256 | \`1fa252d4641d29e34b55ea1efeddd8267fd16a82a86447d5c05bbaa56177374b\` | \`potara-face-fission-0.9.42-debug.apk\` |
| Packaged native dependencies | Verified | \`libffnative.so\` is arm64-v8a; no QNN or Vulkan shared library dependencies in the APK |
| Android 15 Pixel 9 emulator install/launch | Passed | App process remained alive after install and launch |
| Forced ncnn CPU self-test | JNI/backend init reached | Reported \`backend: ncnn (forced)\`, Vulkan unavailable, CPU pin; model open then failed because the emulator had no \`yoloface_8n_b1.ncnn.param\` file installed |

The forced self-test deliberately did not download models or upload/process user images. It verifies that the APK can enter the JNI native path and select/init the CPU NCNN backend; it does **not** verify graph inference or output quality.

## Existing mechanisms found during audit

The native pipeline already has cumulative per-stage timing counters, \`Pipeline::resetStats()\`, JNI \`NativePipe.stageMillis()\`, and run logging in the video/live paths. Avoid adding a duplicate timer set. The remaining diagnostics work in UPG-004 is to consolidate backend/model/load/error state into a useful snapshot and make repeatable benchmark capture easier.

The hosted BFS path also already releases the local native pipeline before upload, with Python source regression coverage. What remains is physical-device measurement of memory overlap/survivability during the complete workflow.

## Still open

1. **UPG-001 / UPG-005 — Real-device baseline:** no realme C71 is attached to this build host. Measure repeated PSS/RSS high-water, model-load time, stage latency, thermal state, and process survival on the actual 6 GB target with the core model files installed.
2. **UPG-002 — Broader lifecycle audit:** the concrete repeated-init / ten-handle ownership defect is fixed. Continue auditing preview, video, live, API and hosted transitions for retained buffers, concurrent access and cleanup ordering; do not claim the whole lifecycle audit complete yet.
3. **UPG-003 — Hosted/local transition:** existing release-before-upload code and regression pass. Still validate actual memory drop and hosted-to-local behavior on the target phone.
4. **UPG-004 — Diagnostics:** stage counters already exist. Add a unified, privacy-safe runtime snapshot and benchmark report without logging images, embeddings or secrets.
5. **UPG-006/007/008 — Model experiments:** PFLD, SCRFD and UltraFace remain experimental candidates only. Do not replace FAN/YOLOFace before five-point/68-point geometry, model weights, licences, quality and resource use are validated.
6. **QNN validation:** this CPU-only build does not include QNN. A QNN/HTP build still requires the proprietary QAIRT SDK and a Qualcomm device.

## Next implementation order

Continue with the full native lifecycle map and diagnostic snapshot, then capture the target-device low-memory baseline. Keep the existing model chain as the reference until measured results justify a candidate-model experiment.
