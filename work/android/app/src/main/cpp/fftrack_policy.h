#pragma once

#include <algorithm>
#include <cmath>

namespace fftrack {

// Average landmark displacement, normalized by the previous face extent. A malformed
// landmark must never be treated as a stable track: return infinity and force detection.
inline float normalizedLandmarkMotion(const float* previous,
                                      const float* current) noexcept {
  if (!previous || !current) return INFINITY;

  float minX = INFINITY, minY = INFINITY;
  float maxX = -INFINITY, maxY = -INFINITY;
  double total = 0.0;
  for (int i = 0; i < 68; ++i) {
    const float px = previous[2 * i];
    const float py = previous[2 * i + 1];
    const float cx = current[2 * i];
    const float cy = current[2 * i + 1];
    if (!std::isfinite(px) || !std::isfinite(py) ||
        !std::isfinite(cx) || !std::isfinite(cy)) return INFINITY;
    minX = std::min(minX, px);
    minY = std::min(minY, py);
    maxX = std::max(maxX, px);
    maxY = std::max(maxY, py);
    total += std::hypot(static_cast<double>(cx - px),
                        static_cast<double>(cy - py));
  }

  const float extent = std::max(maxX - minX, maxY - minY);
  if (!std::isfinite(extent) || extent <= 1.0f) return INFINITY;
  return static_cast<float>(total / (68.0 * extent));
}

// The caller's requested period remains an upper bound. We only extend toward eight
// frames when the last landmarks were both confident and geometrically stable.
// A low score or a large move drops to detector-every-frame; a moderate signal uses 2.
inline int adaptivePeriod(int requested, float landmarkScore,
                          float normalizedMotion) noexcept {
  if (requested <= 0) return 0;
  if (!std::isfinite(landmarkScore) || !std::isfinite(normalizedMotion) ||
      normalizedMotion < 0.0f) return 1;
  if (landmarkScore < 0.90f || normalizedMotion > 0.08f) return 1;
  if (landmarkScore < 0.95f || normalizedMotion > 0.035f)
    return std::min(requested, 2);
  return std::min(requested, 8);
}

}  // namespace fftrack
