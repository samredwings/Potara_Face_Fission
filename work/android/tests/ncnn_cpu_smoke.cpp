#include "ffnn.h"
#include "net.h"

#include <algorithm>
#include <cmath>
#include <cstdio>
#include <string>
#include <unistd.h>
#include <vector>

namespace {

bool makeAlignedInputs(const std::vector<std::string>& names,
                       const std::vector<std::vector<int>>& shapes,
                       std::vector<ncnn::Mat>& storage,
                       std::vector<const float*>& inputs) {
  if (names.empty() || names.size() != shapes.size()) return false;
  storage.clear();
  inputs.clear();
  storage.reserve(names.size());
  inputs.reserve(names.size());

  for (size_t i = 0; i < names.size(); ++i) {
    const auto& shape = shapes[i];
    ncnn::Mat buffer;
    size_t count = 1;
    for (int d : shape) {
      if (d <= 0 || count > static_cast<size_t>(-1) / static_cast<size_t>(d)) return false;
      count *= static_cast<size_t>(d);
    }

    if (shape.size() == 1) {
      buffer.create(shape[0], sizeof(float), 1);
    } else if (shape.size() == 3) {
      // ffnn::inputShapes reports image tensors as {channels, height, width}.
      buffer.create(shape[2], shape[1], shape[0], sizeof(float), 1);
    } else {
      return false;
    }
    if (buffer.empty()) return false;

    const float value = names[i] == "source" ? 0.01f : 0.5f;
    std::fill_n(static_cast<float*>(buffer.data), count, value);
    storage.push_back(buffer);
    inputs.push_back(static_cast<const float*>(storage.back().data));
  }
  return true;
}

bool allFinite(const std::vector<float>& values) {
  return std::all_of(values.begin(), values.end(),
                     [](float value) { return std::isfinite(value); });
}

}  // namespace

int main(int argc, char** argv) {
  if (argc != 2) return 64;
  ffnn::InitSpec spec;
  spec.modelDir = argv[1];
  ffnn::setGpuPolicy(ffnn::GpuPolicy::Off);
  ffnn::setLowMemory(true);
  if (!ffnn::init(ffnn::Backend::Auto, spec)) {
    std::fprintf(stderr, "backend init failed: %s\n", ffnn::lastError());
    return 2;
  }
  const auto info = ffnn::deviceInfo(ffnn::Backend::Ncnn);
  std::printf("backend=%s;gpu=%d\n", info.name.c_str(), info.gpu ? 1 : 0);
  const char* models[] = {"yoloface", "fan2d", "arcface", "hyperswap"};
  for (const char* name : models) {
    auto h = ffnn::open(name, ffnn::Placement::Cpu);
    if (!h) {
      std::fprintf(stderr, "%s open failed: %s\n", name, ffnn::lastError());
      return 3;
    }
    const auto names = ffnn::inputNames(h);
    const auto shapes = ffnn::inputShapes(h);
    std::vector<ncnn::Mat> storage;
    std::vector<const float*> inputs;
    if (!makeAlignedInputs(names, shapes, storage, inputs)) {
      std::fprintf(stderr, "%s has invalid or unallocatable input metadata\n", name);
      ffnn::release(h);
      return 4;
    }

    std::vector<std::vector<float>> outputs;
    if (!ffnn::execute(h, names, inputs, outputs) || outputs.empty() || outputs[0].empty()) {
      std::fprintf(stderr, "%s execute failed: %s\n", name, ffnn::lastError());
      ffnn::release(h);
      return 5;
    }
    if (!allFinite(outputs[0])) {
      std::fprintf(stderr, "%s produced non-finite output values\n", name);
      ffnn::release(h);
      return 6;
    }
    std::printf("%s: inputs=%zu output_floats=%zu finite=all\n",
                name, names.size(), outputs[0].size());
    ffnn::release(h);
  }

  const std::string gpenParam = std::string(argv[1]) + "/gpen_ncnn.ncnn.param";
  const std::string gpenBin = std::string(argv[1]) + "/gpen_ncnn.ncnn.bin";
  if (access(gpenParam.c_str(), F_OK) == 0 && access(gpenBin.c_str(), F_OK) == 0) {
    auto h = ffnn::open("gpen", ffnn::Placement::Cpu);
    if (!h) {
      std::fprintf(stderr, "gpen open failed: %s\n", ffnn::lastError());
      return 7;
    }
    const auto names = ffnn::inputNames(h);
    const auto shapes = ffnn::inputShapes(h);
    std::vector<ncnn::Mat> storage;
    std::vector<const float*> inputs;
    if (!makeAlignedInputs(names, shapes, storage, inputs)) {
      std::fprintf(stderr, "gpen has invalid or unallocatable input metadata\n");
      ffnn::release(h);
      return 8;
    }

    std::vector<std::vector<float>> outputs;
    if (!ffnn::execute(h, names, inputs, outputs) || outputs.empty() || outputs[0].empty()) {
      std::fprintf(stderr, "gpen execute failed: %s\n", ffnn::lastError());
      ffnn::release(h);
      return 9;
    }
    if (!allFinite(outputs[0])) {
      std::fprintf(stderr, "gpen produced non-finite output values\n");
      ffnn::release(h);
      return 10;
    }
    std::printf("gpen: inputs=%zu output_floats=%zu finite=all\n",
                names.size(), outputs[0].size());
    ffnn::release(h);
  } else {
    std::printf("gpen: optional pair absent; skipped\n");
  }
  return 0;
}
