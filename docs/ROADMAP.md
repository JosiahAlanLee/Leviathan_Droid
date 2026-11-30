# Design contract

Wave 1: foreground prototype. Stock Android, four parts on channels 1–4, eight voices each, four selectable oscillator algorithms, CC16 Alpha and CC17 Beta, CC7 level, program change modulo four, pitch bend ±2 semitones. MIDI Stop and Reset silence every part. No sequencer. Android MidiManager and native AAudio shared low-latency callback; actual stream rate, no audio callback locks or allocations. Event timing is block-quantized; realtime clock is parsed but not yet used for tempo. UI sliders persist local edits, not incoming CCs; changes from the BCR do not yet update sliders. Audio stops when Activity leaves foreground; reconnect MIDI automatically to first USB output, audio reconnection manually. USB route follows Android default. Unverified physical device latency/thermals. No Leviathan DSP imported yet.

## Next gates

- Wave 2: foreground media playback service, audio route selection and reconnect, wake management, timestamps mapped to frame time, external MIDI clock estimator and sync modulation. Device verification: USB hub + PD + audio + DIN adapter; 30-minute run and unplug tests. Capture xruns, effective rate and measured note-to-audio latency. No root. No Internet permission.
- Wave 3: stable engine interface with patch schema/versioning and per-part macro matrix; import reusable Leviathan OTIS/OT2 and VAST components only after dependency/license review. Anti-aliased oscillators, click-free voice steal, smoother gains, bounded per-part CPU.
- Wave 4: experimental graph: causal one-block feedback between parts, audio-rate modulation, nonlinear state-space oscillators, coupled resonator lattices, granular spectral memory and patch evolution with reproducible seeds. Explicit feedback gain limits, DC blocking and panic.
- Wave 5: optional lightweight neural synthesis trained off-device. Compare ARM CPU inference and other available accelerators against deadline, battery and heat; native deterministic DSP fallback. No cloud inference required.
- Wave 6: performance banks, robust MIDI learn, external clock divisions, channel mapping, program change bank selection, preset exchange and USB multichannel output where hardware supports it.

## Hardware acceptance

Set Zaquencer track channels to 1,2,3,4; Alpha type CC16 and Beta type CC17. Connect its DIN output to a class-compliant USB MIDI interface attached to a powered hub. Connect audio interface to hub and select USB audio via Android. Begin with mixer level down. Confirm notes, releases, all four algorithms, macro changes, chords, transport stop, USB removal/reconnect and thermal performance. Test both internal audio and USB. Stock Android only.
