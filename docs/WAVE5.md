# Wave 5 — Neural spectrum

This is a tiny learned harmonic decoder, not a RAVE, Stable Audio Open, audio autoencoder, general audio generator or NPU implementation. Select Programmable graph, source Neural spectrum, and preferably bypass shaper/filter initially. X/Y/Z/W are the four latent coordinates. All existing macro and coupling routes can influence them. Neural mix is an appended schema-3 parameter (0 = conventional sine, 127 = learned spectrum). Existing source and engine IDs unchanged. Shared factory/custom weights; each part has its own latent state.

Architecture: 4 normalized bipolar inputs -> 16 tanh hidden units -> 16 linear outputs representing sin/cos coefficients for harmonics 1–8. 352 float weights (including biases), 320 multiplies per evaluation. Decode only on active neural parts every 32 samples; interpolate across samples. At 48 kHz and four active parts nominal decoder work is 1.92M multiply-accumulates/sec excluding nonlinear functions, oscillator/filter/coupling work. This is a static operation estimate, not a benchmark. No allocation or file I/O in callback. Synthesis uses harmonic recurrence and smooth pitch-dependent attenuation above 0.40 cycles/sample; fast phase/timbre modulation and nonlinear stages can still alias. Coefficient absolute sum capped at .85, existing envelope/limiter and panic retained. No notes = silence.

Factory weights were trained with deterministic xorshift-generated synthetic targets (formant location, even harmonic attenuation, phase dispersion, spectral slope), 384 training and 96 independent holdout examples, 140 SGD epochs. Raw held-out coefficient MSE 0.02865195 -> 0.00159688. These numbers were computed during source generation, not a recorded-audio listening test. Python trainer uses a comparable target family and PyTorch Adam, not bit-identical factory training. The fixed weights are committed.

## Custom models

Use Python 3 and PyTorch on the workstation (install an appropriate CUDA build for your GPU, or use CPU). From repository root:

    python tools/train_spectral.py --device cuda --epochs 400 --output synthetic.ldn

For a real corpus of aligned single-cycle recordings, create manifest.csv with rows path,x,y,z,w (four labels between 0 and 1). Each WAV is mono PCM16, one cycle, at least 32 samples. Use owned or licensed recordings. Align cycles consistently; extractor retains first eight harmonics and removes DC:

    python tools/cycles_to_csv.py manifest.csv training.csv
    python tools/train_spectral.py --csv training.csv --device cuda --output custom.ldn

This is supervised spectral interpolation, not automatic latent discovery. The 4090 is optional and likely overkill for this model; CPU training may be quicker for small datasets. Holdout metric is coefficient loss, not reconstruction quality at audio rate. Use a corpus split by recording/session manually for rigorous evaluation. For RAVE-scale models, a separate native inference architecture and real device deadline measurements are required.

LDN1: four ASCII magic bytes, 352 little-endian IEEE float32 in row-major order (64 input weights, 16 hidden biases, 256 output weights, 16 output biases), trailing little-endian CRC32 of preceding bytes. Exactly 1416 bytes. Parser rejects truncation, extra data, CRC mismatch, nonfinite or |weight| > 8. No executable model graph. Import via Android file picker; restart running audio, clear notes, keep patch and route settings. Atomic storage, invalid stored file uses factory fallback; restore factory button removes custom file. No Internet or storage permission. One custom decoder shared by all four parts.

## Tests and diagnostics

Native tests check training fixture variation, bounded coefficients, invalid-weight fallback, exact fixture output, sine fallback, 32-voice finite stress, callback partition invariance and panic silence. Java tests check model format validation. CI syntax-checks workstation scripts; it does not run PyTorch training. Callback peak percentage and count of callbacks exceeding nominal frame budget are reported per stream; not a scheduler deadline or end-to-end latency measurement, and peak includes startup outliers.

Hardware acceptance: select neural source on all four parts, play 32 voices, compare callback peak/xruns/thermal status for neural mix 0 and 127 at same buffer/rate, run 30 minutes screen off. Import custom model, verify restart, latent changes, invalid model rejection, factory restoration and settings persistence. Measure actual ARM CPU and thermals before adding larger models. No GPU/NPU acceleration, raw audio decoder, RAVE conversion, or neural inference outside this fixed architecture yet.
