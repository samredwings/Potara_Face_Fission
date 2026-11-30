#!/usr/bin/env bash
# Build the host ncnn CPU library and run the app's ffnn dispatcher against downloaded model pairs.
# No model weights or third-party source are copied into the repository.
set -euo pipefail

ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)
CPP="$ROOT/work/android/app/src/main/cpp"
NCNN_ROOT=${NCNN_ROOT:-$HOME/ncnn}
NCNN_BUILD=${NCNN_BUILD:-$NCNN_ROOT/build-host-cpu}
MODEL_DIR=${MODEL_DIR:?Set MODEL_DIR to a directory containing the downloaded ncnn model pairs}
OUT=${OUT:-$NCNN_BUILD/potara_ncnn_cpu_smoke}

[ -f "$NCNN_ROOT/CMakeLists.txt" ] || {
  echo "ncnn source not found at $NCNN_ROOT; set NCNN_ROOT to a cloned Tencent/ncnn checkout" >&2
  exit 2
}
for model in yoloface_8n_b1 2dfan4_heatmaps arcface_w600k_r50_b1 hyperswap_1a_256_fp32; do
  [ -f "$MODEL_DIR/$model.ncnn.param" ] && [ -f "$MODEL_DIR/$model.ncnn.bin" ] || {
    echo "required ncnn model pair missing: $model" >&2
    exit 2
  }
done

cmake -S "$NCNN_ROOT" -B "$NCNN_BUILD" \
  -DCMAKE_BUILD_TYPE=Release \
  -DNCNN_VULKAN=OFF -DNCNN_OPENMP=ON -DNCNN_SHARED_LIB=OFF \
  -DNCNN_BUILD_TOOLS=OFF -DNCNN_BUILD_EXAMPLES=OFF \
  -DNCNN_BUILD_TESTS=OFF -DNCNN_BUILD_BENCHMARK=OFF
cmake --build "$NCNN_BUILD" --parallel

c++ -std=c++17 -O2 -DFFNN_HAVE_NCNN \
  -I"$CPP" -I"$NCNN_ROOT/src" -I"$NCNN_BUILD/src" \
  "$ROOT/work/android/tests/ncnn_cpu_smoke.cpp" \
  "$CPP/ffnn.cpp" "$CPP/ffnn_ncnn.cpp" \
  "$CPP/ffqnn_stub.cpp" "$CPP/ffnn_qnn_stub.cpp" \
  "$NCNN_BUILD/src/libncnn.a" -fopenmp -lpthread -ldl -lm -o "$OUT"
"$OUT" "$MODEL_DIR"
