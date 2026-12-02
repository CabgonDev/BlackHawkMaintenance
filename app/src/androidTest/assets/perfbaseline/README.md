The PNG in this directory is the unmodified watermark from commit `712e83f`:
`app/src/main/res/drawable/watermark_logo.png` (2239 x 2257, 2,845,238 bytes).

SHA-256: `0a06c4cd74f715dbfac9e07c848d9f95d3181dba18c237dbe6db41862b083e55`

It is packaged only in the instrumentation APK. `BitmapDecodeMemoryTest` measures
full source-size decode, sampling of this same source, and the current optimized
resource on the same target. It also measures three current inspection and
preflight exports, and saves `cache/pdf-memory-benchmark.json` in the target app.

This is a real bitmap-allocation comparison. It does not recreate the entire
historical APK, its drawable-density upscale, a historical PDF export time, or
a peak-heap trace. PSS snapshots can vary between iterations and devices.
