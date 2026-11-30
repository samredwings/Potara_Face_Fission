// QNN side of the ffnn dispatcher for builds that intentionally ship ncnn only.
#include "ffnn.h"

#include <string>
#include <vector>

namespace ffnn {
namespace {
std::string g_error = "QNN backend is disabled in this CPU-only build";
const std::vector<std::string> kNoQnnTiers;
const std::string kNoQnnTier;
}

bool qnnInit(const InitSpec&) {
  g_error = "QNN backend is disabled in this CPU-only build";
  return false;
}

Handle qnnOpen(const std::string& name) {
  g_error = "QNN model is unavailable in this CPU-only build: " + name;
  return nullptr;
}

const char* qnnLastError() { return g_error.c_str(); }

DeviceInfo qnnDeviceInfo() {
  DeviceInfo d;
  d.backend = Backend::Qnn;
  d.name = "QNN disabled (CPU-only build)";
  return d;
}

const std::vector<std::string>& qnnChain() { return kNoQnnTiers; }
bool qnnVariantPresent(const std::string&) { return false; }
void qnnUseTier(const std::string&) {}
const std::string& qnnTier() { return kNoQnnTier; }

}  // namespace ffnn
