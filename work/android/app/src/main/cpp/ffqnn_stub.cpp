// CPU-only build compatibility shim for the legacy QNN runner API.
// No Qualcomm headers, runtime libraries, or HTP device are required by this translation unit.
#include <cstddef>
#include <cstdint>
#include <string>
#include <vector>

#include "ffqnn.h"

namespace ffqnn {
namespace {
std::string g_error = "QNN backend is disabled in this CPU-only build";
}

bool init(const std::string&, const std::string&, const std::string&) {
  g_error = "QNN backend is disabled in this CPU-only build";
  return false;
}

Handle load(const std::string& path) {
  g_error = "QNN model loading is unavailable in this CPU-only build: " + path;
  return nullptr;
}

void release(Handle) {}
std::vector<std::string> inputNames(Handle) { return {}; }
std::vector<std::string> outputNames(Handle) { return {}; }
std::vector<std::vector<int>> inputShapes(Handle) { return {}; }
std::vector<std::vector<int>> outputShapes(Handle) { return {}; }

bool execute(Handle, const std::vector<std::string>&,
             const std::vector<const float*>&,
             std::vector<std::vector<float>>&) {
  g_error = "QNN execution is unavailable in this CPU-only build";
  return false;
}

const char* lastError() { return g_error.c_str(); }
DeviceInfo deviceInfo() { return DeviceInfo{}; }
std::vector<std::string> tierChain(const DeviceInfo&) { return {}; }
std::string pickTier(const DeviceInfo&) { return {}; }
Fp16 fp16Canary(const std::string&) { return Fp16::Unknown; }

}  // namespace ffqnn
