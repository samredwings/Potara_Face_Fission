# Performance report

Build: FaceFusion Mobile 0.9.41, CPU-only NCNN path  
Environment: Android 15 emulator, reported RAM 4.01 GB, ARM64 package under emulator translation; no QNN/Vulkan acceleration  
Measured: 2026-12-03/04. These are emulator results, not realme C71 estimates.

## Results

| Measurement | Result | Notes |
|---|---:|---|
| Peak app PSS during inference | 1.98 GB | Observed on the 4.01 GB emulator |
| PSS after still-image processing | 118 MB | Large working allocations had been released |
| PSS after four-frame video processing | 127 MB | Large working allocations had been released |
| Idle PSS after fresh final-APK launch | 94.7 MB | No inference active |
| Idle RSS after fresh final-APK launch | 197.7 MB | RSS includes resident shared pages |
| Still output | 640 × 800 PNG | Saved and reopened successfully |
| Source/output cosine | 0.8226 | Identity embedding comparison, not perceptual-quality score |
| Target/output cosine | 0.0651 | Output was closer to requested source identity |
| Video | 4 H.264 frames | MP4 finalized and all four frames decoded |
| Four-frame CPU video elapsed | ~310 s | About 77.5 s/frame or 0.013 fps in this emulator |

## Interpretation

Inference and cleanup paths are functional, but CPU video throughput in this translated emulator is not suitable as a handset forecast. Peak PSS is the immediate real-device risk. Post-processing PSS shows large working allocations were released, but it does not prove the same peak or thermal behavior on a 6 GB physical device.

## Not measured

- realme C71 peak RSS/PSS, thermal throttling, sustained frame rate or battery use;
- low-memory on/off A/B on the handset;
- QNN runtime acceleration or GPU/Vulkan throughput;
- batch/live-camera throughput on physical hardware.

## Next measurements

Run the same still and four-frame fixtures on C71 with low-memory mode both enabled and disabled. Record wall time, peak PSS/RSS, output dimensions, embedding similarity, thermal state and process survival. Keep CPU-emulator numbers as a separate baseline.
