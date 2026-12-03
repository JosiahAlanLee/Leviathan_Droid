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
