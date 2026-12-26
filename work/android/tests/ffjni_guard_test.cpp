#include "../app/src/main/cpp/ffjni_guard.h"
#include "../app/src/main/cpp/ffjni_buffer.h"

#include <cassert>
#include <new>
#include <stdexcept>
#include <string>

int main() {
  std::string error = "existing diagnostic";

  const int success = ffjni::guarded(
      error, "NativePipe.success", [] { return 42; }, [] { return -1; });
  assert(success == 42);
  assert(error == "existing diagnostic");

  const int allocationFailure = ffjni::guarded(
      error, "NativePipe.largeFrame",
      []() -> int { throw std::bad_alloc(); }, [] { return -1; });
  assert(allocationFailure == -1);
  assert(error == "NativePipe.largeFrame: out of memory");

  const int standardFailure = ffjni::guarded(
      error, "NativePipe.modelRead",
      []() -> int { throw std::runtime_error("invalid model tensor"); },
      [] { return -7; });
  assert(standardFailure == -7);
  assert(error == "NativePipe.modelRead: invalid model tensor");

  const int unknownFailure = ffjni::guarded(
      error, "NativePipe.unknown", []() -> int { throw 17; }, [] { return -9; });
  assert(unknownFailure == -9);
  assert(error == "NativePipe.unknown: unknown native error");

  int voidCallCompleted = 0;
  ffjni::guardedVoid(error, "NativePipe.voidSuccess", [&] { ++voidCallCompleted; });
  assert(voidCallCompleted == 1);
  assert(error == "NativePipe.unknown: unknown native error");

  ffjni::guardedVoid(error, "NativePipe.voidFailure", [] {
    throw std::runtime_error("release failed");
  });
  assert(error == "NativePipe.voidFailure: release failed");
  size_t frameBytes = 999;
  assert(ffjni::checkedBgrByteCount(1, 1, &frameBytes));
  assert(frameBytes == 3);
  assert(ffjni::checkedBgrByteCount(1280, 720, &frameBytes));
  assert(frameBytes == 1280u * 720u * 3u);
  assert(!ffjni::checkedBgrByteCount(0, 720, &frameBytes));
  assert(!ffjni::checkedBgrByteCount(1280, -1, &frameBytes));
  assert(!ffjni::checkedBgrByteCount(715827883, 1, &frameBytes));
  assert(frameBytes == 1280u * 720u * 3u);

  size_t framePixels = 999;
  assert(ffjni::checkedFramePixelCount(1, 1, &framePixels));
  assert(framePixels == 1);
  assert(ffjni::checkedFramePixelCount(8192, 8192, &framePixels));
  assert(framePixels == 64u * 1024u * 1024u);
  assert(!ffjni::checkedFramePixelCount(8193, 8192, &framePixels));
  assert(!ffjni::checkedFramePixelCount(0, 1, &framePixels));
  assert(!ffjni::checkedFramePixelCount(1, -1, &framePixels));
  assert(!ffjni::checkedFramePixelCount(2147483647, 2147483647, &framePixels));
  assert(framePixels == 64u * 1024u * 1024u);


  const int failedFallback = ffjni::guarded(
      error, "NativePipe.fallbackFailure",
      []() -> int { throw std::runtime_error("primary failure"); },
      []() -> int { throw std::runtime_error("fallback failure"); });
  assert(failedFallback == 0);
  assert(error.empty());

  ffjni::guardedVoid(error, "NativePipe.voidUnknown", [] {
    throw 23;
  });
  assert(error == "NativePipe.voidUnknown: unknown native error");

  return 0;
}
