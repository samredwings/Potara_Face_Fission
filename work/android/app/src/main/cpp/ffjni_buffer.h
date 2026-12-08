#pragma once

#include <cstddef>
#include <cstdint>
#include <limits>

namespace ffjni {

// Limit bitmap conversion work to 64 million pixels. Do the product in int64_t
// before converting to size_t or jsize, so hostile jint dimensions cannot overflow.
inline bool checkedFramePixelCount(int width, int height, size_t* outPixels) noexcept {
  constexpr uint64_t kMaxFramePixels = 64ULL * 1024ULL * 1024ULL;
  if (!outPixels || width <= 0 || height <= 0) return false;

  const int64_t pixels =
      static_cast<int64_t>(width) * static_cast<int64_t>(height);
  if (pixels <= 0 || static_cast<uint64_t>(pixels) > kMaxFramePixels) return false;

  *outPixels = static_cast<size_t>(pixels);
  return true;
}

// A BGR byte array must fit in one JNI byte[] (whose length is a signed jsize).
// Compute the dimensions without signed-int or size_t overflow before allocating a frame.
inline bool checkedBgrByteCount(int width, int height, size_t* outBytes) noexcept {
  if (!outBytes || width <= 0 || height <= 0) return false;

  const uint64_t pixels =
      static_cast<uint64_t>(width) * static_cast<uint64_t>(height);
  const uint64_t maxJniBytes =
      static_cast<uint64_t>(std::numeric_limits<int32_t>::max());
  if (pixels > maxJniBytes / 3) return false;

  *outBytes = static_cast<size_t>(pixels * 3);
  return true;
}

}  // namespace ffjni
