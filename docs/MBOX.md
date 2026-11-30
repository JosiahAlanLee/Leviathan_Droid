# Wave 9.2 — Pixel / Avid Mbox Mini diagnostic pass

Observed: internal speaker clean, Mbox USB severely distorted even after lowering part level; Bluetooth clean but delayed. The device screenshot showed 48 kHz, zero USB xruns and queue drops at that instant, high callback peak. This does not prove a format or driver fault. Target the installed hardware, not a hypothetical replacement interface.

## Changes

- Native debug CMake target explicitly requests -O2, retaining debug build and symbols as configured by NDK. No fast-math. Earlier CI host benchmarks used -O2 while APK debug library had no explicit optimization. Actual speedup and compiler invocation must be verified; not measured on Pixel.
- Skip zero-input tanh calls without changing outputs, and disable internal scope collection when scopes are off (not only JNI publication).
- Float and signed PCM16 AAudio stream options, strict actual format/channel validation, device-native/44.1/48 kHz requests. Actual negotiated sample rate/format/device/mode shown. PCM16 path uses bounded 256-frame scratch and conversion; same synthesis and event scheduler, no callback allocations. AAudio may still internally resample or convert for USB; this is app-facing format, not a direct USB endpoint format selection.
- Explicit Mbox baseline button applies Compatible/shared mode, PCM16, 48 kHz request and eight bursts on the selected route. No automatic changes to existing route settings. App preferences persist choices; patch schema unchanged. No assumed fallback to another explicit device.
- Three-second 440 Hz reference at -24 dBFS, 20 ms edge ramps; left/right/both. Bypasses synthesis graph, master limiter and capture, uses the same output format conversion and stream. While active note-ons ignored, clock/configuration events continue, held voices cleared. Panic, MIDI Stop, stream close and System Reset cancel test. Test tone is not a calibrated hardware loopback.
- No external driver, USB endpoint clocking or AudioTrack implementation. Reference test does not bypass Android or Mbox transport.

## On-device A/B protocol
Select Mbox explicitly, use its headphone output if possible; reduce physical monitor level. In Tools > USB reference / Mbox diagnostics run Both, Left, Right in current Float / low-latency mode. Report clean/distorted, pitch and channel behavior. Try Mbox baseline. If clean, isolate factors one at a time: PCM16 at same rate/latency, then change mode, then sample rate. Set 44.1 kHz only if accepted; inspect actual rate. Play ordinary Android media through same Mbox output and compare. If the clean reference is distorted too, patch engine math is unlikely to be the source; if reference is clean but synth is distorted, investigate DSP load, gain and format conversion under synthesis. Compare callback mean and misses with scopes disabled/enabled and same voice load. Reopening clears notes, capture and register state; external MIDI transport journal retained. Bluetooth downstream delay not removed by this work.

Host tests cover PCM16 edge cases, channel isolation, frequency, exact duration/ramp and callback partition invariance of reference. Existing native DSP, transport, patch, Java and APK checks unchanged. No hardware outcome claimed.
