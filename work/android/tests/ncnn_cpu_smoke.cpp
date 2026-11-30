#include "ffnn.h"
#include <cstdio>
#include <cmath>
#include <numeric>
#include <string>
#include <unistd.h>
#include <vector>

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
    if (names.empty() || names.size() != shapes.size()) {
      std::fprintf(stderr, "%s has invalid input metadata\n", name);
      return 4;
    }
    std::vector<std::vector<float>> storage;
    std::vector<const float*> inputs;
    for (size_t i = 0; i < names.size(); ++i) {
      size_t count = 1;
      for (int d : shapes[i]) count *= static_cast<size_t>(d);
      storage.emplace_back(count, names[i] == "source" ? 0.01f : 0.5f);
      inputs.push_back(storage.back().data());
    }
    std::vector<std::vector<float>> outputs;
    if (!ffnn::execute(h, names, inputs, outputs) || outputs.empty() || outputs[0].empty()) {
      std::fprintf(stderr, "%s execute failed: %s\n", name, ffnn::lastError());
      return 5;
    }
    size_t finite = 0;
    for (float value : outputs[0]) if (std::isfinite(value)) ++finite;
    if (finite != outputs[0].size()) {
      std::fprintf(stderr, "%s produced %zu non-finite output values\n", name, outputs[0].size() - finite);
      return 6;
    }
    std::printf("%s: inputs=%zu output_floats=%zu finite=all\n", name, names.size(), outputs[0].size());
    ffnn::release(h);
  }
  const std::string gpenParam = std::string(argv[1]) + "/gpen_ncnn.ncnn.param";
  const std::string gpenBin = std::string(argv[1]) + "/gpen_ncnn.ncnn.bin";
  if (access(gpenParam.c_str(), F_OK) == 0 && access(gpenBin.c_str(), F_OK) == 0) {
    auto h = ffnn::open("gpen", ffnn::Placement::Cpu);
    if (!h) { std::fprintf(stderr, "gpen open failed: %s\n", ffnn::lastError()); return 7; }
    const auto names = ffnn::inputNames(h);
    const auto shapes = ffnn::inputShapes(h);
    std::vector<std::vector<float>> storage;
    std::vector<const float*> inputs;
    for (size_t i = 0; i < names.size(); ++i) {
      size_t count = 1;
      for (int d : shapes[i]) count *= static_cast<size_t>(d);
      storage.emplace_back(count, 0.5f);
      inputs.push_back(storage.back().data());
    }
    std::vector<std::vector<float>> outputs;
    if (!ffnn::execute(h, names, inputs, outputs) || outputs.empty() || outputs[0].empty()) {
      std::fprintf(stderr, "gpen execute failed: %s\n", ffnn::lastError());
      ffnn::release(h); return 8;
    }
    size_t finite = 0;
    for (float value : outputs[0]) if (std::isfinite(value)) ++finite;
    if (finite != outputs[0].size()) { std::fprintf(stderr, "gpen produced non-finite output\n"); ffnn::release(h); return 9; }
    std::printf("gpen: inputs=%zu output_floats=%zu finite=all\n", names.size(), outputs[0].size());
    ffnn::release(h);
  } else {
    std::printf("gpen: optional pair absent; skipped\n");
  }
  return 0;
}
