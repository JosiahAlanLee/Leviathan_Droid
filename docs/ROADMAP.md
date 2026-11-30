# Design contract

Wave 1: foreground prototype. Stock Android, four parts on channels 1–4, eight voices each, four selectable oscillator algorithms, CC16 Alpha and CC17 Beta, CC7 level, program change modulo four, pitch bend ±2 semitones. MIDI Stop and Reset silence every part. No sequencer. Android MidiManager and native AAudio shared low-latency callback; actual stream rate, no audio callback locks or allocations. Event timing is block-quantized; realtime clock is parsed but not yet used for tempo. UI sliders persist local edits, not incoming CCs; changes from the BCR do not yet update sliders. Audio stops when Activity leaves foreground; reconnect MIDI automatically to first USB output, audio reconnection manually. USB route follows Android default. Unverified physical device latency/thermals. No Leviathan DSP imported yet.

## Next gates

- Wave 2: foreground media playback service, audio route selection and reconnect, wake management, timestamped MIDI scheduler and clock modulation implemented. Hardware validation pending; see docs/WAVE2.md. No root. No Internet permission.
- Wave 3: versioned program controls, four macro routes per part, OTIS-inspired mipmapped ROM scan, twin scan, three-stage programmable graph, user frame WAV import and voice-steal transition. Adaptation rather than full Rust rack import; hardware validation pending. See docs/WAVE3.md.
- Wave 4: fixed 64-sample causal inter-part feedback, bipolar audio/control routes, clocked byte registers, seeded logistic/random generators, coupled phase and damped resonator lattice sources, three deterministic performances. Granular spectral memory and generative patch evolution deferred; see docs/WAVE4.md.
- Wave 5: offline 4D-latent neural spectral decoder, factory synthetic training, strict custom weight import, CPU-native harmonic rendering and callback deadline telemetry. GPU trainer provided; actual ARM timing and neural audio corpus experiments pending. See docs/WAVE5.md.
- Wave 6: 64 performance slots, MIDI learn, per-part input channel/layer/off, opt-in channel 16 Bank Select + Program Change, portable checksummed patch exchange, per-part tremolo clock divisions. USB multichannel output deferred pending hardware validation. See docs/WAVE6.md.

## Hardware acceptance

Set Zaquencer track channels to 1,2,3,4; Alpha type CC16 and Beta type CC17. Connect its DIN output to a class-compliant USB MIDI interface attached to a powered hub. Connect audio interface to hub and select USB audio via Android. Begin with mixer level down. Confirm notes, releases, all four algorithms, macro changes, chords, transport stop, USB removal/reconnect and thermal performance. Test both internal audio and USB. Stock Android only.

- Wave 7: internal capture, two-grain playback, eight-harmonic spectral imprint, bounded recursive capture and diagnostics. See docs/WAVE7.md. Future: patch evolution, recurrent neural dynamics, multichannel/external audio.

- Wave 8: seeded patch evolution, scoped profiles, six children per generation, grouped crossover, discrete morph previews, protected original and explicit acceptance. See docs/WAVE8.md. Wave 9 recurrent learned modulation remains next.

- Wave 9: responsive desktop/portrait panel and lightweight recurrent learned spectral control. Wave 10 external audio and USB multichannel remain dependent on hardware tests.

- Wave 9.1: route and buffer stabilization, diagnostic/profiling tools and UI scaling; hardware gate before Wave 10. See docs/STABILIZATION.md.
