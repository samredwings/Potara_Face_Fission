# Agent 1 — Part 1 Core Safety Handoff

**Repository:** https://github.com/samredwings/Potara_Face_Fission  
**Branch policy:** main only  
**Integration baseline:** 59ad44d030d5b29c9614d47d3143fd29bdef39a3  
**Scope:** integrate the Part 1 JNI exception-safety supplement delivered by Agent 1, validate source-level regressions, and record remaining evidence gaps.

## Delivered source changes integrated

- work/android/app/src/main/cpp/ffjni.cpp
  - Centralized GetArrayLength behind checkedArrayLength, checking and clearing a pending JNI exception before further JNI work.
  - Centralized byte/float/int Set*ArrayRegion writes behind checked helpers; write exceptions are cleared and recorded in the native error diagnostic.
  - Applied checked length reads to optional arrays used by tunables, face editor, PCM, YUV planes, and Live frame outputs.
  - Removed redundant unchecked BGR array-length queries after the existing exact, bounded BGR check.
  - Added a bound for the lip-reference count before the n * 512 size calculation and allocation.
- work/android/tests/test_jni_exception_guard.py
  - Retained the existing F-03/F-04 regression coverage and extended it for checked length reads, checked array writes, optional arrays, lip-reference overflow ordering, and JNI/Kotlin declaration counts (65 each).

## Verification completed in the integration workspace

| Check | Result |
|---|---|
| Python source regressions | **173/173 passed** |
| Host native buffer test | **Passed** |
| Host native exception-guard test | **Passed** |
| git diff --check | **Passed** |
| Direct GetArrayLength occurrences in ffjni.cpp | **1**, inside the checked helper |
| Direct Set*ArrayRegion occurrences in ffjni.cpp | **3**, inside the checked byte/float/int writer helpers |
| JNI exports / Kotlin external declarations | **65 / 65** |

## Build and device limitations

- The sandbox could not download the Gradle 8.13 wrapper distribution (network connection timeout).
- The sandbox did not contain the configured Android NDK 27.2.12479018 or CMake 3.22.1 installation, so it could not compile the Android ARM64 JNI target locally.
- The previous untouched main baseline had a successful GitHub Actions run: https://github.com/samredwings/Potara_Face_Fission/actions/runs/49573473563
- That baseline run is not evidence for the newly integrated JNI source. A new CI run on the Part 1 integration commit is required.
- No physical-device JNI fault injection, model inference, or target-device quality/performance validation is claimed.

## Historical audit reconciliation limitation

The repository records remediation for F-01 through F-07, F-11, F-13, F-14, F-16, F-18, F-19, F-20, F-21, F-23, F-29 and F-30 in its changelog and regression tests.

The supplied Agent 1 report lists the following IDs as deferred because their exact finding descriptions were missing: **F-08, F-09, F-10, F-12, F-15, F-17, F-22, F-24, F-25, F-26, F-27 and F-28**. A search of the current repository tree and path history did not locate POTARA_AUDIT_FINAL.md or an earlier committed Agent 1 handoff containing those descriptions. These findings remain unclassified. They must not be reported as fixed, absent or accepted.

## Agent 2 gate

**Status at authoring:** pending the new GitHub Actions result for the Part 1 integration commit.

Agent 2 may begin only after the exact commit containing this supplement passes the repository's Android CI gates. The historical finding-description gap remains a traceability limitation; it is not a reason to silently erase the deferred IDs. Part 2 must preserve the existing Image Swap, Video Swap, Live and native pipeline paths and stay within the durable Video Swap/job lifecycle and synchronized-preview scope.

## Part 1 conclusion

The delivered JNI supplement has been integrated and its Python and host-native tests pass. Android toolchain and device-level evidence remain separate. This report does **not** claim a full APK build, physical-device validation, or a final security sign-off.
