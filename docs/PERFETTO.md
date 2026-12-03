# Leviathan Droid: Perfetto laboratory (phase 1)

This is application telemetry, not privileged kernel access. Use a stock Android 10+ device, the debug APK, USB debugging and adb. Android 9 playback is unchanged; app counters are disabled there. Release profiling is not enabled by this change.

## Capture
From the repository root, install the debug APK, start the synth, then:
```sh
bash tools/record-perfetto.sh
```
Set ANDROID_SERIAL if multiple devices are attached. Recording lasts 30 seconds. Play notes, switch audio output or change buffer settings during the capture. The trace is pulled to your local filesystem; no network upload is performed. Open it locally in the Perfetto UI (https://ui.perfetto.dev/). Traces may contain process names and system activity; treat them as private.

## Measurements
On the service's existing 500 ms poll, when ATrace is enabled, publish LD.* counters. No additional polling thread, runtime tracing dependency, or privileged permissions are added. Trace sections LD.audio_start, LD.audio_stop and LD.buffer_resize mark lifecycle operations. The native callback records the initial Linux thread ID once per stream (gettid, atomic store); it does not write trace events. Look up that TID in the scheduler track. If AAudio replaces the callback thread during a stream, the initial ID may become stale.

- LD.stream_epoch increments on each successful open; cumulative metrics reset on stream start. LD.stream_active indicates whether to interpret the other counters.
- Mean/peak load are in permille of the nominal buffer duration (1000 = 100%). Peak and mean are cumulative per stream. Over-budget count is a wall-time estimate, not proof of a hardware underrun.
- Xruns are AAudio-reported underruns/overruns (-1 or another negative value can mean unavailable/error); queue drops concern the application's event queues, not IP packets.
- Buffer/burst frames describe the negotiated stream; sample rate and output device identify its configuration. Fault is the native AAudio error code (0 means no recorded fault).
- The counters are sampled independently; they are not an atomic per-callback snapshot. Brief faults or stream transitions between polls can be missed. This phase does not report individual callback durations, wakeup-to-run latency, USB bus transactions or exact missed deadlines.

## Acceptance test on a real phone
1. Capture idle playback and a dense four-part patch; verify LD.* counters and scheduler tracks exist. Check that initial_audio_tid is nonzero after audio starts.
2. Switch speaker/USB/Bluetooth if available; compare separate stream epochs, buffer sizes, load, xruns and scheduler behavior.
3. Compare identical playback with and without tracing. Investigate any added underruns; tracing is not assumed to be free.
4. Stop playback during the trace; verify stream_active becomes 0 if the service remains alive long enough to poll. If the service exits, expect the trace track to end instead.
5. Confirm normal playback/transport behavior and Android 9 compatibility separately.

Do not infer that a high callback load is purely DSP cost: elapsed wall time includes preemption. A high xrun count with low load may suggest scheduling or output buffering problems, but requires corroboration.

## Phase 2: resource use and callback distributions
Two 11-bin histograms reuse existing wall-time measurements. Two lock-free relaxed counter increments per callback; no new clock reads, allocations, trace writes or locks. Percentiles are cumulative per stream, not rolling windows. Duration edges (us): 125, 250, 500, 1000, 2000, 4000, 8000, 16000, 32000, 64000. Load edges (permille): 100, 250, 500, 750, 900, 1000, 1250, 1500, 2000, 4000. Quantiles are nearest-rank conservative bin upper bounds, -1 empty, -2 overflow. Concurrent snapshots are approximate. Over-budget counts use unrounded load. Inspect the DSP diagnostics dialog or LD.callback_p95_us_upper, LD.callback_p99_us_upper, LD.load_p95_permille_upper, LD.load_p99_permille_upper. Actual processing time includes preemption; the nominal budget is not necessarily a hardware deadline.

Scope snapshots and diagnostic voice counts are published no more often than every 100 ms. Scope collection is disabled while the activity is stopped and respects the existing waveform setting. No DSP signal-path, MIDI transport, rate negotiation, buffer policy or device routing changes.

## USB isolation procedure
Record separate 30-second traces (fresh stream for each) for speaker and the explicitly selected USB device. Lower monitor volume before playing the existing 440 Hz reference at -24 dBFS. Compare both channels, then left/right individually. Try device native rate, 48 kHz and 44.1 kHz, PCM16 and float separately; start with Compatible / PCM16 / 48 kHz / 8 bursts. Do not silently change outputs. LD.reference_active, LD.output_format (1 PCM16, 2 float), LD.performance_mode and LD.thermal_status help interpret results. If reference and ordinary Android media distort on the same route despite low callback load and no xruns, the downstream audio path is suspect; this does not prove the exact driver/device fault. If reference is clean but synthesis distorts, investigate DSP/output clipping and engine-specific costs. If xruns rise, compare scheduler wakeups, CPU frequency and buffer settings. Repeat with traces off and compare results; added overhead is not assumed negligible.

Device gate: test screen on/off, scope on/off, rapid stop/start, reference left/right, real interface playback and clock continuity. Compare Phase 1 vs Phase 2 on identical patches, rates, routes and buffer sizes; report callback tails, xruns and CPU residency. No hardware compatibility claim until tested.
