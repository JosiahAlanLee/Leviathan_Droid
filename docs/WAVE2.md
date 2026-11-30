# Wave 2: instrument runtime

## Behavior

The user explicitly starts the media-playback foreground service; Activity backgrounding unbinds only the UI. A partial wake lock is held until Stop, permanent audio focus loss, or service destruction. Audio focus pauses on transient loss or duck; resumes on gain. No boot receiver, persistent restart or root. Android may terminate playback under system constraints. Stop from the notification or Activity. No forced screen-on flag.

The default output follows Android. Explicit selection stores type/name/address and refuses an unavailable or ambiguous match. AAudio verifies the requested device ID before starting and polls the active device ID; removal and AAudio errors stop the stream and retry while enabled. Hardware/OS can reroute before the app observes a disconnect: strict fail-closed physical routing is not guaranteed; keep the mixer down during tests. Reopen silences voices and restores last parameter values and bend; clock reacquires. USB MIDI selection is retained by descriptor and port; duplicate matching descriptors require manual selection. MIDI removal invalidates pending messages and clears voices.

MIDI timestamps are CLOCK_MONOTONIC (zero means arrival). The fixed-size native queue and min-heap order by time and arrival sequence. Events in a callback are applied at the first frame at or after the timestamp on the **callback/render** time axis; late events apply immediately, future events are limited to 250 ms. This is not DAC-time compensation, and USB packet timestamps do not recover individual DIN byte timing. Queue or heap overflow discards pending events and panics to avoid hanging notes. Status exposes output queue estimate from AAudio timestamps, not measured end-to-end latency. Route and audio calls run on the service main thread; callback stays allocation-free.

24 PPQN MIDI clock uses a smoothed inter-tick interval. Start resets phase, Continue resumes, Stop silences voices and stops modulation, SPP sets phase; clock unlocks after missing pulses and modulation returns smoothly to unity. CC18 per part enables beat-synced tremolo, default zero. F8 alone estimates tempo but does not start modulation. No internal sequencer. Part CC16/17/18/7 and program change reflect in UI and can be saved, including incoming values. Touch edits and UI save persist settings; not every incoming CC is written to disk.

## Acceptance (not yet performed)
- Install arm64 debug APK on stock Pixel 9. Start with mixer down. Hold audition; test four parts, 32 notes and CCs.
- Attach class-compliant MIDI adapter via PD hub and set Zaquencer tracks 1–4, CC16/17. Verify 60/120/180 BPM, start/stop/continue, missing clocks, clock tremolo via CC18. Verify CC and program displays.
- Screen off 30 minutes, phone charging, run dense four-part MIDI. Record xruns, dropped events, thermal status, route and output queue. Check Android battery policy and notification. Verify explicit Stop releases sound and foreground service/wake lock.
- Switch speaker/USB; unplug/replug selected USB route, unplug MIDI while sustaining notes, reconnect. Check no stuck notes and no intentional speaker fallback, verify actual route physically. Test audio focus interruption and resumption. Rotate UI and reopen from notification without creating a second stream.
- Measure actual DIN-to-audio latency and jitter with loopback recording; report median and p95, sample rate, burst, hub, MIDI adapter and audio interface. Target zero xruns/drops in 30 minutes; latency target below 20 ms if hardware permits. These are acceptance targets, not measurements.

## Deferred
Actual hardware tests, DAC-time timestamp compensation, audio/control worker thread, MIDI 2.0, full patch format, audio graph, and Leviathan DSP imports. No additional engines in Wave 2.


**Transport continuity correction (PR after Wave 7):** Local panic/flush and stream reopen no longer reset external transport intent. Tempo and beat position are retained/reacquired from the received MIDI journal; actual Stop/System Reset still stop transport. See [TRANSPORT.md](TRANSPORT.md) for current behavior and limitations. This supersedes earlier statements about clock reset on local operations.
