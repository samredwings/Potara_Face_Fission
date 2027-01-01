// JNI surface for the app.
//
// The pipeline, the geometry and the QNN runner are the SAME objects the headless CLI
// links (work/native/ffswap_main.cpp), which is what makes the CLI a valid harness for
// the app: if a swap is right over adb it is right here.
//
// Colour conversion lives here rather than in Kotlin because it is per-pixel work on every
// frame -- 2.95 M pixels at 720p -- and a Kotlin loop over that is not viable.

#include <jni.h>
#include <android/bitmap.h>

#include <cmath>
#include <cstdio>    // snprintf, for stageMillis
#include <cstdlib>   // setenv/unsetenv, for setForcedBackend
#include <cstring>
#include <memory>
#include <limits>
#include <string>
#include <vector>

#include "ffjni_guard.h"
#include "ffjni_buffer.h"

#include "ffcv.h"
#include "ffpipe.h"
#include "ffnn.h"
#include "ffqnn.h"

namespace {

std::unique_ptr<ffpipe::Pipeline> g_pipe;
std::string g_err;

// Array-region reads can raise a Java exception instead of returning an error code.
// Clear it before making any further JNI call, and leave a diagnostic for lastError().
bool checkArrayRead(JNIEnv* env, const char* operation) noexcept {
  if (!env->ExceptionCheck()) return true;
  env->ExceptionClear();
  ffjni::setErrorNoThrow(g_err, operation, "JNI array read failed");
  return false;
}

bool checkedArrayLength(JNIEnv* env, jarray array, jsize* outLength,
                        const char* operation) noexcept {
  if (!array || !outLength) {
    ffjni::setErrorNoThrow(g_err, operation, "input array is null");
    return false;
  }
  const jsize actual = env->GetArrayLength(array);
  if (env->ExceptionCheck()) {
    env->ExceptionClear();
    ffjni::setErrorNoThrow(g_err, operation, "JNI array length failed");
    return false;
  }
  if (actual < 0) {
    ffjni::setErrorNoThrow(g_err, operation, "JNI returned an invalid array length");
    return false;
  }
  *outLength = actual;
  return true;
}

bool checkArrayLength(JNIEnv* env, jarray array, size_t expected,
                      const char* operation) noexcept {
  if (expected > static_cast<size_t>(std::numeric_limits<jsize>::max())) {
    ffjni::setErrorNoThrow(g_err, operation, "input frame exceeds JNI array limits");
    return false;
  }
  jsize actual = 0;
  if (!checkedArrayLength(env, array, &actual, operation)) return false;
  if (static_cast<size_t>(actual) != expected) {
    ffjni::setErrorNoThrow(g_err, operation, "input array length does not match frame dimensions");
    return false;
  }
  return true;
}

bool checkArrayWrite(JNIEnv* env, const char* operation) noexcept {
  if (!env->ExceptionCheck()) return true;
  env->ExceptionClear();
  ffjni::setErrorNoThrow(g_err, operation, "JNI array write failed");
  return false;
}

bool writeByteArray(JNIEnv* env, jbyteArray array, jsize start, jsize length,
                    const jbyte* values, const char* operation) noexcept {
  if (!array) {
    if (env->ExceptionCheck()) env->ExceptionClear();
    ffjni::setErrorNoThrow(g_err, operation, "output byte array is null");
    return false;
  }
  env->SetByteArrayRegion(array, start, length, values);
  return checkArrayWrite(env, operation);
}

bool writeFloatArray(JNIEnv* env, jfloatArray array, jsize start, jsize length,
                     const jfloat* values, const char* operation) noexcept {
  if (!array) {
    if (env->ExceptionCheck()) env->ExceptionClear();
    ffjni::setErrorNoThrow(g_err, operation, "output float array is null");
    return false;
  }
  env->SetFloatArrayRegion(array, start, length, values);
  return checkArrayWrite(env, operation);
}

bool writeIntArray(JNIEnv* env, jintArray array, jsize start, jsize length,
                   const jint* values, const char* operation) noexcept {
  if (!array) {
    if (env->ExceptionCheck()) env->ExceptionClear();
    ffjni::setErrorNoThrow(g_err, operation, "output int array is null");
    return false;
  }
  env->SetIntArrayRegion(array, start, length, values);
  return checkArrayWrite(env, operation);
}

bool checkBgrArray(JNIEnv* env, jbyteArray array, jint width, jint height,
                   const char* operation) noexcept {
  size_t pixels = 0, expected = 0;
  if (!ffjni::checkedFramePixelCount(width, height, &pixels) ||
      !ffjni::checkedBgrByteCount(width, height, &expected) ||
      expected != pixels * 3) {
    ffjni::setErrorNoThrow(g_err, operation,
                           "invalid or oversized BGR frame dimensions (64M-pixel limit)");
    return false;
  }
  return checkArrayLength(env, array, expected, operation);
}
std::string g_rejectedTier;
std::string g_rejectedWhy;
std::vector<std::string> g_skipTiers;

/**
 * The reference face's embedding, kept OUTSIDE the pipeline so it survives init.
 *
 * The same reasoning g_skipTiers is written down with, and not theoretical here: initEx
 * does `g_pipe.reset(new Pipeline())`, and runSwap inits at the start of EVERY run. Left on
 * the pipeline alone, a face the user tapped in the preview would be visibly honoured there
 * and silently forgotten by the export -- the finished video would come back with every
 * face swapped and nothing on screen to explain why.
 *
 * 512 floats, already L2-normalised. Empty means no reference.
 */
std::vector<float> g_refEmbedding;
/**
 * The lips targets' embeddings, parallel to g_refEmbedding.
 * Empty = sync every face. Survives init the same way, re-applied in order.
 * Each entry is 512 floats, already L2-normalised.
 */
std::vector<std::vector<float>> g_lipRefEmbeddings;

/**
 * Live's per-person assignment: a TAP from the UI is a REQUEST, consumed by the next
 * liveFrame against the PRE-SWAP detections, so the embedding recorded is the real
 * person's -- the frame the display shows is already swapped, and assigning from it
 * would lock the mode onto the wrong identity.
 *
 * Cross-thread by design, and safe for the same reason the pipeline's other live flags
 * are: Kotlin writes `pending` LAST, so the analyzer thread can only ever consume a
 * fully-written request, and it clears it before anything else, so a request is
 * consumed exactly once.
 */
struct AssignRequest { volatile bool pending = false; float x = 0; float y = 0;
                      int source = -1; bool keepOriginal = false; };
// `consumed` is set on EVERY consumed request (matched or not), so the caller can tell
// "still in flight" from "consumed and missed" -- the distinction a wall-clock timeout
// gets wrong when a frame is slow. `have` means it matched.
// `source` is -1 for "this person keeps their own face" -- the one value the overlay
// has to read as a choice rather than as an index, and it is why the confirmation label
// is picked on the SIGN of it rather than by looking the slot up.
struct AssignResult { volatile bool consumed = false; volatile bool have = false;
                      float box[4]{}; int source = -1; };
static AssignRequest g_assignReq;
static AssignResult g_assignResult;
// RAW -> DISPLAY scale of the live frame, written every liveFrame and read by
// takeSelectionBox (called from the shot callback, outside liveFrame, which is the one
// place that knows both sizes).
static float g_scaleX = 1.f, g_scaleY = 1.f;
// Mirror of the pipeline's assign flag, read by liveFrame to pick the analysis mode:
// assign mode forces a FRESH detection (noTrack) instead of the tracker's reconstructed
// boxes -- a tap and the per-person tracking both need the truth about where faces are,
// and the reconstructed box jumps at detector boundaries, which is exactly the jitter
// that made taps miss and associations churn.
static bool g_assignEnabled = false;

std::string jstr(JNIEnv* env, jstring s) {
  if (!s) return {};
  const char* c = env->GetStringUTFChars(s, nullptr);
  if (env->ExceptionCheck()) {
    env->ExceptionClear();
    throw std::bad_alloc();
  }
  if (!c) throw std::bad_alloc();
  struct UtfCharsRelease {
    JNIEnv* env;
    jstring value;
    const char* chars;
    ~UtfCharsRelease() { env->ReleaseStringUTFChars(value, chars); }
  } release{env, s, c};
  return std::string(c);
}

inline uint8_t clamp8(int v) { return (uint8_t)(v < 0 ? 0 : (v > 255 ? 255 : v)); }

/**
 * The per-frame tunables, clamped, into `cfg`.
 *
 * Shared by initEx and setOptions BECAUSE it is the clamping: these come from sliders, and
 * a bad pixelBoost allocates a crop of pixelBoost^2 the area and runs that many graph
 * invocations per face. Two copies of that would be one copy away from a path that trusts
 * Kotlin, and the live-update path is exactly the one that could be reached most often.
 *
 * Touches nothing derived from WHICH SWAPPER is loaded -- swapSize and the normalisation
 * belong to the model, not to the sliders.
 */
/**
 * The face editor's switch and its 14 sliders, PUSHED rather than passed, like the
 * reference face: NativePipe.init/setOptions send them on every call, and initEx re-applies
 * them to the pipeline it just built, so no path into init can leave the editor out.
 */
bool g_faceEdit = false;
float g_faceEditor[14] = {};

void applyFaceEditor(ffpipe::Config& cfg) {
  cfg.faceEdit = g_faceEdit;
  for (int i = 0; i < 14; ++i) cfg.faceEditor[i] = g_faceEditor[i];
}

bool tunables(JNIEnv* env, ffpipe::Config& cfg, jfloat weight, jfloat maskBlur,
              jintArray jPadding, jfloat detScore, jfloat lmkScore, jint pixelBoost,
              jboolean largestOnly, jboolean faceEnhance, jfloat enhanceBlend,
              jfloat lipSyncWeight, jfloat referenceDistance, const char* operation) {
  cfg.swapperWeight = std::fmin(1.f, std::fmax(0.f, weight));
  cfg.maskBlur = std::fmin(1.f, std::fmax(0.f, maskBlur));
  cfg.detectorScore = std::fmin(1.f, std::fmax(0.f, detScore));
  cfg.landmarkerScore = std::fmin(1.f, std::fmax(0.f, lmkScore));
  cfg.pixelBoost = pixelBoost < 1 ? 1 : (pixelBoost > 4 ? 4 : pixelBoost);
  cfg.swapLargestOnly = largestOnly == JNI_TRUE;
  // Asking for the enhancer is not the same as having it: hasEnhancer() decides, and the
  // stage is skipped silently when gpen_<tier>.bin was not there. A stale saved preference
  // from a build that had the model must not become a failed run.
  cfg.faceEnhance = faceEnhance == JNI_TRUE;
  cfg.faceEnhancerBlend = std::fmin(1.f, std::fmax(0.f, enhanceBlend));
  cfg.lipSyncWeight = std::fmin(1.f, std::fmax(0.f, lipSyncWeight));
  cfg.referenceDistance = std::fmin(1.f, std::fmax(0.f, referenceDistance));
  applyFaceEditor(cfg);
  if (jPadding) {
    jsize paddingLength = 0;
    if (!checkedArrayLength(env, jPadding, &paddingLength, operation)) return false;
    if (paddingLength != 4) {
      ffjni::setErrorNoThrow(g_err, operation, "mask padding must contain four values");
      return false;
    }
    jint pad[4];
    env->GetIntArrayRegion(jPadding, 0, 4, pad);
    if (!checkArrayRead(env, operation)) return false;
    for (int i = 0; i < 4; ++i)
      cfg.maskPadding[i] = pad[i] < 0 ? 0 : (pad[i] > 100 ? 100 : (int)pad[i]);
  }
  return true;
}

}  // namespace

