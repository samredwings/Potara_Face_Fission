#include "ffjni_buffer.h"
#include <cassert>
#include <cstddef>
#include <cstdint>
#include <limits>

int main() {
  size_t n = 0;
  assert(ffjni::checkedI420ByteCount(2, 2, &n) && n == 6);
  assert(ffjni::checkedI420ByteCount(4, 2, &n) && n == 12);
  assert(!ffjni::checkedI420ByteCount(3, 3, &n));
  assert(!ffjni::checkedI420ByteCount(2, 3, &n));
  assert(!ffjni::checkedI420ByteCount(0, 2, &n));
  assert(!ffjni::checkedI420ByteCount(std::numeric_limits<int32_t>::max(), 2, &n));
  size_t pixels = 0;
  assert(ffjni::checkedFramePixelCount(8192, 8192, &pixels));
  assert(pixels == 64ULL * 1024ULL * 1024ULL);
  assert(!ffjni::checkedFramePixelCount(8193, 8192, &pixels));

  // 4x4 luma with row stride 8 fits exactly through the final pixel.
  assert(ffjni::checkedPlaneSpan(4, 4, 8, 1, 28, &n) && n == 28);
  assert(!ffjni::checkedPlaneSpan(4, 4, 8, 1, 27, &n));
  // Semi-planar chroma has pixel stride 2 and must account for the final interleaved byte.
  assert(ffjni::checkedPlaneSpan(2, 2, 4, 2, 7, &n) && n == 7);
  assert(!ffjni::checkedPlaneSpan(2, 2, 2, 2, 7, &n));
  assert(!ffjni::checkedPlaneSpan(2, 2, 4, 2, 6, &n));
  assert(!ffjni::checkedPlaneSpan(2, 2, -1, 2, 100, &n));
  assert(!ffjni::checkedPlaneSpan(2, 2, 4, 0, 100, &n));
  return 0;
}
