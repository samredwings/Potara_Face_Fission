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


// Packed BGR -> planar I420. 4:2:0 encoder input is defined only for even dimensions;
// rejecting odd frames here prevents the final chroma row/column from exceeding the
// floor-sized plane and keeps every caller on one explicit alignment contract.
inline bool checkedI420ByteCount(int width, int height, size_t* outBytes) noexcept {
  if (!outBytes || width <= 0 || height <= 0 || (width & 1) || (height & 1)) return false;
  const uint64_t pixels = static_cast<uint64_t>(width) * static_cast<uint64_t>(height);
  const uint64_t bytes = pixels + pixels / 2;
  if (bytes > static_cast<uint64_t>(std::numeric_limits<int32_t>::max())) return false;
  *outBytes = static_cast<size_t>(bytes);
  return true;
}

// Required last-byte offset for a strided plane, including pixel stride. The caller passes
// the direct-buffer capacity separately so all arithmetic is checked before pointer access.
inline bool checkedPlaneSpan(int width, int height, int rowStride, int pixelStride,
                             size_t capacity, size_t* outSpan) noexcept {
  if (!outSpan || width <= 0 || height <= 0 || rowStride <= 0 || pixelStride <= 0) return false;
  const uint64_t rowBytes = static_cast<uint64_t>(width - 1) *
                            static_cast<uint64_t>(pixelStride) + 1;
  if (static_cast<uint64_t>(rowStride) < rowBytes) return false;
  const uint64_t rows = static_cast<uint64_t>(height - 1) *
                        static_cast<uint64_t>(rowStride);
  const uint64_t cols = static_cast<uint64_t>(width - 1) *
                        static_cast<uint64_t>(pixelStride);
  if (rows > std::numeric_limits<uint64_t>::max() - cols - 1) return false;
  const uint64_t span = rows + cols + 1;
  if (span > static_cast<uint64_t>(capacity)) return false;
  *outSpan = static_cast<size_t>(span);
  return true;
}

}  // namespace ffjni