extern "C" {

JNIEXPORT jstring JNICALL
Java_com_potara_facefission_NativePipe_lastError(JNIEnv* env, jclass) {
  return ffjni::guarded(g_err, "NativePipe.lastError", [&]() -> jstring {
  return env->NewStringUTF(g_err.c_str());

  }, [&]() -> jstring { return nullptr; });
}

JNIEXPORT jboolean JNICALL
Java_com_potara_facefission_NativePipe_initEx(JNIEnv* env, jclass, jstring jLib, jstring jSkel,
                                             jstring jModels, jstring jSwapper,
                                             jfloat weight, jfloat maskBlur,
                                             jintArray jPadding, jfloat detScore,
                                             jfloat lmkScore, jint pixelBoost,
                                             jboolean largestOnly,
                                             jboolean faceEnhance, jfloat enhanceBlend,
                                             jfloat lipSyncWeight,
                                             jfloat referenceDistance) {
  return ffjni::guarded(g_err, "NativePipe.initEx", [&]() -> jboolean {
  g_pipe.reset(new ffpipe::Pipeline());
  ffpipe::Config cfg;
  std::string swapper = jstr(env, jSwapper);
  if (swapper == "inswapper") {
    cfg.swapSize = 128; cfg.swapMean = 0.f; cfg.swapStd = 1.f;
    cfg.swapDenorm = false; cfg.swapperIsHyperswap = false;
  }
  if (!tunables(env, cfg, weight, maskBlur, jPadding, detScore, lmkScore, pixelBoost,
                largestOnly, faceEnhance, enhanceBlend, lipSyncWeight, referenceDistance,
                "NativePipe.initEx")) return JNI_FALSE;

  // PUSHED, not passed. There are four paths into init -- preview, runSwap, self-test and
  // API -- and a per-call-site argument can be omitted by a future caller. Keep the rejected
  // tier list centralized so a device does not repeatedly reload a tier it already failed.
  cfg.skipVariants = g_skipTiers;

  bool ok = g_pipe->init(jstr(env, jLib), jstr(env, jSkel), jstr(env, jModels), swapper, cfg);
  // Read BEFORE the reset, and on the success path too. A tier can be rejected and the
  // next one work -- that device still wants the rejection remembered, or it pays the
  // failed load again on every launch for the life of the install.
  g_rejectedTier = g_pipe->rejectedVariant();
  g_rejectedWhy = g_pipe->rejectedReason();
  if (!ok) {
    g_err = g_pipe->error();
    g_pipe.reset();
    return JNI_FALSE;
  }
  // Re-apply the reference face to the pipeline that just replaced the one holding it.
  // See g_refEmbedding: without this the selection survives only until the next run.
  if (g_refEmbedding.size() == 512)
    g_pipe->setReferenceEmbedding(g_refEmbedding.data());
  // Same for the lips targets: taps in the preview must survive the export run.
  for (const auto& e : g_lipRefEmbeddings) {
    if (e.size() == 512) g_pipe->addLipReferenceEmbedding(e.data());
  }
  return JNI_TRUE;

  }, [&]() -> jboolean { return JNI_FALSE; });
}

/**
 * Change the per-frame tunables WITHOUT reloading anything.
 *
 * Returns false only when nothing is loaded, which is not an error -- the caller then does
 * a normal init and these values go in through it.
 *
 * ⚠ The SWAPPER is not a parameter here, deliberately. It selects a different model file
 * and different input geometry, so it is the one option that still costs a reload; leaving
 * it out means this entry point cannot be used to ask for one by accident.
 */
JNIEXPORT jboolean JNICALL
Java_com_potara_facefission_NativePipe_setOptionsEx(JNIEnv* env, jclass,
                                                   jfloat weight, jfloat maskBlur,
                                                   jintArray jPadding, jfloat detScore,
                                                   jfloat lmkScore, jint pixelBoost,
                                                   jboolean largestOnly,
                                                   jboolean faceEnhance,
                                                   jfloat enhanceBlend,
                                                   jfloat lipSyncWeight,
                                                   jfloat referenceDistance) {
  return ffjni::guarded(g_err, "NativePipe.setOptionsEx", [&]() -> jboolean {
  if (!g_pipe) return JNI_FALSE;
  ffpipe::Config cfg;
  if (!tunables(env, cfg, weight, maskBlur, jPadding, detScore, lmkScore, pixelBoost,
                largestOnly, faceEnhance, enhanceBlend, lipSyncWeight, referenceDistance,
                "NativePipe.setOptionsEx")) return JNI_FALSE;
  g_pipe->updateConfig(cfg);
  return JNI_TRUE;

  }, [&]() -> jboolean { return JNI_FALSE; });
}

/**
 * The face editor: on/off and face_editor's 14 sliders, each clamped to [-1, 1]. Stored
 * here and applied to the live pipeline if there is one; initEx applies the stored copy, so
 * the order of this and init does not matter. A wrong-length array switches the editor off
 * rather than reading past it.
 */
JNIEXPORT void JNICALL
Java_com_potara_facefission_NativePipe_setFaceEditor(JNIEnv* env, jclass, jboolean enabled,
                                                    jfloatArray jSliders) {
  ffjni::guardedVoid(g_err, "NativePipe.setFaceEditor", [&]() {
  g_faceEdit = false;
  if (enabled == JNI_TRUE && jSliders) {
    jsize sliderLength = 0;
    if (checkedArrayLength(env, jSliders, &sliderLength, "NativePipe.setFaceEditor")) {
      if (sliderLength == 14) {
        env->GetFloatArrayRegion(jSliders, 0, 14, g_faceEditor);
        if (checkArrayRead(env, "NativePipe.setFaceEditor")) {
          for (float& v : g_faceEditor) v = std::isfinite(v) ? std::fmin(1.f, std::fmax(-1.f, v)) : 0.f;
          g_faceEdit = true;
        }
      } else {
        ffjni::setErrorNoThrow(g_err, "NativePipe.setFaceEditor", "face editor requires fourteen slider values");
      }
    }
  }
  if (g_pipe) {
    ffpipe::Config cfg = g_pipe->config();
    applyFaceEditor(cfg);
    g_pipe->updateConfig(cfg);
  }

  });
}

// Whether the face editor's set loaded AND executed at init (Pipeline::hasFaceEditor).
JNIEXPORT jboolean JNICALL
Java_com_potara_facefission_NativePipe_hasFaceEditor(JNIEnv*, jclass) {
  return ffjni::guarded(g_err, "NativePipe.hasFaceEditor", [&]() -> jboolean {
  return (g_pipe && g_pipe->hasFaceEditor()) ? JNI_TRUE : JNI_FALSE;

  }, [&]() -> jboolean { return JNI_FALSE; });
}

// Why it did not, or "" -- "not installed", a missing MLP file, or a graph this HTP refused.
JNIEXPORT jstring JNICALL
Java_com_potara_facefission_NativePipe_faceEditorError(JNIEnv* env, jclass) {
  return ffjni::guarded(g_err, "NativePipe.faceEditorError", [&]() -> jstring {
  return env->NewStringUTF(g_pipe ? g_pipe->faceEditorError().c_str() : "");

  }, [&]() -> jstring { return nullptr; });
}

// The tier that loaded and would not execute, or "". Survives the failed init that
// produced it, which is the only reason it is a global here rather than read off g_pipe.
JNIEXPORT jstring JNICALL
Java_com_potara_facefission_NativePipe_rejectedTier(JNIEnv* env, jclass) {
  return ffjni::guarded(g_err, "NativePipe.rejectedTier", [&]() -> jstring {
  return env->NewStringUTF(g_rejectedTier.c_str());

  }, [&]() -> jstring { return nullptr; });
}

// Why that tier was refused, or "". The same lifetime as g_rejectedTier.
JNIEXPORT jstring JNICALL
Java_com_potara_facefission_NativePipe_rejectedReason(JNIEnv* env, jclass) {
  return ffjni::guarded(g_err, "NativePipe.rejectedReason", [&]() -> jstring {
  return env->NewStringUTF(g_rejectedWhy.c_str());

  }, [&]() -> jstring { return nullptr; });
}

// Frames between real face detections; 0 disables tracking. Set ONLY around a sequential
// video run -- the preview path shares analyse() and its consecutive calls are unrelated
// seeked frames. A no-op without a pipeline rather than an error, because VideoSwapper
// clears the period in its cleanup, which can run after release() on a cancelled job.
JNIEXPORT void JNICALL
Java_com_potara_facefission_NativePipe_setTrackPeriod(JNIEnv*, jclass, jint frames) {
  ffjni::guardedVoid(g_err, "NativePipe.setTrackPeriod", [&]() {
  if (g_pipe) g_pipe->setTrackPeriod((int)frames);

  });
}

// ---- Live per-person assignment ------------------------------------------
//
// requestFaceAssignment stores a tap for the analyzer thread; the next liveFrame consumes
// it (see liveFrame) and takeAssignmentResult hands the chosen face's box back for the
// overlay. Coordinates are DISPLAY bitmap space both ways: Kotlin undoes the pane's crop
// and mirror (only the UI knows the lens and the layout), and liveFrame maps the point
// onto the RAW sensor detections -- the one scale only it knows -- then maps the chosen
// box back to display space.

JNIEXPORT void JNICALL
Java_com_potara_facefission_NativePipe_requestFaceAssignment(JNIEnv*, jclass,
                                                            jfloat x, jfloat y, jint source,
                                                            jboolean keepOriginal) {
  ffjni::guardedVoid(g_err, "NativePipe.requestFaceAssignment", [&]() {
  g_assignReq.x = (float)x; g_assignReq.y = (float)y; g_assignReq.source = (int)source;
  g_assignReq.keepOriginal = keepOriginal == JNI_TRUE;
  g_assignReq.pending = true;    // LAST: the consumer reads a fully-written request only

  });
}

// One SELECTED live person, re-brushed without another tap -- the counterpart of
// setActiveSource for the choice that is not a slot.
JNIEXPORT void JNICALL
Java_com_potara_facefission_NativePipe_setSelectedFaceKeepOriginal(JNIEnv*, jclass,
                                                                  jboolean keep) {
  ffjni::guardedVoid(g_err, "NativePipe.setSelectedFaceKeepOriginal", [&]() {
  if (g_pipe) g_pipe->setSelectedFaceKeepOriginal(keep == JNI_TRUE);

  });
}

// ---- Swap-screen per-person assignment -----------------------------------
//
// The still-frame counterpart of the live tap. No tracker is involved: a preview frame
// and an output frame are not a sequence, so what is stored is the person's IDENTITY and
// the returned embedding is that identity handed back to Kotlin -- which needs it because
// pressing Swap builds a fresh pipeline and everything below would otherwise be gone.
//
// Returns 512 floats on success, an EMPTY array on any failure (lastError says which).
JNIEXPORT jfloatArray JNICALL
Java_com_potara_facefission_NativePipe_assignFaceAt(JNIEnv* env, jclass,
                                                   jbyteArray jBgr, jint w, jint h,
                                                   jfloat x, jfloat y, jint source,
                                                   jboolean keepOriginal) {
  return ffjni::guarded(g_err, "NativePipe.assignFaceAt", [&]() -> jfloatArray {
  if (!g_pipe) { g_err = "pipeline not initialised"; return env->NewFloatArray(0); }
  if (!checkBgrArray(env, jBgr, w, h, "NativePipe.assignFaceAt")) return env->NewFloatArray(0);
  ffcv::Image img(w, h, 3);
  env->GetByteArrayRegion(jBgr, 0, (jsize)img.data.size(), (jbyte*)img.data.data());
  if (!checkArrayRead(env, "NativePipe.assignFaceAt")) return env->NewFloatArray(0);
  float embedding[512] = {0};
  if (!g_pipe->setFaceSourceAt(img, x, y, (int)source, keepOriginal == JNI_TRUE,
                               nullptr, embedding)) {
    g_err = g_pipe->error();
    return env->NewFloatArray(0);
  }
  jfloatArray out = env->NewFloatArray(512);
  if (!writeFloatArray(env, out, 0, 512, embedding, "NativePipe.assignFaceAt")) return nullptr;
  return out;

  }, [&]() -> jfloatArray { return env->NewFloatArray(0); });
}

// Put one remembered identity back on a pipeline that was just built.
JNIEXPORT jboolean JNICALL
Java_com_potara_facefission_NativePipe_restoreFaceAssignment(JNIEnv* env, jclass,
                                                            jfloatArray jEmbedding,
                                                            jint source,
                                                            jboolean keepOriginal) {
  return ffjni::guarded(g_err, "NativePipe.restoreFaceAssignment", [&]() -> jboolean {
  if (!g_pipe) { g_err = "pipeline not initialised"; return JNI_FALSE; }
  if (!checkArrayLength(env, jEmbedding, 512, "NativePipe.restoreFaceAssignment")) {
    g_err = "restoreFaceAssignment: embedding is not 512 floats";
    return JNI_FALSE;
  }
  float embedding[512] = {0};
  env->GetFloatArrayRegion(jEmbedding, 0, 512, embedding);
  if (!checkArrayRead(env, "NativePipe.restoreFaceAssignment")) return JNI_FALSE;
  if (!g_pipe->restoreFaceAssignment(embedding, (int)source,
                                     keepOriginal == JNI_TRUE)) {
    g_err = g_pipe->error();
    return JNI_FALSE;
  }
  return JNI_TRUE;

  }, [&]() -> jboolean { return JNI_FALSE; });
}

// The result of the last CONSUMED request, exactly once: FIVE floats (x0, y0, x1, y1,
// source index -- the box in DISPLAY bitmap coordinates, so the overlay can draw it
// as-is), ONE float [-1] for "consumed but the tap was on no face", or an EMPTY array
// for "nothing consumed since the last read" (a slow frame can keep a request in flight
// well past any wall-clock timeout, so Kotlin never guesses between those two).
JNIEXPORT jfloatArray JNICALL
Java_com_potara_facefission_NativePipe_takeAssignmentResult(JNIEnv* env, jclass) {
  return ffjni::guarded(g_err, "NativePipe.takeAssignmentResult", [&]() -> jfloatArray {
  if (!g_assignResult.consumed) return env->NewFloatArray(0);
  g_assignResult.consumed = false;
  if (!g_assignResult.have) {
    jfloatArray miss = env->NewFloatArray(1);
    float m = -1.0f;
    if (!writeFloatArray(env, miss, 0, 1, &m, "NativePipe.takeAssignmentResult")) return nullptr;
    return miss;
  }
  g_assignResult.have = false;
  jfloatArray out = env->NewFloatArray(5);
  float five[5] = {g_assignResult.box[0], g_assignResult.box[1],
                   g_assignResult.box[2], g_assignResult.box[3],
                   (float)g_assignResult.source};
  if (!writeFloatArray(env, out, 0, 5, five, "NativePipe.takeAssignmentResult")) return nullptr;
  return out;

  }, [&]() -> jfloatArray { return env->NewFloatArray(0); });
}

// The mode switch. OFF is the default behaviour -- every face uses the active slot --
// exactly what the user asked for when they turn the feature off.
JNIEXPORT void JNICALL
Java_com_potara_facefission_NativePipe_setFaceAssignEnabled(JNIEnv*, jclass, jboolean enabled) {
  ffjni::guardedVoid(g_err, "NativePipe.setFaceAssignEnabled", [&]() {
  g_assignEnabled = enabled == JNI_TRUE;
  if (g_pipe) g_pipe->setFaceAssignEnabled(g_assignEnabled);

  });
}

JNIEXPORT void JNICALL
Java_com_potara_facefission_NativePipe_setFaceAssignUnassignedSkip(JNIEnv*, jclass, jboolean skip) {
  ffjni::guardedVoid(g_err, "NativePipe.setFaceAssignUnassignedSkip", [&]() {
  if (g_pipe) g_pipe->setFaceAssignUnassignedSkip(skip == JNI_TRUE);

  });
}

// The SELECTED person (assign mode): the last one tapped, who follows the source chip
// until an empty tap deselects them. FIVE floats -- x0, y0, x1, y1 and the person's
// CURRENT source -- in DISPLAY bitmap coordinates, so the UI can draw a persistent
// highlight that follows them (moved here from RAW by the scale liveFrame recorded);
// EMPTY when nobody is selected. A pure query: it does not consume anything.
JNIEXPORT jfloatArray JNICALL
Java_com_potara_facefission_NativePipe_takeSelectionBox(JNIEnv* env, jclass) {
  return ffjni::guarded(g_err, "NativePipe.takeSelectionBox", [&]() -> jfloatArray {
  if (!g_pipe) return env->NewFloatArray(0);
  float raw[4]; int source = -1;
  if (!g_pipe->selectedFaceBox(raw, &source)) return env->NewFloatArray(0);
  jfloatArray out = env->NewFloatArray(5);
  float five[5] = {raw[0] * g_scaleX, raw[1] * g_scaleY,
                   raw[2] * g_scaleX, raw[3] * g_scaleY, (float)source};
  if (!writeFloatArray(env, out, 0, 5, five, "NativePipe.takeSelectionBox")) return nullptr;
  return out;

  }, [&]() -> jfloatArray { return env->NewFloatArray(0); });
}

JNIEXPORT void JNICALL
Java_com_potara_facefission_NativePipe_clearFaceSourceAssignments(JNIEnv*, jclass) {
  ffjni::guardedVoid(g_err, "NativePipe.clearFaceSourceAssignments", [&]() {
  if (g_pipe) g_pipe->clearFaceSourceAssignments();

  });
}

// Comma-separated, because a JNI array of strings costs three more calls and this list is
// at most three short tokens long. Applied to every subsequent init; "" clears it.
JNIEXPORT void JNICALL
Java_com_potara_facefission_NativePipe_setSkipTiers(JNIEnv* env, jclass, jstring jTiers) {
  ffjni::guardedVoid(g_err, "NativePipe.setSkipTiers", [&]() {
  g_skipTiers.clear();
  std::string s = jstr(env, jTiers);
  size_t start = 0;
  while (start < s.size()) {
    size_t comma = s.find(',', start);
    size_t end = comma == std::string::npos ? s.size() : comma;
    std::string one = s.substr(start, end - start);
    if (!one.empty()) g_skipTiers.push_back(one);
    if (comma == std::string::npos) break;
    start = comma + 1;
  }

  });
}

JNIEXPORT void JNICALL
Java_com_potara_facefission_NativePipe_release(JNIEnv*, jclass) {
  ffjni::guardedVoid(g_err, "NativePipe.release", [&]() {
    g_pipe.reset();

  });
}

// Legacy JNI compatibility endpoint. Pipeline::checkContent now returns ALLOW with score
// zero and does not load or execute a content-classification model. Retained so existing
// Kotlin call sites do not need a simultaneous interface migration.
JNIEXPORT jfloat JNICALL
Java_com_potara_facefission_NativePipe_contentScore(JNIEnv* env, jclass, jbyteArray jBgr,
                                                   jint w, jint h) {
  return ffjni::guarded(g_err, "NativePipe.contentScore", [&]() -> jfloat {
  if (!g_pipe) { g_err = "pipeline not initialised"; return NAN; }
  if (!checkBgrArray(env, jBgr, w, h, "NativePipe.contentScore")) return NAN;
  ffcv::Image img(w, h, 3);
  env->GetByteArrayRegion(jBgr, 0, (jsize)img.data.size(), (jbyte*)img.data.data());
  if (!checkArrayRead(env, "NativePipe.contentScore")) return NAN;
  ffpipe::ContentVerdict v = g_pipe->checkContent(img);
  if (!v.ok) { g_err = g_pipe->error(); return NAN; }
  return v.score;

  }, [&]() -> jfloat { return NAN; });
}

// Which faces are in this frame, as boxes -- five floats each: x0, y0, x1, y1, score.
//
// A flat float[] rather than an object array: five numbers per face crossing JNI once beats
// constructing N Java objects, and the caller draws rectangles from it directly.
//
// ⚠ DETECTOR ONLY. It does not run the landmarker or the recogniser, so nothing here is an
// identity -- that is deliberate. Drawing rectangles needs no embedding, and computing one
// per face on every preview would pay 3.55 ms/face for a picture. The day a face PICKER
// needs identities (roadmap 12b), it asks for them explicitly rather than getting them as
// a side effect of asking what is on screen.
//
// Returns an empty array when there is no pipeline or the frame is the wrong size, never
// null: a UI overlay that has to null-check is a UI overlay that will crash once.
JNIEXPORT jfloatArray JNICALL
Java_com_potara_facefission_NativePipe_detectFaces(JNIEnv* env, jclass, jbyteArray jBgr,
                                                  jint w, jint h) {
  return ffjni::guarded(g_err, "NativePipe.detectFaces", [&]() -> jfloatArray {
  g_err.clear();
  if (!g_pipe) { g_err = "pipeline not initialised"; return env->NewFloatArray(0); }
  if (!checkBgrArray(env, jBgr, w, h, "NativePipe.detectFaces")) return env->NewFloatArray(0);
  ffcv::Image img(w, h, 3);
  env->GetByteArrayRegion(jBgr, 0, (jsize)img.data.size(), (jbyte*)img.data.data());
  if (!checkArrayRead(env, "NativePipe.detectFaces")) return env->NewFloatArray(0);
  std::vector<ffpipe::Face> faces = g_pipe->analyse(img, /*boxesOnly=*/true);
  if (!g_pipe->error().empty()) {
    g_err = g_pipe->error();
    return env->NewFloatArray(0);
  }

  std::vector<float> flat;
  flat.reserve(faces.size() * 5);
  for (const auto& f : faces) {
    flat.push_back(f.box[0]); flat.push_back(f.box[1]);
    flat.push_back(f.box[2]); flat.push_back(f.box[3]);
    flat.push_back(f.detScore);
  }
  jfloatArray out = env->NewFloatArray((jsize)flat.size());
  if (out && !flat.empty())
    if (!writeFloatArray(env, out, 0, (jsize)flat.size(), flat.data(), "NativePipe.detectFaces")) return env->NewFloatArray(0);
  return out;

  }, [&]() -> jfloatArray { return env->NewFloatArray(0); });
}

// One full analysis for a frozen assignment snapshot. Rows are box[4], detector score,
// and the normalized 512-float identity. Kotlin matches rows to its detector-only people
// list by IoU, then reuses those identities for every assignment tap on this snapshot.
JNIEXPORT jfloatArray JNICALL
Java_com_potara_facefission_NativePipe_analyseFaceIdentities(JNIEnv* env, jclass,
                                                            jbyteArray jBgr,
                                                            jint w, jint h) {
  return ffjni::guarded(g_err, "NativePipe.analyseFaceIdentities", [&]() -> jfloatArray {
  g_err.clear();
  if (!g_pipe) { g_err = "pipeline not initialised"; return env->NewFloatArray(0); }
  if (!checkBgrArray(env, jBgr, w, h, "NativePipe.analyseFaceIdentities"))
    return env->NewFloatArray(0);
  ffcv::Image img(w, h, 3);
  env->GetByteArrayRegion(jBgr, 0, (jsize)img.data.size(), (jbyte*)img.data.data());
  if (!checkArrayRead(env, "NativePipe.analyseFaceIdentities")) return env->NewFloatArray(0);
  const std::vector<ffpipe::Face> faces = g_pipe->analyse(img, /*boxesOnly=*/false,
                                                          /*noTrack=*/true);
  if (!g_pipe->error().empty()) {
    g_err = g_pipe->error();
    return env->NewFloatArray(0);
  }
  constexpr jsize kRow = 517;
  if (faces.size() > static_cast<size_t>(std::numeric_limits<jsize>::max() / kRow)) {
    g_err = "too many faces in assignment snapshot";
    return env->NewFloatArray(0);
  }
  std::vector<float> flat;
  flat.reserve(faces.size() * kRow);
  for (const auto& face : faces) {
    for (float value : face.box) flat.push_back(value);
    flat.push_back(face.detScore);
    for (float value : face.embeddingNorm) flat.push_back(value);
  }
  jfloatArray out = env->NewFloatArray(static_cast<jsize>(flat.size()));
  if (!out) return nullptr;
  if (!flat.empty() && !writeFloatArray(env, out, 0, static_cast<jsize>(flat.size()),
                                        flat.data(), "NativePipe.analyseFaceIdentities"))
    return env->NewFloatArray(0);
  return out;
  }, [&]() -> jfloatArray { return env->NewFloatArray(0); });
}

// Point at a face and swap only that one -- upstream's face_selector_mode = reference.
//
// Returns the chosen face's box as four floats, or an EMPTY array when the point was not
// inside any detected face. The box comes back so the UI can show which face it took: a
// selector that silently picks the wrong neighbour and a selector that picked nothing look
// identical from outside, and they need different reactions from the user.
//
// ⚠ Runs the FULL analyse, embeddings included -- unlike detectFaces, which deliberately
// does not. Identity is the entire point here, and it is paid once per tap rather than per
// frame.
JNIEXPORT jfloatArray JNICALL
Java_com_potara_facefission_NativePipe_setReferenceFaceAt(JNIEnv* env, jclass,
                                                         jbyteArray jBgr, jint w, jint h,
                                                         jfloat x, jfloat y) {
  return ffjni::guarded(g_err, "NativePipe.setReferenceFaceAt", [&]() -> jfloatArray {
  if (!g_pipe) { g_err = "pipeline not initialised"; return env->NewFloatArray(0); }
  if (!checkBgrArray(env, jBgr, w, h, "NativePipe.setReferenceFaceAt")) return env->NewFloatArray(0);
  ffcv::Image img(w, h, 3);
  env->GetByteArrayRegion(jBgr, 0, (jsize)img.data.size(), (jbyte*)img.data.data());
  if (!checkArrayRead(env, "NativePipe.setReferenceFaceAt")) return env->NewFloatArray(0);
  float box[4] = {0, 0, 0, 0};
  if (!g_pipe->setReferenceFaceAt(img, x, y, box)) {
    g_err = g_pipe->error();
    return env->NewFloatArray(0);
  }
  // Keep it where an init cannot destroy it.
  g_refEmbedding.assign(512, 0.f);
  if (!g_pipe->referenceEmbedding(g_refEmbedding.data())) g_refEmbedding.clear();

  jfloatArray out = env->NewFloatArray(4);
  if (!writeFloatArray(env, out, 0, 4, box, "NativePipe.setReferenceFaceAt")) return nullptr;
  return out;

  }, [&]() -> jfloatArray { return env->NewFloatArray(0); });
}

JNIEXPORT void JNICALL
Java_com_potara_facefission_NativePipe_clearReferenceFace(JNIEnv*, jclass) {
  ffjni::guardedVoid(g_err, "NativePipe.clearReferenceFace", [&]() {
  // BOTH copies. Clearing only the pipeline's would let the next init put it straight back.
  g_refEmbedding.clear();
  if (g_pipe) g_pipe->clearReferenceFace();

  });
}

JNIEXPORT jboolean JNICALL
Java_com_potara_facefission_NativePipe_hasReferenceFace(JNIEnv*, jclass) {
  return ffjni::guarded(g_err, "NativePipe.hasReferenceFace", [&]() -> jboolean {
  // The KEPT copy, not the pipeline's: this is asked while no pipeline is loaded (a target
  // change releases it), and answering "no" then would drop a selection that is still set.
  return (!g_refEmbedding.empty() || (g_pipe && g_pipe->hasReferenceFace()))
             ? JNI_TRUE : JNI_FALSE;

  }, [&]() -> jboolean { return JNI_FALSE; });
}

// Lips targets: who gets the lip sync, as a list. Tapping faces adds them,
// tapping one again removes it. Empty = sync every face.
JNIEXPORT jfloatArray JNICALL
Java_com_potara_facefission_NativePipe_addLipReferenceFaceAt(JNIEnv* env, jclass,
                                                            jbyteArray jBgr, jint w, jint h,
                                                            jfloat x, jfloat y) {
  return ffjni::guarded(g_err, "NativePipe.addLipReferenceFaceAt", [&]() -> jfloatArray {
  if (!g_pipe) { g_err = "pipeline not initialised"; return env->NewFloatArray(0); }
  if (!checkBgrArray(env, jBgr, w, h, "NativePipe.addLipReferenceFaceAt")) return env->NewFloatArray(0);
  ffcv::Image img(w, h, 3);
  env->GetByteArrayRegion(jBgr, 0, (jsize)img.data.size(), (jbyte*)img.data.data());
  if (!checkArrayRead(env, "NativePipe.addLipReferenceFaceAt")) return env->NewFloatArray(0);
  float box[4] = {0, 0, 0, 0};
  int index = -1;
  if (!g_pipe->addLipReferenceFaceAt(img, x, y, box, &index)) {
    g_err = g_pipe->error();
    return env->NewFloatArray(0);
  }
  // Mirror the native list so init can re-apply it in order. Rebuilt whole
  // rather than patched: tap, remove and restore interleave across pipelines,
  // and an index patched against the wrong generation would silently shift
  // every later removal.
  g_lipRefEmbeddings.clear();
  {
    const int n = g_pipe->lipReferenceCount();
    float embedding[512] = {0};
    for (int i = 0; i < n; ++i) {
      if (g_pipe->lipReferenceEmbedding(i, embedding))
        g_lipRefEmbeddings.emplace_back(embedding, embedding + 512);
    }
  }
  // FIVE floats: the box plus the index in the list. A same-person tap returns
  // the existing index, so the caller toggles it off instead of doubling.
  jfloatArray out = env->NewFloatArray(5);
  float five[5] = {box[0], box[1], box[2], box[3], (float)index};
  if (!writeFloatArray(env, out, 0, 5, five, "NativePipe.addLipReferenceFaceAt")) return nullptr;
  return out;

  }, [&]() -> jfloatArray { return env->NewFloatArray(0); });
}

JNIEXPORT jboolean JNICALL
Java_com_potara_facefission_NativePipe_removeLipReferenceAt(JNIEnv*, jclass, jint index) {
  return ffjni::guarded(g_err, "NativePipe.removeLipReferenceAt", [&]() -> jboolean {
  if (!g_pipe) { g_err = "pipeline not initialised"; return JNI_FALSE; }
  if (!g_pipe->removeLipReferenceAt((int)index)) {
    g_err = g_pipe->error();
    return JNI_FALSE;
  }
  // Rebuilt whole, as in add: index generations must never drift apart.
  g_lipRefEmbeddings.clear();
  {
    const int n = g_pipe->lipReferenceCount();
    float embedding[512] = {0};
    for (int i = 0; i < n; ++i) {
      if (g_pipe->lipReferenceEmbedding(i, embedding))
        g_lipRefEmbeddings.emplace_back(embedding, embedding + 512);
    }
  }
  return JNI_TRUE;

  }, [&]() -> jboolean { return JNI_FALSE; });
}

JNIEXPORT void JNICALL
Java_com_potara_facefission_NativePipe_clearLipReferenceFace(JNIEnv*, jclass) {
  ffjni::guardedVoid(g_err, "NativePipe.clearLipReferenceFace", [&]() {
  g_lipRefEmbeddings.clear();
  if (g_pipe) g_pipe->clearLipReferenceFace();

  });
}

JNIEXPORT jboolean JNICALL
Java_com_potara_facefission_NativePipe_hasLipReferenceFace(JNIEnv*, jclass) {
  return ffjni::guarded(g_err, "NativePipe.hasLipReferenceFace", [&]() -> jboolean {
  return (!g_lipRefEmbeddings.empty() || (g_pipe && g_pipe->hasLipReferenceFace()))
             ? JNI_TRUE : JNI_FALSE;

  }, [&]() -> jboolean { return JNI_FALSE; });
}

// The lips identity for Kotlin to keep across inits -- the same pattern as
// restoreFaceAssignment: the caller holds 512 floats per person and hands them
// back after every fresh init, so the export does not depend on JNI-global timing.
JNIEXPORT jfloatArray JNICALL
Java_com_potara_facefission_NativePipe_lipReferenceEmbedding(JNIEnv* env, jclass,
                                                            jint index) {
  return ffjni::guarded(g_err, "NativePipe.lipReferenceEmbedding", [&]() -> jfloatArray {
  if (!g_pipe) { g_err = "pipeline not initialised"; return env->NewFloatArray(0); }
  float embedding[512] = {0};
  if (!g_pipe->lipReferenceEmbedding((int)index, embedding)) {
    g_err = g_pipe->error();
    return env->NewFloatArray(0);
  }
  jfloatArray out = env->NewFloatArray(512);
  if (!writeFloatArray(env, out, 0, 512, embedding, "NativePipe.lipReferenceEmbedding")) return nullptr;
  return out;

  }, [&]() -> jfloatArray { return env->NewFloatArray(0); });
}

/**
 * Replace the whole lips list from Kotlin-held identities, exactly.
 *
 * Called after every init the app owns (preview warm, export, batch): the
 * caller is the truth and the pipeline ends up holding exactly its entries in
 * order -- no drift from re-applies, no doubles from restores. The JNI-global
 * mirror is deliberately untouched (tap-time mirroring owns it).
 */
JNIEXPORT jboolean JNICALL
Java_com_potara_facefission_NativePipe_setLipReferences(JNIEnv* env, jclass,
                                                       jfloatArray jFlat, jint n) {
  return ffjni::guarded(g_err, "NativePipe.setLipReferences", [&]() -> jboolean {
  if (!g_pipe) { g_err = "pipeline not initialised"; return JNI_FALSE; }
  if (n < 0 || n > std::numeric_limits<jsize>::max() / 512) {
    g_err = "setLipReferences: invalid reference count";
    return JNI_FALSE;
  }
  if (n == 0) {
    g_pipe->clearLipReferenceFace();
    return JNI_TRUE;
  }
  const size_t expectedFloats = static_cast<size_t>(n) * 512;
  if (!checkArrayLength(env, jFlat, expectedFloats, "NativePipe.setLipReferences")) {
    g_err = "setLipReferences: buffer is not n*512 floats";
    return JNI_FALSE;
  }
  std::vector<float> flat(expectedFloats);
  env->GetFloatArrayRegion(jFlat, 0, static_cast<jsize>(expectedFloats), (jfloat*)flat.data());
  if (!checkArrayRead(env, "NativePipe.setLipReferences")) return JNI_FALSE;
  g_pipe->clearLipReferenceFace();
  for (int i = 0; i < n; ++i)
    g_pipe->addLipReferenceEmbedding(flat.data() + (size_t)i * 512);
  return JNI_TRUE;

  }, [&]() -> jboolean { return JNI_FALSE; });
}

JNIEXPORT jboolean JNICALL
Java_com_potara_facefission_NativePipe_contentGateIsQuantised(JNIEnv*, jclass) {
  return ffjni::guarded(g_err, "NativePipe.contentGateIsQuantised", [&]() -> jboolean {
  return (g_pipe && g_pipe->contentGateIsQuantised()) ? JNI_TRUE : JNI_FALSE;

  }, [&]() -> jboolean { return JNI_FALSE; });
}

// Whether gpen_<tier>.bin was present at init. Drives whether the switch is OFFERED, so it
// is only meaningful after a successful init -- before that it is false, which is the safe
// direction: the UI hides a control rather than showing one that cannot work.
JNIEXPORT jboolean JNICALL
Java_com_potara_facefission_NativePipe_hasEnhancer(JNIEnv*, jclass) {
  return ffjni::guarded(g_err, "NativePipe.hasEnhancer", [&]() -> jboolean {
  return (g_pipe && g_pipe->hasEnhancer()) ? JNI_TRUE : JNI_FALSE;

  }, [&]() -> jboolean { return JNI_FALSE; });
}

// Which context-binary tier this chip needs. Callable BEFORE any model exists, which is
// the point: the app has to know which files it is looking for before it can complain
// that they are missing.
JNIEXPORT jstring JNICALL
Java_com_potara_facefission_NativePipe_probeTier(JNIEnv* env, jclass, jstring jLib,
                                                jstring jSkel) {
  return ffjni::guarded(g_err, "NativePipe.probeTier", [&]() -> jstring {
  std::string lib = jstr(env, jLib);
  if (!ffqnn::init(lib + "/libQnnHtp.so", lib + "/libQnnSystem.so", jstr(env, jSkel))) {
    g_err = ffqnn::lastError();
    // Not an exception: pickTier's own fallback is the right answer when the backend
    // cannot come up, and the caller still gets a usable suffix.
    return env->NewStringUTF(ffqnn::pickTier(ffqnn::DeviceInfo{}).c_str());
  }
  return env->NewStringUTF(ffqnn::pickTier(ffqnn::deviceInfo()).c_str());

  }, [&]() -> jstring { return nullptr; });
}

// Every tier this chip can load, best first, comma-joined: "v81,v73,v68".
//
// The DOWNLOADER needs this, not just probeTier. pickTier names the tier the hardware
// deserves, which the hosted manifest may not carry yet -- asking for a tier that is not
// published is an error, and on a brand-new arch it would be the error every user of that
// chip hits. Handing Kotlin the whole chain keeps the rule in one place: C++ decides what
// is loadable, the downloader decides what is available.
JNIEXPORT jstring JNICALL
Java_com_potara_facefission_NativePipe_probeTierChain(JNIEnv* env, jclass, jstring jLib,
                                                     jstring jSkel) {
  return ffjni::guarded(g_err, "NativePipe.probeTierChain", [&]() -> jstring {
  std::string lib = jstr(env, jLib);
  // Ask the SEAM first, because on a non-Qualcomm part the answer is not an arch tier at
  // all -- it is "ncnn", one variant, and the downloader must fetch a completely different
  // model set. Going straight to ffqnn here is what would hand a Mali phone a chain of
  // Hexagon context binaries it can never load: ffqnn::init fails, `d` stays unmeasured,
  // and tierChain's fallback confidently answers "v68".
  ffnn::InitSpec spec;
  spec.libDir = lib;
  spec.skelDir = jstr(env, jSkel);
  spec.modelDir = lib;   // unused by init
  if (ffnn::init(ffnn::Backend::Auto, spec) && ffnn::active() == ffnn::Backend::Ncnn) {
    std::string out;
    for (const std::string& v : ffnn::variantChain(ffnn::Backend::Ncnn)) {
      if (!out.empty()) out += ",";
      out += v;
    }
    return env->NewStringUTF(out.c_str());
  }
  // QNN, including the case where the backend did not come up at all. Deliberately NOT
  // routed through the seam: ffqnn::tierChain has its own fallback for an unmeasured
  // device, and that fallback is the right answer here -- a transient QNN init failure on
  // a Hexagon part must still produce a loadable chain, not an empty one.
  ffqnn::DeviceInfo d{};
  if (!ffqnn::init(lib + "/libQnnHtp.so", lib + "/libQnnSystem.so", jstr(env, jSkel)))
    g_err = ffqnn::lastError();   // leave d unmeasured; the chain's own fallback applies
  else
    d = ffqnn::deviceInfo();
  std::string out;
  for (const std::string& t : ffqnn::tierChain(d)) {
    if (!out.empty()) out += ",";
    out += t;
  }
  return env->NewStringUTF(out.c_str());

  }, [&]() -> jstring { return nullptr; });
}

// "yes" | "no" | "unknown".  A String rather than a tri-state enum because "unknown" has
// to be impossible to confuse with "no" at the call site -- a boolean here would make the
// control's whole purpose unrepresentable.
JNIEXPORT jstring JNICALL
Java_com_potara_facefission_NativePipe_probeFp16(JNIEnv* env, jclass, jstring jLib,
                                                jstring jSkel, jstring jCanaryDir) {
  return ffjni::guarded(g_err, "NativePipe.probeFp16", [&]() -> jstring {
  std::string lib = jstr(env, jLib);
  if (!ffqnn::init(lib + "/libQnnHtp.so", lib + "/libQnnSystem.so", jstr(env, jSkel))) {
    g_err = ffqnn::lastError();
    return env->NewStringUTF("unknown");
  }
  switch (ffqnn::fp16Canary(jstr(env, jCanaryDir))) {
    case ffqnn::Fp16::Yes: return env->NewStringUTF("yes");
    case ffqnn::Fp16::No:  return env->NewStringUTF("no");
    default:
      g_err = ffqnn::lastError();
      return env->NewStringUTF("unknown");
  }

  }, [&]() -> jstring { return nullptr; });
}

// What the HTP actually reports, as `key=value;` pairs.
//
// A string rather than a struct because there is no cheap way to hand a struct across JNI
// and this is read once, for a settings screen. `ok=0` means the probe FAILED and every
// other field is meaningless -- it does not mean the chip is old, which is the same
// distinction pickTier and the fp16 canary both have to make.
JNIEXPORT jstring JNICALL
Java_com_potara_facefission_NativePipe_probeDeviceInfo(JNIEnv* env, jclass, jstring jLib,
                                                       jstring jSkel) {
  return ffjni::guarded(g_err, "NativePipe.probeDeviceInfo", [&]() -> jstring {
  std::string lib = jstr(env, jLib);
  // The RUNTIME first, and OUTSIDE the ok=0 early returns below. `ok` describes the HTP
  // probe, and on a part with no Hexagon that probe is *supposed* to fail -- reporting only
  // "ok=0" there would leave the settings panel unable to say what the device is actually
  // running, which is the one thing a non-Qualcomm user needs it to say.
  std::string pre;
  {
    ffnn::InitSpec spec;
    spec.libDir = lib;
    spec.skelDir = jstr(env, jSkel);
    spec.modelDir = lib;
    if (ffnn::init(ffnn::Backend::Auto, spec)) {
      const bool ncnn = ffnn::active() == ffnn::Backend::Ncnn;
      pre = std::string(";backend=") + (ncnn ? "ncnn" : "qnn");
      if (ncnn) pre += ffnn::deviceInfo(ffnn::Backend::Ncnn).gpu ? ";gpu=1" : ";gpu=0";
    } else {
      pre = ";backend=none";
    }
  }
  if (!ffqnn::init(lib + "/libQnnHtp.so", lib + "/libQnnSystem.so", jstr(env, jSkel))) {
    g_err = ffqnn::lastError();
    return env->NewStringUTF(("ok=0" + pre).c_str());
  }
  ffqnn::DeviceInfo d = ffqnn::deviceInfo();
  if (!d.ok) {
    g_err = ffqnn::lastError();
    return env->NewStringUTF(("ok=0" + pre).c_str());
  }
  std::string s = "ok=1" + pre;
  s += ";arch=" + std::to_string(d.arch);
  s += ";vtcm=" + std::to_string((unsigned long long)d.vtcmMb);
  s += ";soc=" + std::to_string((unsigned long)d.socModel);
  s += ";signedPd=" + std::to_string(d.signedPd ? 1 : 0);
  s += ";dlbc=" + std::to_string(d.dlbc ? 1 : 0);
  s += ";tier=" + ffqnn::pickTier(d);
  return env->NewStringUTF(s.c_str());

  }, [&]() -> jstring { return nullptr; });
}

// Was the ncnn backend LINKED into this build?
//
// Not "is there a GPU" and not "which backend is active": whether the code exists at all.
// FF_NCNN is off unless work/android/ncnn/ was staged, so a build can ship with no second
// runtime -- and a settings control that offers to switch to a backend that is not in the
// binary is a control that silently does nothing.
JNIEXPORT jboolean JNICALL
Java_com_potara_facefission_NativePipe_hasNcnnBackend(JNIEnv*, jclass) {
  return ffjni::guarded(g_err, "NativePipe.hasNcnnBackend", [&]() -> jboolean {
#ifdef FFNN_HAVE_NCNN
  return JNI_TRUE;
#else
  return JNI_FALSE;
#endif

  }, [&]() -> jboolean { return JNI_FALSE; });
}

JNIEXPORT jboolean JNICALL
Java_com_potara_facefission_NativePipe_hasNcnnVulkanBackend(JNIEnv*, jclass) {
  return ffjni::guarded(g_err, "NativePipe.hasNcnnVulkanBackend", [&]() -> jboolean {
#ifdef FFNN_NCNN_HAVE_VULKAN
  return JNI_TRUE;
#else
  return JNI_FALSE;
#endif

  }, [&]() -> jboolean { return JNI_FALSE; });
}

// Force a backend for the rest of the process, or "" to go back to Auto.
//
// The non-Qualcomm path is otherwise UNTESTABLE on any bench that has a Hexagon: Auto tries
// QNN first and QNN wins, so ncnn could only ever be exercised on a phone this project does
// not own. `ffnn::init(Auto)` already honours FFBACKEND for the headless CLI, where the
// environment is the shell's; an Android app has no environment to set from outside, so it
// sets its own. One mechanism, and the CLI's is the one already documented.
//
// ⚠ The CALLER must release the pipeline BEFORE calling this. Handles are tagged with the
// backend that opened them (ffnn.cpp), so a stale handle is freed correctly either way --
// but a pipeline half-built on the other runtime is still not a thing to keep.
JNIEXPORT void JNICALL
Java_com_potara_facefission_NativePipe_setForcedBackend(JNIEnv* env, jclass, jstring jName) {
  ffjni::guardedVoid(g_err, "NativePipe.setForcedBackend", [&]() {
  std::string name = jstr(env, jName);
  if (name.empty()) unsetenv("FFBACKEND");
  else setenv("FFBACKEND", name.c_str(), 1);

  });
}

// Whether the ncnn backend may use the GPU: "auto", "gpu" or "cpu".
//
// "auto" is the shipping default and makes the backend check its own Vulkan against its own
// CPU before placing anything on it (ffnn_ncnn.cpp, verifyGpu). The two overrides exist
// because that check is a heuristic running on hardware nobody here owns: "cpu" is the
// answer for a device that passes the check and still produces nonsense, "gpu" for one that
// fails it and is fine.
//
// ⚠ The CALLER must release the pipeline first, for the same reason setForcedBackend says
// so: models already open keep the unit they were opened on.
JNIEXPORT void JNICALL
Java_com_potara_facefission_NativePipe_setNcnnGpu(JNIEnv* env, jclass, jstring jMode) {
  ffjni::guardedVoid(g_err, "NativePipe.setNcnnGpu", [&]() {
  std::string mode = jstr(env, jMode);
  ffnn::setGpuPolicy(mode == "gpu" ? ffnn::GpuPolicy::Force
                     : mode == "cpu" ? ffnn::GpuPolicy::Off
                                     : ffnn::GpuPolicy::Auto);

  });
}

// ncnn without Winograd, for phones that cannot hold the transformed weights. See
// ffnn::setLowMemory. Same rule as setNcnnGpu: release the pipeline first.
JNIEXPORT void JNICALL
Java_com_potara_facefission_NativePipe_setNcnnLowMemory(JNIEnv*, jclass, jboolean on) {
  ffjni::guardedVoid(g_err, "NativePipe.setNcnnLowMemory", [&]() {
  ffnn::setLowMemory(on == JNI_TRUE);

  });
}

// One line about the runtime that is actually running, for the log box and the bug report.
//
// It is the only place the GPU verdict surfaces: "ncnn, Vulkan checked against the CPU" and
// "ncnn, CPU only -- the detector disagrees with the CPU" are the two answers a report from
// a non-Qualcomm phone needs to be able to tell apart, and neither is derivable from
// anything else the app already prints.
JNIEXPORT jstring JNICALL
Java_com_potara_facefission_NativePipe_runtimeNote(JNIEnv* env, jclass) {
  return ffjni::guarded(g_err, "NativePipe.runtimeNote", [&]() -> jstring {
  ffnn::DeviceInfo d = ffnn::deviceInfo(ffnn::active());
  return env->NewStringUTF(d.name.c_str());

  }, [&]() -> jstring { return nullptr; });
}

// Which RUNTIME will this device use, asked before anything is downloaded.
//
// "qnn" or "ncnn". The answer decides which MODEL SET to fetch -- a Hexagon part wants
// context binaries, everything else wants the ncnn pair -- so the download screen has to
// know it before a single file exists.
//
// ⚠ It has to be asked by TRYING, not by probing. `QnnDevice_getPlatformInfo` needs QNN
// already dlopen'd with the skels on ADSP_LIBRARY_PATH, so "probe, then choose" reports
// no-NPU on every device (ffnn.cpp carries the same warning; an earlier draft shipped it
// and failed on the bench it was written on).
JNIEXPORT jstring JNICALL
Java_com_potara_facefission_NativePipe_probeBackend(JNIEnv* env, jclass, jstring jLib,
                                                   jstring jSkel) {
  return ffjni::guarded(g_err, "NativePipe.probeBackend", [&]() -> jstring {
  std::string lib = jstr(env, jLib);
  ffnn::InitSpec spec;
  spec.libDir = lib;
  spec.skelDir = jstr(env, jSkel);
  spec.modelDir = lib;   // unused by init; models are opened later
  if (!ffnn::init(ffnn::Backend::Auto, spec)) {
    g_err = ffnn::lastError();
    return env->NewStringUTF("none");
  }
  return env->NewStringUTF(ffnn::active() == ffnn::Backend::Qnn ? "qnn" : "ncnn");

  }, [&]() -> jstring { return nullptr; });
}

JNIEXPORT jboolean JNICALL
Java_com_potara_facefission_NativePipe_setSource(JNIEnv* env, jclass, jbyteArray jBgr,
                                                jint w, jint h) {
  return ffjni::guarded(g_err, "NativePipe.setSource", [&]() -> jboolean {
  if (!g_pipe) { g_err = "pipeline not initialised"; return JNI_FALSE; }
  if (!checkBgrArray(env, jBgr, w, h, "NativePipe.setSource")) return JNI_FALSE;
  ffcv::Image img(w, h, 3);
  env->GetByteArrayRegion(jBgr, 0, (jsize)img.data.size(), (jbyte*)img.data.data());
  if (!checkArrayRead(env, "NativePipe.setSource")) return JNI_FALSE;
  if (!g_pipe->setSource(img)) { g_err = g_pipe->error(); return JNI_FALSE; }
  return JNI_TRUE;

  }, [&]() -> jboolean { return JNI_FALSE; });
}

JNIEXPORT jint JNICALL
Java_com_potara_facefission_NativePipe_addSource(JNIEnv* env, jclass, jbyteArray jBgr,
                                                jint w, jint h) {
  return ffjni::guarded(g_err, "NativePipe.addSource", [&]() -> jint {
  if (!g_pipe) { g_err = "pipeline not initialised"; return -1; }
  if (!checkBgrArray(env, jBgr, w, h, "NativePipe.addSource")) return -1;
  ffcv::Image img(w, h, 3);
  env->GetByteArrayRegion(jBgr, 0, (jsize)img.data.size(), (jbyte*)img.data.data());
  if (!checkArrayRead(env, "NativePipe.addSource")) return -1;
  return (jint)g_pipe->addSource(img);

  }, [&]() -> jint { return -1; });
}

JNIEXPORT jint JNICALL
Java_com_potara_facefission_NativePipe_sourceSlotCount(JNIEnv*, jclass) {
  return ffjni::guarded(g_err, "NativePipe.sourceSlotCount", [&]() -> jint {
    return g_pipe ? static_cast<jint>(g_pipe->sourceSlotCount()) : 0;
  }, [&]() -> jint { return 0; });
}

JNIEXPORT void JNICALL
Java_com_potara_facefission_NativePipe_setActiveSource(JNIEnv* env, jclass, jint index) {
  ffjni::guardedVoid(g_err, "NativePipe.setActiveSource", [&]() {
  if (g_pipe) g_pipe->setActiveSource(index);

  });
}

JNIEXPORT void JNICALL
Java_com_potara_facefission_NativePipe_setSwapEnabled(JNIEnv* env, jclass, jboolean enabled) {
  ffjni::guardedVoid(g_err, "NativePipe.setSwapEnabled", [&]() {
  if (g_pipe) g_pipe->setSwapEnabled(enabled);

  });
}

// The `one`-face selector at runtime, WITHOUT a pipeline restart -- swapAll and enhance
// both read it per frame. Restarting instead would tear down the pipeline and with it
// every face assignment of the live session.
JNIEXPORT void JNICALL
Java_com_potara_facefission_NativePipe_setSwapLargestOnly(JNIEnv* env, jclass, jboolean enabled) {
  ffjni::guardedVoid(g_err, "NativePipe.setSwapLargestOnly", [&]() {
  if (g_pipe) g_pipe->setSwapLargestOnly(enabled);

  });
}

/**
 * The still behind face_animator and the talking photo: its largest face's crop, features
 * and motion, taken once. False (with lastError) when the photo has no face or the
 * LivePortrait set is not loaded. Also starts a new clip for animate's relative motion.
 */
JNIEXPORT jboolean JNICALL
Java_com_potara_facefission_NativePipe_setPortrait(JNIEnv* env, jclass, jbyteArray jBgr,
                                                  jint w, jint h) {
  return ffjni::guarded(g_err, "NativePipe.setPortrait", [&]() -> jboolean {
  if (!g_pipe) { g_err = "pipeline not initialised"; return JNI_FALSE; }
  if (!checkBgrArray(env, jBgr, w, h, "NativePipe.setPortrait")) return JNI_FALSE;
  ffcv::Image img(w, h, 3);
  env->GetByteArrayRegion(jBgr, 0, (jsize)img.data.size(), (jbyte*)img.data.data());
  if (!checkArrayRead(env, "NativePipe.setPortrait")) return JNI_FALSE;
  if (!g_pipe->setPortrait(img)) { g_err = g_pipe->error(); return JNI_FALSE; }
  return JNI_TRUE;

  }, [&]() -> jboolean { return JNI_FALSE; });
}

/**
 * One frame of a video made FROM A STILL: `frame` holds the photo (w x h BGR) and is
 * overwritten with the result. With a driver frame, face_animator moves the photo's face
 * like the driver's (setPortrait first); without one the still is used as it is -- the
 * talking photo. Then the editor, the lip syncer (window `frameIndex`, when setAudio was
 * called) and the enhancer, in the pipeline's order. Returns the faces processed, or -1.
 */
JNIEXPORT jint JNICALL
Java_com_potara_facefission_NativePipe_portraitFrame(JNIEnv* env, jclass, jbyteArray jDriver,
                                                    jint dw, jint dh, jbyteArray jFrame,
                                                    jint w, jint h, jint frameIndex) {
  return ffjni::guarded(g_err, "NativePipe.portraitFrame", [&]() -> jint {
  g_err.clear();
  if (!g_pipe) { g_err = "pipeline not initialised"; return -1; }
  if (!checkBgrArray(env, jFrame, w, h, "NativePipe.portraitFrame")) return -1;
  ffcv::Image img(w, h, 3);
  if (jDriver) {
    if (!checkBgrArray(env, jDriver, dw, dh, "NativePipe.portraitFrame")) return -1;
    ffcv::Image d(dw, dh, 3);
    env->GetByteArrayRegion(jDriver, 0, (jsize)d.data.size(), (jbyte*)d.data.data());
    if (!checkArrayRead(env, "NativePipe.portraitFrame")) return -1;
    if (!g_pipe->animate(d, img)) { g_err = g_pipe->error(); return -1; }
    if (img.w != w || img.h != h) { g_err = "portrait size changed"; return -1; }
  } else {
    env->GetByteArrayRegion(jFrame, 0, (jsize)img.data.size(), (jbyte*)img.data.data());
    if (!checkArrayRead(env, "NativePipe.portraitFrame")) return -1;
  }
  // noTrack: these frames are not a filmed sequence the tracker could follow.
  auto faces = g_pipe->analyse(img, false, /*noTrack=*/true);
  if (!g_pipe->error().empty()) { g_err = g_pipe->error(); return -1; }
  if (!faces.empty()) {
    if (!g_pipe->editFaces(img, faces)) { g_err = g_pipe->error(); return -1; }
    if (frameIndex >= 0 && g_pipe->hasLipSyncer() && g_pipe->melWindowTotal() > 0 &&
        !g_pipe->syncLip(img, faces, g_pipe->melWindow(frameIndex))) {
      g_err = g_pipe->error();
      return -1;
    }
    if (!g_pipe->enhance(img, faces)) { g_err = g_pipe->error(); return -1; }
  }
  if (!writeByteArray(env, jFrame, 0, (jsize)img.data.size(), (const jbyte*)img.data.data(), "NativePipe.portraitFrame")) return -1;
  return (jint)faces.size();

  }, [&]() -> jint { return -1; });
}

/** Swap every face in a BGR frame, in place.  Returns the face count, or -1 on error. */
JNIEXPORT jint JNICALL
Java_com_potara_facefission_NativePipe_processFrame(JNIEnv* env, jclass, jbyteArray jBgr,
                                                   jint w, jint h) {
  return ffjni::guarded(g_err, "NativePipe.processFrame", [&]() -> jint {
  g_err.clear();
  if (!g_pipe) { g_err = "pipeline not initialised"; return -1; }
  if (!checkBgrArray(env, jBgr, w, h, "NativePipe.processFrame")) return -1;
  ffcv::Image img(w, h, 3);
  env->GetByteArrayRegion(jBgr, 0, (jsize)img.data.size(), (jbyte*)img.data.data());
  if (!checkArrayRead(env, "NativePipe.processFrame")) return -1;
  auto faces = g_pipe->analyse(img);
  if (!g_pipe->error().empty()) { g_err = g_pipe->error(); return -1; }
  if (!faces.empty()) {
    if (!g_pipe->swapAll(img, faces)) { g_err = g_pipe->error(); return -1; }
    if (!g_pipe->editFaces(img, faces)) { g_err = g_pipe->error(); return -1; }
    // No lip sync on this path (see processFrameAt), so this is straight after the swap
    // -- still its own pass, never fused; see Pipeline::enhance's doc.
    if (!g_pipe->enhance(img, faces)) { g_err = g_pipe->error(); return -1; }
    if (!writeByteArray(env, jBgr, 0, (jsize)img.data.size(), (const jbyte*)img.data.data(), "NativePipe.processFrame")) return -1;
  }
  return (jint)faces.size();

  }, [&]() -> jint { return -1; });
}

// Whether wav2lip_<tier>.bin was present at init. Same contract as hasEnhancer: it
// decides whether the switch is OFFERED, and false before init hides a control rather
// than showing one that cannot work.
JNIEXPORT jboolean JNICALL
Java_com_potara_facefission_NativePipe_hasLipSyncer(JNIEnv*, jclass) {
  return ffjni::guarded(g_err, "NativePipe.hasLipSyncer", [&]() -> jboolean {
  return (g_pipe && g_pipe->hasLipSyncer()) ? JNI_TRUE : JNI_FALSE;

  }, [&]() -> jboolean { return JNI_FALSE; });
}

/**
 * Hand the clip's decoded PCM over once, before the frame loop.
 *
 * `fps` is the OUTPUT frame rate, not the source's: window k belongs to output frame k,
 * and a rate-reduced run writes fewer frames than it decodes.
 */
JNIEXPORT jboolean JNICALL
Java_com_potara_facefission_NativePipe_setAudio(JNIEnv* env, jclass, jshortArray jPcm,
                                               jint channels, jint sampleRate, jdouble fps) {
  return ffjni::guarded(g_err, "NativePipe.setAudio", [&]() -> jboolean {
  if (!g_pipe) { g_err = "pipeline not initialised"; return JNI_FALSE; }
  jsize n = 0;
  if (!checkedArrayLength(env, jPcm, &n, "NativePipe.setAudio")) return JNI_FALSE;
  if (n <= 0 || channels <= 0) { g_err = "no audio samples"; return JNI_FALSE; }
  std::vector<int16_t> pcm((size_t)n);
  env->GetShortArrayRegion(jPcm, 0, n, (jshort*)pcm.data());
  if (!checkArrayRead(env, "NativePipe.setAudio")) return JNI_FALSE;
  const size_t frames = (size_t)n / (size_t)channels;
  if (!g_pipe->setAudio(pcm.data(), frames, channels, sampleRate, fps)) {
    g_err = g_pipe->error().empty() ? "could not prepare the audio" : g_pipe->error();
    return JNI_FALSE;
  }
  return JNI_TRUE;

  }, [&]() -> jboolean { return JNI_FALSE; });
}

// How many mel windows setAudio produced, for a caller that wants to report coverage.
JNIEXPORT jint JNICALL
Java_com_potara_facefission_NativePipe_melWindowTotal(JNIEnv*, jclass) {
  return ffjni::guarded(g_err, "NativePipe.melWindowTotal", [&]() -> jint {
  return g_pipe ? (jint)g_pipe->melWindowTotal() : 0;

  }, [&]() -> jint { return 0; });
}

/**
 * Swap and then LIP SYNC one BGR frame, in place. Returns the face count, or -1.
 *
 * Separate from processFrame only because of the index: the lip syncer is the first stage
 * here whose input depends on WHICH frame this is. A negative index, no lip syncer on the
 * device, or audio that was never set all fall back to a plain swap, so a caller may use
 * this unconditionally.
 */
JNIEXPORT jint JNICALL
Java_com_potara_facefission_NativePipe_processFrameAt(JNIEnv* env, jclass, jbyteArray jBgr,
                                                     jint w, jint h, jint frameIndex) {
  return ffjni::guarded(g_err, "NativePipe.processFrameAt", [&]() -> jint {
  g_err.clear();
  if (!g_pipe) { g_err = "pipeline not initialised"; return -1; }
  if (!checkBgrArray(env, jBgr, w, h, "NativePipe.processFrameAt")) return -1;
  ffcv::Image img(w, h, 3);
  env->GetByteArrayRegion(jBgr, 0, (jsize)img.data.size(), (jbyte*)img.data.data());
  if (!checkArrayRead(env, "NativePipe.processFrameAt")) return -1;
  auto faces = g_pipe->analyse(img);
  if (!g_pipe->error().empty()) { g_err = g_pipe->error(); return -1; }
  if (!faces.empty()) {
    if (!g_pipe->swapAll(img, faces)) { g_err = g_pipe->error(); return -1; }
    // The editor before the lip syncer and the enhancer, which then work on the edited face.
    if (!g_pipe->editFaces(img, faces)) { g_err = g_pipe->error(); return -1; }
    if (frameIndex >= 0 && g_pipe->hasLipSyncer() && g_pipe->melWindowTotal() > 0) {
      if (!g_pipe->syncLip(img, faces, g_pipe->melWindow(frameIndex))) {
        g_err = g_pipe->error();
        return -1;
      }
    }
    // Always LAST: after lip sync when there was one, so the enhancer gets the final
    // word on a face edtalk's whole-face regeneration may have softened. A no-op when
    // the enhancer is off or not loaded -- see Pipeline::enhance's doc.
    if (!g_pipe->enhance(img, faces)) { g_err = g_pipe->error(); return -1; }
    if (!writeByteArray(env, jBgr, 0, (jsize)img.data.size(), (const jbyte*)img.data.data(), "NativePipe.processFrameAt")) return -1;
  }
  return (jint)faces.size();

  }, [&]() -> jint { return -1; });
}

/**
 * The per-stage millisecond counters, as one line, and zero them.
 *
 * These have been accumulated since the lip syncer was written and reported NOWHERE:
 * ffpipe.h calls them "for the CLI's report" and the app never asked. So the first
 * device measurement of syncLip was a stopwatch around the whole run, which said the
 * stage costs 26.4 ms/frame and could not say what of.
 */
JNIEXPORT jstring JNICALL
Java_com_potara_facefission_NativePipe_stageMillis(JNIEnv* env, jclass) {
  return ffjni::guarded(g_err, "NativePipe.stageMillis", [&]() -> jstring {
  if (!g_pipe) return env->NewStringUTF("");
  const int n = g_pipe->framesDone > 0 ? g_pipe->framesDone : 1;
  char buf[512];
  std::snprintf(buf, sizeof(buf),
                "ms/frame over %d: detect %.2f landmark %.2f recognise %.2f swap %.2f "
                "enhance %.2f lipsync-graph %.2f edit %.2f (cpu %.2f) geometry %.2f "
                "[lip crop %.2f mask %.2f prep %.2f paste %.2f] "
                "[geom detprep %.2f warp %.2f tensor %.2f mask %.2f paste %.2f]",
                g_pipe->framesDone, g_pipe->msDetect / n, g_pipe->msLandmark / n,
                g_pipe->msRecognise / n, g_pipe->msSwap / n, g_pipe->msEnhance / n,
                g_pipe->msLipSync / n, g_pipe->msEdit / n, g_pipe->msEditCpu / n,
                g_pipe->msGeom / n,
                g_pipe->msLipCrop / n, g_pipe->msLipMask / n,
                g_pipe->msLipPrep / n, g_pipe->msLipPaste / n,
                g_pipe->msGeomDetPrep / n, g_pipe->msGeomWarp / n,
                g_pipe->msGeomTensor / n, g_pipe->msGeomMask / n,
                g_pipe->msGeomPaste / n);
  return env->NewStringUTF(buf);

  }, [&]() -> jstring { return nullptr; });
}

/** Zero the counters, so a run reports its own time and not the previous run's too. */
JNIEXPORT void JNICALL
Java_com_potara_facefission_NativePipe_resetStats(JNIEnv*, jclass) {
  ffjni::guardedVoid(g_err, "NativePipe.resetStats", [&]() {
  if (g_pipe) g_pipe->resetStats();

  });
}

/** Bitmap ARGB_8888 ints -> packed BGR bytes. */
JNIEXPORT jbyteArray JNICALL
Java_com_potara_facefission_NativePipe_argbToBgr(JNIEnv* env, jclass, jintArray jArgb,
                                                jint w, jint h) {
  return ffjni::guarded(g_err, "NativePipe.argbToBgr", [&]() -> jbyteArray {
  size_t pixelCount = 0;
  if (!ffjni::checkedFramePixelCount(w, h, &pixelCount)) {
    ffjni::setErrorNoThrow(g_err, "NativePipe.argbToBgr",
                           "invalid or oversized frame dimensions (64M pixel limit)");
    return env->NewByteArray(0);
  }
  if (!checkArrayLength(env, jArgb, pixelCount, "NativePipe.argbToBgr"))
    return env->NewByteArray(0);
  const jsize n = static_cast<jsize>(pixelCount);
  std::vector<int32_t> px(pixelCount);
  env->GetIntArrayRegion(jArgb, 0, n, (jint*)px.data());
  if (!checkArrayRead(env, "NativePipe.argbToBgr")) return env->NewByteArray(0);
  jbyteArray out = env->NewByteArray(n * 3);
  std::vector<uint8_t> bgr(pixelCount * 3);
  for (jsize i = 0; i < n; ++i) {
    uint32_t v = (uint32_t)px[i];
    bgr[i * 3 + 0] = (uint8_t)(v & 0xFF);           // B
    bgr[i * 3 + 1] = (uint8_t)((v >> 8) & 0xFF);    // G
    bgr[i * 3 + 2] = (uint8_t)((v >> 16) & 0xFF);   // R
  }
  if (!writeByteArray(env, out, 0, n * 3, (const jbyte*)bgr.data(), "NativePipe.argbToBgr")) return nullptr;
  return out;

  }, [&]() -> jbyteArray { return env->NewByteArray(0); });
}

/**
 * Rotate a packed BGR frame by 0/90/180/270 degrees clockwise.
 *
 * A portrait video is stored as LANDSCAPE frames plus a rotation flag in the container.
 * MediaMetadataRetriever applies that flag, which is why the preview looks upright, but
 * MediaCodec does not -- so the swap path was detecting faces on their side and, when it
 * found none, producing a sideways video with no flag set either.
 *
 * Native because it is 2.95 M pixels per frame at 720p: the same reason yuvToBgr is here.
 * A pure index remap, so it is exact -- no resampling and nothing to verify numerically.
 * 90 and 270 SWAP the dimensions; the caller must size everything downstream to match.
 */
// Resample a BGR frame to another size -- the output-size cap in VideoSwapper.
//
// ffcv::resizeLinear, the SAME resampler the pipeline uses everywhere else, so a capped run
// and an uncapped one differ only in the size of the picture and not in how it was made.
// It is bit-identical to cv2 INTER_AREA at a 2x downscale, which is the common case here
// (4K to 1080p is exactly 2x).
//
// Downscaling only is the caller's rule, not this function's: it will happily enlarge, and
// nothing in the app asks it to.
JNIEXPORT jbyteArray JNICALL
Java_com_potara_facefission_NativePipe_resizeBgr(JNIEnv* env, jclass, jbyteArray jBgr,
                                                jint w, jint h, jint dw, jint dh) {
  return ffjni::guarded(g_err, "NativePipe.resizeBgr", [&]() -> jbyteArray {
  size_t dstPixels = 0, dstBytes = 0;
  if (!checkBgrArray(env, jBgr, w, h, "NativePipe.resizeBgr") ||
      !ffjni::checkedFramePixelCount(dw, dh, &dstPixels) ||
      !ffjni::checkedBgrByteCount(dw, dh, &dstBytes) || dstBytes != dstPixels * 3) {
    ffjni::setErrorNoThrow(g_err, "NativePipe.resizeBgr",
                           "invalid or oversized destination dimensions (64M-pixel limit)");
    return nullptr;
  }
  ffcv::Image src(w, h, 3);
  env->GetByteArrayRegion(jBgr, 0, (jsize)src.data.size(), (jbyte*)src.data.data());
  if (!checkArrayRead(env, "NativePipe.resizeBgr")) return env->NewByteArray(0);
  ffcv::Image dst = ffcv::resizeLinear(src, dw, dh);
  if (dst.data.size() != dstBytes) {
    g_err = "resizeBgr: native resizer returned an unexpected buffer size";
    return nullptr;
  }
  jbyteArray out = env->NewByteArray((jsize)dst.data.size());
  if (!writeByteArray(env, out, 0, (jsize)dst.data.size(), (const jbyte*)dst.data.data(), "NativePipe.resizeBgr")) return nullptr;
  return out;

  }, [&]() -> jbyteArray { return env->NewByteArray(0); });
}

JNIEXPORT jbyteArray JNICALL
Java_com_potara_facefission_NativePipe_rotateBgr(JNIEnv* env, jclass, jbyteArray jBgr,
                                                jint w, jint h, jint degrees) {
  return ffjni::guarded(g_err, "NativePipe.rotateBgr", [&]() -> jbyteArray {
  size_t byteCount = 0;
  if (!checkBgrArray(env, jBgr, w, h, "NativePipe.rotateBgr") ||
      !ffjni::checkedBgrByteCount(w, h, &byteCount)) return nullptr;
  const jsize n = static_cast<jsize>(byteCount);
  std::vector<uint8_t> src(byteCount);
  env->GetByteArrayRegion(jBgr, 0, n, (jbyte*)src.data());
  if (!checkArrayRead(env, "NativePipe.rotateBgr")) return env->NewByteArray(0);

  int deg = ((degrees % 360) + 360) % 360;
  if (deg == 0) {
    jbyteArray out = env->NewByteArray(n);
    if (!writeByteArray(env, out, 0, n, (const jbyte*)src.data(), "NativePipe.rotateBgr")) return nullptr;
    return out;
  }

  const int dw = (deg == 180) ? w : h;      // destination width
  const int dh = (deg == 180) ? h : w;      // destination height
  std::vector<uint8_t> dst((size_t)n);

  for (int y = 0; y < h; ++y) {
    for (int x = 0; x < w; ++x) {
      int dx, dy;
      switch (deg) {
        case 90:  dx = dw - 1 - y; dy = x;             break;   // clockwise
        case 180: dx = w - 1 - x;  dy = h - 1 - y;     break;
        default:  dx = y;          dy = dh - 1 - x;    break;   // 270
      }
      const uint8_t* sp = &src[((size_t)y * w + x) * 3];
      uint8_t* dp = &dst[((size_t)dy * dw + dx) * 3];
      dp[0] = sp[0];
      dp[1] = sp[1];
      dp[2] = sp[2];
    }
  }

  jbyteArray out = env->NewByteArray(n);
  if (!writeByteArray(env, out, 0, n, (const jbyte*)dst.data(), "NativePipe.rotateBgr")) return nullptr;
  return out;

  }, [&]() -> jbyteArray { return env->NewByteArray(0); });
}

/**
 * YUV_420_888 planes -> packed BGR.  MediaCodec hands back arbitrary row/pixel strides
 * and semi-planar (NV12/NV21) chroma is expressed as pixelStride 2, so both strides have
 * to be honoured -- assuming tightly packed I420 gives a green-and-magenta image.
 */
JNIEXPORT jbyteArray JNICALL
Java_com_potara_facefission_NativePipe_yuvToBgr(JNIEnv* env, jclass,
                                               jbyteArray jY, jint yRow,
                                               jbyteArray jU, jint uRow, jint uPix,
                                               jbyteArray jV, jint vRow, jint vPix,
                                               jint w, jint h) {
  return ffjni::guarded(g_err, "NativePipe.yuvToBgr", [&]() -> jbyteArray {
  size_t pixelCount = 0, bgrBytes = 0, ySpan = 0, uSpan = 0, vSpan = 0;
  if (!jY || !jU || !jV ||
      !ffjni::checkedFramePixelCount(w, h, &pixelCount) ||
      !ffjni::checkedBgrByteCount(w, h, &bgrBytes)) {
    ffjni::setErrorNoThrow(g_err, "NativePipe.yuvToBgr", "invalid or oversized YUV frame");
    return env->NewByteArray(0);
  }
  jsize yLen = 0, uLen = 0, vLen = 0;
  if (!checkedArrayLength(env, jY, &yLen, "NativePipe.yuvToBgr") ||
      !checkedArrayLength(env, jU, &uLen, "NativePipe.yuvToBgr") ||
      !checkedArrayLength(env, jV, &vLen, "NativePipe.yuvToBgr")) return env->NewByteArray(0);
  const int cw = (w + 1) / 2, ch = (h + 1) / 2;
  if (!ffjni::checkedPlaneSpan(w, h, yRow, 1, static_cast<size_t>(yLen), &ySpan) ||
      !ffjni::checkedPlaneSpan(cw, ch, uRow, uPix, static_cast<size_t>(uLen), &uSpan) ||
      !ffjni::checkedPlaneSpan(cw, ch, vRow, vPix, static_cast<size_t>(vLen), &vSpan)) {
    ffjni::setErrorNoThrow(g_err, "NativePipe.yuvToBgr", "YUV plane strides exceed their buffers");
    return env->NewByteArray(0);
  }
  std::vector<uint8_t> Y(static_cast<size_t>(yLen));
  std::vector<uint8_t> U(static_cast<size_t>(uLen));
  std::vector<uint8_t> V(static_cast<size_t>(vLen));
  env->GetByteArrayRegion(jY, 0, (jsize)Y.size(), (jbyte*)Y.data());
  if (!checkArrayRead(env, "NativePipe.yuvToBgr")) return env->NewByteArray(0);
  env->GetByteArrayRegion(jU, 0, (jsize)U.size(), (jbyte*)U.data());
  if (!checkArrayRead(env, "NativePipe.yuvToBgr")) return env->NewByteArray(0);
  env->GetByteArrayRegion(jV, 0, (jsize)V.size(), (jbyte*)V.data());
  if (!checkArrayRead(env, "NativePipe.yuvToBgr")) return env->NewByteArray(0);

  std::vector<uint8_t> bgr(bgrBytes);
  for (int y = 0; y < h; ++y) {
    for (int x = 0; x < w; ++x) {
      size_t yi = (size_t)y * yRow + x;
      size_t ci = (size_t)(y / 2) * uRow + (size_t)(x / 2) * uPix;
      size_t vi = (size_t)(y / 2) * vRow + (size_t)(x / 2) * vPix;
      int Yv = (yi < Y.size() ? Y[yi] : 16) - 16;
      int Uv = (ci < U.size() ? U[ci] : 128) - 128;
      int Vv = (vi < V.size() ? V[vi] : 128) - 128;
      int c = 298 * Yv;
      uint8_t* p = &bgr[((size_t)y * w + x) * 3];
      p[0] = clamp8((c + 516 * Uv + 128) >> 8);              // B
      p[1] = clamp8((c - 100 * Uv - 208 * Vv + 128) >> 8);   // G
      p[2] = clamp8((c + 409 * Vv + 128) >> 8);              // R
    }
  }
  jbyteArray out = env->NewByteArray((jsize)bgr.size());
  if (!writeByteArray(env, out, 0, (jsize)bgr.size(), (const jbyte*)bgr.data(), "NativePipe.yuvToBgr")) return env->NewByteArray(0);
  return out;

  }, [&]() -> jbyteArray { return env->NewByteArray(0); });
}

/**
 * Packed BGR -> ARGB_8888 ints, box-downsampled to dstW x dstH for the live preview.
 *
 * Downsampling here rather than with Bitmap.createScaledBitmap avoids allocating a
 * full-resolution Bitmap per previewed frame -- 3.9 MB at 720p, every frame, purely to
 * throw most of it away.
 */
JNIEXPORT jintArray JNICALL
Java_com_potara_facefission_NativePipe_bgrToArgb(JNIEnv* env, jclass, jbyteArray jBgr,
                                                jint w, jint h, jint dstW, jint dstH) {
  return ffjni::guarded(g_err, "NativePipe.bgrToArgb", [&]() -> jintArray {
  size_t pixelCount = 0;
  if (!ffjni::checkedFramePixelCount(w, h, &pixelCount)) {
    ffjni::setErrorNoThrow(g_err, "NativePipe.bgrToArgb",
                           "invalid or oversized frame dimensions (64M pixel limit)");
    return env->NewIntArray(0);
  }
  const size_t inputBytes = pixelCount * 3;
  if (!checkArrayLength(env, jBgr, inputBytes, "NativePipe.bgrToArgb"))
    return env->NewIntArray(0);
  std::vector<uint8_t> bgr(inputBytes);
  env->GetByteArrayRegion(jBgr, 0, (jsize)bgr.size(), (jbyte*)bgr.data());
  if (!checkArrayRead(env, "NativePipe.bgrToArgb")) return env->NewIntArray(0);
  if (dstW <= 0 || dstH <= 0) { dstW = w; dstH = h; }
  size_t outputPixelCount = 0;
  if (!ffjni::checkedFramePixelCount(dstW, dstH, &outputPixelCount)) {
    ffjni::setErrorNoThrow(g_err, "NativePipe.bgrToArgb",
                           "invalid or oversized output dimensions (64M pixel limit)");
    return env->NewIntArray(0);
  }

  std::vector<int32_t> out(outputPixelCount);
  for (int y = 0; y < dstH; ++y) {
    int sy0 = (int)((int64_t)y * h / dstH), sy1 = (int)((int64_t)(y + 1) * h / dstH);
    if (sy1 <= sy0) sy1 = sy0 + 1;
    for (int x = 0; x < dstW; ++x) {
      int sx0 = (int)((int64_t)x * w / dstW), sx1 = (int)((int64_t)(x + 1) * w / dstW);
      if (sx1 <= sx0) sx1 = sx0 + 1;
      uint32_t B = 0, G = 0, R = 0, n = 0;
      for (int sy = sy0; sy < sy1 && sy < h; ++sy)
        for (int sx = sx0; sx < sx1 && sx < w; ++sx) {
          const uint8_t* p = &bgr[((size_t)sy * w + sx) * 3];
          B += p[0]; G += p[1]; R += p[2]; ++n;
        }
      if (!n) n = 1;
      out[(size_t)y * dstW + x] =
          (int32_t)(0xFF000000u | ((R / n) << 16) | ((G / n) << 8) | (B / n));
    }
  }
  jintArray ja = env->NewIntArray((jsize)out.size());
  if (!writeIntArray(env, ja, 0, (jsize)out.size(), (const jint*)out.data(), "NativePipe.bgrToArgb")) return nullptr;
  return ja;

  }, [&]() -> jintArray { return env->NewIntArray(0); });
}

/**
 * One live camera frame, end to end, without a single Java array.
 *
 * ## Why this exists
 *
 * Live was `yuvToBgr` -> `processFrame` -> `bgrToArgb` -> `setPixels`, four JNI calls that
 * between them moved about 21 MB per frame at 720p and allocated six large buffers, purely
 * to hand the same picture back and forth across the JNI boundary:
 *
 *   * the three planes were copied out of CameraX's DIRECT ByteBuffers into Java byte[]s,
 *     then copied AGAIN into std::vectors by yuvToBgr,
 *   * the BGR frame was allocated and copied into a Java byte[], copied back out into an
 *     ffcv::Image by processFrame, and copied back in again after the swap,
 *   * and the display path copied the BGR out once more, built a 2.6 MB IntArray, copied
 *     that to Java, and let Bitmap.setPixels copy it a fourth time.
 *
 * That was `yuv 11.9 / display 10.9` of Live's 62 ms/frame -- 23 ms in which nothing was
 * computed. This does the same work against ONE reusable frame: the planes are read where
 * CameraX put them, the pipeline runs in place, and the downsampled ARGB is written
 * straight into the Bitmap's own pixels.
 *
 * ⚠ The Bitmap must be ARGB_8888 and exactly dstW x dstH, and the caller must not be
 * drawing it -- [LiveEngine] alternates two for exactly that reason. AndroidBitmap_lockPixels
 * pins it, so the window between lock and unlock is kept to the downsample loop alone.
 *
 * ⚠ The frame buffer is a file-scope static, so this is single-pump by construction. That
 * matches PipeGuard's one-owner rule for g_pipe and the analyzer's one-frame-in-flight
 * backpressure; a second concurrent caller would corrupt the frame, not merely contend.
 *
 * @return the number of faces swapped, or -1 with [lastError] set.
 */
JNIEXPORT jint JNICALL
Java_com_potara_facefission_NativePipe_liveFrame(JNIEnv* env, jclass,
                                                jobject jY, jint yRow,
                                                jobject jU, jint uRow, jint uPix,
                                                jobject jV, jint vRow, jint vPix,
                                                jint w, jint h,
                                                jobject jBitmap, jint dstW, jint dstH,
                                                jfloat gateThreshold, jboolean jMirrorRecording,
                                                jbyteArray jBgrOut,
                                                jbyteArray jOriginalBgrOut,
                                                jfloatArray jFaceBoxesOut) {
  return ffjni::guarded(g_err, "NativePipe.liveFrame", [&]() -> jint {
  g_err.clear();
  if (!g_pipe) { g_err = "pipeline not initialised"; return -1; }
  if (dstW <= 0 || dstH <= 0) { dstW = w; dstH = h; }
  size_t pixelCount = 0, frameBytes = 0, dstPixels = 0;
  if (!ffjni::checkedFramePixelCount(w, h, &pixelCount) ||
      !ffjni::checkedBgrByteCount(w, h, &frameBytes) ||
      !ffjni::checkedFramePixelCount(dstW, dstH, &dstPixels) ||
      frameBytes != pixelCount * 3 || dstPixels == 0) {
    ffjni::setErrorNoThrow(g_err, "NativePipe.liveFrame", "invalid or oversized camera/output dimensions");
    return -1;
  }

  // CameraX's ImageProxy planes are direct buffers over the HAL allocation. If any of them
  // is not, there is nothing to point at and copying would silently reintroduce the cost
  // this function exists to remove -- so it is an error rather than a fallback.
  const uint8_t* Y = (const uint8_t*)env->GetDirectBufferAddress(jY);
  const uint8_t* U = (const uint8_t*)env->GetDirectBufferAddress(jU);
  const uint8_t* V = (const uint8_t*)env->GetDirectBufferAddress(jV);
  if (!Y || !U || !V) { g_err = "liveFrame: camera planes are not direct buffers"; return -1; }
  const jlong capY = env->GetDirectBufferCapacity(jY);
  const jlong capU = env->GetDirectBufferCapacity(jU);
  const jlong capV = env->GetDirectBufferCapacity(jV);
  size_t ySpan = 0, uSpan = 0, vSpan = 0;
  const int cw = (w + 1) / 2, ch = (h + 1) / 2;
  if (capY < 0 || capU < 0 || capV < 0 ||
      !ffjni::checkedPlaneSpan(w, h, yRow, 1, static_cast<size_t>(capY), &ySpan) ||
      !ffjni::checkedPlaneSpan(cw, ch, uRow, uPix, static_cast<size_t>(capU), &uSpan) ||
      !ffjni::checkedPlaneSpan(cw, ch, vRow, vPix, static_cast<size_t>(capV), &vSpan)) {
    g_err = "liveFrame: YUV plane strides exceed their direct buffers";
    return -1;
  }
  const size_t nY = static_cast<size_t>(capY);
  const size_t nU = static_cast<size_t>(capU);
  const size_t nV = static_cast<size_t>(capV);

  // ONE frame, reused. ffcv::Image owns a vector, so resizing to the same size on every
  // subsequent frame is a no-op and the 2.7 MB allocation happens once per resolution.
  static ffcv::Image frame;
  if (frame.w != w || frame.h != h) frame = ffcv::Image(w, h, 3);

  // Identical arithmetic to yuvToBgr -- the same BT.601 fixed-point coefficients and the
  // same out-of-range fallbacks -- so the live path and the file path cannot disagree
  // about colour. Only where the bytes come from and where they go has changed.
  for (int y = 0; y < h; ++y) {
    uint8_t* dst = frame.row(y);
    for (int x = 0; x < w; ++x) {
      const size_t yi = (size_t)y * yRow + x;
      const size_t ci = (size_t)(y / 2) * uRow + (size_t)(x / 2) * uPix;
      const size_t vi = (size_t)(y / 2) * vRow + (size_t)(x / 2) * vPix;
      const int Yv = (yi < nY ? Y[yi] : 16) - 16;
      const int Uv = (ci < nU ? U[ci] : 128) - 128;
      const int Vv = (vi < nV ? V[vi] : 128) - 128;
      const int c = 298 * Yv;
      uint8_t* p = dst + (size_t)x * 3;
      p[0] = clamp8((c + 516 * Uv + 128) >> 8);              // B
      p[1] = clamp8((c - 100 * Uv - 208 * Vv + 128) >> 8);   // G
      p[2] = clamp8((c + 409 * Vv + 128) >> 8);              // R
    }
  }

  // Compatibility seam for older Kotlin callers. checkContent is now an unconditional
  // ALLOW result and performs no inference; the threshold parameter is retained for ABI
  // stability while callers are migrated.
  if (!std::isnan((float)gateThreshold)) {
    ffpipe::ContentVerdict v = g_pipe->checkContent(frame);
    if (!v.ok) { g_err = g_pipe->error(); return -3; }
    if (!(v.score <= gateThreshold)) return -2;
  }

  // Assign mode analyses with noTrack: the tracker's reconstructed boxes are a speed
  // optimisation that jitters at detector boundaries, and both the tap hit-test and the
  // per-person association need accurate boxes. Costs one yoloface per frame while the
  // mode is on -- the price of the feature being correct.
  auto faces = g_pipe->analyse(frame, /*boxesOnly=*/false, /*noTrack=*/g_assignEnabled);
  if (!g_pipe->error().empty()) { g_err = g_pipe->error(); return -1; }

  // Assignment taps, consumed HERE on the PRE-SWAP detections: the identity pinned is
  // the real person's, not the swapped result the display will draw. The tap arrives in
  // DISPLAY coordinates (what the user touched) and the detections are in RAW sensor
  // coordinates, so it is mapped across by the frame's own scale -- the one piece of
  // geometry only this function knows. consumed is set whether or not the tap hit a
  // face: a miss must be reported, not left hanging.
  const bool tapPending = g_assignReq.pending;
  // Copied out BEFORE `pending` is cleared: the UI thread may write the next request the
  // instant it is, and the tap being resolved has to stay the one that was read.
  const int tapSource = tapPending ? g_assignReq.source : -1;
  const float tapX = g_assignReq.x, tapY = g_assignReq.y;
  const bool tapKeepOriginal = tapPending && g_assignReq.keepOriginal;
  if (tapPending) {
    g_assignReq.pending = false;
    g_assignResult.consumed = true;
    g_assignResult.have = false;
  }
  const int dw = dstW > 0 ? (int)dstW : w, dh = dstH > 0 ? (int)dstH : h;
  g_scaleX = (float)dw / (float)w; g_scaleY = (float)dh / (float)h;
  // updateLiveTracking runs on EVERY live frame: it is the per-frame bookkeeping that
  // makes an assignment STICKY (faces are associated by box, never re-scored against
  // the assignments), and it pins the tapped face so the swap on THIS very frame
  // already applies the new source.
  float tapBox[4];
  const bool tapped = g_pipe->updateLiveTracking(
      faces,
      tapPending ? tapX * (float)w / (float)dw : 0.f,
      tapPending ? tapY * (float)h / (float)dh : 0.f,
      tapSource, tapKeepOriginal,
      tapBox);
  if (tapPending && tapped) {
    g_assignResult.have = true;
    // Back into display space, so the overlay can draw the box without knowing the
    // sensor size.
    g_assignResult.box[0] = tapBox[0] * (float)dw / (float)w;
    g_assignResult.box[1] = tapBox[1] * (float)dh / (float)h;
    g_assignResult.box[2] = tapBox[2] * (float)dw / (float)w;
    g_assignResult.box[3] = tapBox[3] * (float)dh / (float)h;
    g_assignResult.source = tapKeepOriginal ? -1 : tapSource;
  }

  // Capture the real camera frame and the current face boxes BEFORE swapAll mutates the
  // image. The Java side requests this only when Assign per person is opened, so the
  // ordinary Live path keeps its zero-copy/zero-allocation behaviour.
  if (jOriginalBgrOut) {
    const jsize want = (jsize)(w * h * 3);
    jsize originalCapacity = 0;
    if (!checkedArrayLength(env, jOriginalBgrOut, &originalCapacity, "NativePipe.liveFrame")) return -1;
    if (originalCapacity == want &&
        !writeByteArray(env, jOriginalBgrOut, 0, want,
                        (const jbyte*)frame.data.data(), "NativePipe.liveFrame")) return -1;
  }
  if (jFaceBoxesOut) {
    jsize faceBoxCapacity = 0;
    if (!checkedArrayLength(env, jFaceBoxesOut, &faceBoxCapacity, "NativePipe.liveFrame")) return -1;
    const jsize cap = faceBoxCapacity / 5;
    const jsize n = std::min<jsize>((jsize)faces.size(), cap);
    if (n > 0) {
      std::vector<float> flat((size_t)n * 5);
      const float sx = (float)dw / (float)w;
      const float sy = (float)dh / (float)h;
      for (jsize i = 0; i < n; ++i) {
        const auto& f = faces[(size_t)i];
        flat[(size_t)i * 5 + 0] = f.box[0] * sx;
        flat[(size_t)i * 5 + 1] = f.box[1] * sy;
        flat[(size_t)i * 5 + 2] = f.box[2] * sx;
        flat[(size_t)i * 5 + 3] = f.box[3] * sy;
        flat[(size_t)i * 5 + 4] = f.detScore;
      }
      if (!writeFloatArray(env, jFaceBoxesOut, 0, n * 5, flat.data(), "NativePipe.liveFrame")) return -1;
    }
  }

  if (!faces.empty()) {
    if (!g_pipe->swapAll(frame, faces)) { g_err = g_pipe->error(); return -1; }
    if (!g_pipe->editFaces(frame, faces)) { g_err = g_pipe->error(); return -1; }
    // Its own pass, after the swap, never fused -- see Pipeline::enhance's doc.
    if (!g_pipe->enhance(frame, faces)) { g_err = g_pipe->error(); return -1; }
  }

  // RECORDING taps the swapped frame here, at FULL resolution, before it is downsampled
  // for the display. Only while a recording is running: jBgrOut is null otherwise and this
  // costs a branch. One w*h*3 copy is the whole price of recording -- the alternative,
  // re-reading the display Bitmap and converting it back, would both cost more and record
  // the downsampled picture instead of the one that was computed.
  if (jBgrOut) {
    const jsize want = (jsize)(w * h * 3);
    jsize outputCapacity = 0;
    if (!checkedArrayLength(env, jBgrOut, &outputCapacity, "NativePipe.liveFrame")) return -1;
    if (outputCapacity == want) {
      // ⚠ Mirrored into the COPY, never into `frame` itself. `frame` is the one
      // static pump buffer that the display downsample below and the next frame's
      // detector both read; mirroring it in place -- even restored immediately after --
      // makes one image two for as long as the copy takes, and walks the whole frame
      // twice to end up where it started. LiveEngine's mirrorRecording contract keeps mirroring confined to the recording copy;
      // the displayed/native frame remains unmodified.
      if (jMirrorRecording == JNI_TRUE) {
        // Static: one allocation for the life of the process, not one per recorded
        // frame. Single-pump, so there is exactly one writer (see liveFrame's note).
        static std::vector<uint8_t> flip;
        flip.resize((size_t)want);
        for (int y = 0; y < h; ++y) {
          const uint8_t* src = frame.row(y);
          uint8_t* dst = flip.data() + (size_t)y * (size_t)w * 3;
          for (int x = 0; x < w; ++x) {
            const uint8_t* s = src + (size_t)(w - 1 - x) * 3;
            uint8_t* d = dst + (size_t)x * 3;
            d[0] = s[0]; d[1] = s[1]; d[2] = s[2];
          }
        }
        if (!writeByteArray(env, jBgrOut, 0, want, (const jbyte*)flip.data(), "NativePipe.liveFrame")) return -1;
      } else {
        if (!writeByteArray(env, jBgrOut, 0, want, (const jbyte*)frame.data.data(), "NativePipe.liveFrame")) return -1;
      }
    }
    // A wrong-sized array is the caller's bug and must not be half-filled: a partial frame
    // would be recorded as a torn picture rather than reported.
  }

  AndroidBitmapInfo info{};
  if (AndroidBitmap_getInfo(env, jBitmap, &info) != ANDROID_BITMAP_RESULT_SUCCESS) {
    g_err = "liveFrame: cannot read the bitmap";
    return -1;
  }
  if (info.format != ANDROID_BITMAP_FORMAT_RGBA_8888 ||
      (jint)info.width != dstW || (jint)info.height != dstH) {
    g_err = "liveFrame: bitmap is not an ARGB_8888 of the requested size";
    return -1;
  }
  void* pixels = nullptr;
  if (AndroidBitmap_lockPixels(env, jBitmap, &pixels) != ANDROID_BITMAP_RESULT_SUCCESS ||
      !pixels) {
    g_err = "liveFrame: cannot lock the bitmap";
    return -1;
  }

  // The same box downsample bgrToArgb does, written straight into the locked pixels.
  // ⚠ stride is in BYTES and is not always 4*width -- a Bitmap may be row-padded.
  const uint8_t* src = frame.data.data();
  for (int y = 0; y < dstH; ++y) {
    int sy0 = (int)((int64_t)y * h / dstH), sy1 = (int)((int64_t)(y + 1) * h / dstH);
    if (sy1 <= sy0) sy1 = sy0 + 1;
    if (sy1 > h) sy1 = h;
    uint32_t* orow = (uint32_t*)((uint8_t*)pixels + (size_t)y * info.stride);
    for (int x = 0; x < dstW; ++x) {
      int sx0 = (int)((int64_t)x * w / dstW), sx1 = (int)((int64_t)(x + 1) * w / dstW);
      if (sx1 <= sx0) sx1 = sx0 + 1;
      if (sx1 > w) sx1 = w;
      uint32_t B = 0, G = 0, R = 0, n = 0;
      for (int sy = sy0; sy < sy1; ++sy) {
        const uint8_t* p = src + ((size_t)sy * w + sx0) * 3;
        for (int sx = sx0; sx < sx1; ++sx, p += 3) { B += p[0]; G += p[1]; R += p[2]; ++n; }
      }
      if (!n) n = 1;
      // ⚠ RGBA_8888 in AndroidBitmap terms is little-endian ABGR as a uint32: R is the LOW
      // byte, not the high one. This is the opposite packing from bgrToArgb's IntArray,
      // whose ints Bitmap.setPixels reads as ARGB -- write that layout here and the preview
      // comes out with red and blue swapped.
      orow[x] = 0xFF000000u | ((B / n) << 16) | ((G / n) << 8) | (R / n);
    }
  }
  AndroidBitmap_unlockPixels(env, jBitmap);
  return (jint)faces.size();

  }, [&]() -> jint { return -1; });
}

/**
 * Packed BGR -> the encoder's OWN input planes, honouring its strides.
 *
 * COLOR_FormatYUV420Flexible does not mean I420.  On this device the AVC encoder is
 * semi-planar (NV12): chroma is interleaved in one plane with pixelStride 2.  Writing
 * planar I420 into it puts luma in the right place and chroma in the wrong one, which
 * renders as a greyscale image with green and pink blobs -- luma is fine, so it looks
 * "nearly working", which is the misleading part.
 *
 * Taking the planes from MediaCodec.getInputImage() and respecting rowStride/pixelStride
 * is correct for planar and semi-planar alike, so the layout never has to be guessed.
 * Buffers must be direct (MediaCodec's are).
 */
JNIEXPORT jboolean JNICALL
Java_com_potara_facefission_NativePipe_bgrToImagePlanes(
    JNIEnv* env, jclass, jbyteArray jBgr, jint w, jint h,
    jobject yBuf, jint yRow, jint yPix,
    jobject uBuf, jint uRow, jint uPix,
    jobject vBuf, jint vRow, jint vPix) {
  return ffjni::guarded(g_err, "NativePipe.bgrToImagePlanes", [&]() -> jboolean {

  if (!checkBgrArray(env, jBgr, w, h, "NativePipe.bgrToImagePlanes")) return JNI_FALSE;
  auto* Y = (uint8_t*)env->GetDirectBufferAddress(yBuf);
  auto* U = (uint8_t*)env->GetDirectBufferAddress(uBuf);
  auto* V = (uint8_t*)env->GetDirectBufferAddress(vBuf);
  if (!Y || !U || !V) return JNI_FALSE;
  jlong yCap = env->GetDirectBufferCapacity(yBuf);
  jlong uCap = env->GetDirectBufferCapacity(uBuf);
  jlong vCap = env->GetDirectBufferCapacity(vBuf);
  size_t ySpan = 0, uSpan = 0, vSpan = 0;
  const int cw = (w + 1) / 2, ch = (h + 1) / 2;
  if (yCap < 0 || uCap < 0 || vCap < 0 ||
      !ffjni::checkedPlaneSpan(w, h, yRow, yPix, static_cast<size_t>(yCap), &ySpan) ||
      !ffjni::checkedPlaneSpan(cw, ch, uRow, uPix, static_cast<size_t>(uCap), &uSpan) ||
      !ffjni::checkedPlaneSpan(cw, ch, vRow, vPix, static_cast<size_t>(vCap), &vSpan)) {
    g_err = "bgrToImagePlanes: YUV plane strides exceed their direct buffers";
    return JNI_FALSE;
  }

  size_t bgrBytes = 0;
  if (!ffjni::checkedBgrByteCount(w, h, &bgrBytes)) return JNI_FALSE;
  std::vector<uint8_t> bgr(bgrBytes);
  env->GetByteArrayRegion(jBgr, 0, (jsize)bgr.size(), (jbyte*)bgr.data());
  if (!checkArrayRead(env, "NativePipe.bgrToImagePlanes")) return JNI_FALSE;

  for (int y = 0; y < h; ++y) {
    for (int x = 0; x < w; ++x) {
      const uint8_t* p = &bgr[((size_t)y * w + x) * 3];
      int B = p[0], G = p[1], R = p[2];
      jlong off = (jlong)y * yRow + (jlong)x * yPix;
      if (off >= 0 && off < yCap)
        Y[off] = clamp8(((66 * R + 129 * G + 25 * B + 128) >> 8) + 16);
    }
  }
  for (int y = 0; y < h; y += 2) {
    for (int x = 0; x < w; x += 2) {
      // average the 2x2 block; point-sampling shows as chroma crawl on the swapped edge
      int R = 0, G = 0, B = 0, n = 0;
      for (int dy = 0; dy < 2 && y + dy < h; ++dy)
        for (int dx = 0; dx < 2 && x + dx < w; ++dx) {
          const uint8_t* p = &bgr[(((size_t)y + dy) * w + x + dx) * 3];
          B += p[0]; G += p[1]; R += p[2]; ++n;
        }
      R /= n; G /= n; B /= n;
      jlong uo = (jlong)(y / 2) * uRow + (jlong)(x / 2) * uPix;
      jlong vo = (jlong)(y / 2) * vRow + (jlong)(x / 2) * vPix;
      if (uo >= 0 && uo < uCap)
        U[uo] = clamp8(((-38 * R - 74 * G + 112 * B + 128) >> 8) + 128);
      if (vo >= 0 && vo < vCap)
        V[vo] = clamp8(((112 * R - 94 * G - 18 * B + 128) >> 8) + 128);
    }
  }
  return JNI_TRUE;

  }, [&]() -> jboolean { return JNI_FALSE; });
}

/** Packed BGR -> I420 (planar).  Kept for reference; the encoder path uses the planes. */
JNIEXPORT jbyteArray JNICALL
Java_com_potara_facefission_NativePipe_bgrToI420(JNIEnv* env, jclass, jbyteArray jBgr,
                                                jint w, jint h) {
  return ffjni::guarded(g_err, "NativePipe.bgrToI420", [&]() -> jbyteArray {
  size_t outBytes = 0;
  if (!ffjni::checkedI420ByteCount(w, h, &outBytes) ||
      !checkBgrArray(env, jBgr, w, h, "NativePipe.bgrToI420")) {
    ffjni::setErrorNoThrow(g_err, "NativePipe.bgrToI420",
                           "I420 requires positive even dimensions within JNI limits");
    return env->NewByteArray(0);
  }
  size_t bgrBytes = 0;
  if (!ffjni::checkedBgrByteCount(w, h, &bgrBytes)) return env->NewByteArray(0);
  std::vector<uint8_t> bgr(bgrBytes);
  env->GetByteArrayRegion(jBgr, 0, static_cast<jsize>(bgr.size()), (jbyte*)bgr.data());
  if (!checkArrayRead(env, "NativePipe.bgrToI420")) return env->NewByteArray(0);
  size_t ySize = (size_t)w * (size_t)h, cSize = ySize / 4;
  std::vector<uint8_t> out(outBytes);
  uint8_t* Y = out.data();
  uint8_t* U = Y + ySize;
  uint8_t* V = U + cSize;

  for (int y = 0; y < h; ++y)
    for (int x = 0; x < w; ++x) {
      const uint8_t* p = &bgr[((size_t)y * w + x) * 3];
      int B = p[0], G = p[1], R = p[2];
      Y[(size_t)y * w + x] = clamp8(((66 * R + 129 * G + 25 * B + 128) >> 8) + 16);
    }
  for (int y = 0; y < h; y += 2)
    for (int x = 0; x < w; x += 2) {
      // average the 2x2 block rather than point-sampling: point sampling shows as
      // chroma crawl on the swapped edge
      int R = 0, G = 0, B = 0, n = 0;
      for (int dy = 0; dy < 2 && y + dy < h; ++dy)
        for (int dx = 0; dx < 2 && x + dx < w; ++dx) {
          const uint8_t* p = &bgr[(((size_t)y + dy) * w + x + dx) * 3];
          B += p[0]; G += p[1]; R += p[2]; ++n;
        }
      R /= n; G /= n; B /= n;
      size_t ci = (size_t)(y / 2) * (w / 2) + (x / 2);
      U[ci] = clamp8(((-38 * R - 74 * G + 112 * B + 128) >> 8) + 128);
      V[ci] = clamp8(((112 * R - 94 * G - 18 * B + 128) >> 8) + 128);
    }
  jbyteArray ja = env->NewByteArray(static_cast<jsize>(out.size()));
  if (!writeByteArray(env, ja, 0, static_cast<jsize>(out.size()),
                      (const jbyte*)out.data(), "NativePipe.bgrToI420")) return env->NewByteArray(0);
  if (!checkArrayRead(env, "NativePipe.bgrToI420")) return env->NewByteArray(0);
  return ja;

  }, [&]() -> jbyteArray { return env->NewByteArray(0); });
}

}  // extern "C"
