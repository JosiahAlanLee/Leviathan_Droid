# Wave 3 — Programmable DSP

Adaptation of the OTIS ROM bank design in Leviathan (BSD-3-Clause license included in source and APK assets). Not a bit-identical port, OTIS/OT2 hardware emulation or full tracker VAST rack. Wave 1 engines remain IDs 0–3; new IDs 4–6. Program Change now maps modulo 7 (old modulo 4 above ID 3 intentionally changed). Engine changes apply to newly triggered notes; graph topology/table changes apply live. Short residual decay masks voice-steal discontinuities, not a full dual-voice crossfade.

- ROM scan: X=frame position; table 0–8. Y/Z/W unused.
- Twin scan: X=frame; Y=blend; Z=secondary ratio 1–4; W=secondary frame offset. Secondary bank is next bank modulo 9.
- Graph: sine/BLEP saw/ROM/FM source; bypass/fold/ring/saturation shaper; bypass/TPT low/band/high filter. X=ROM frame/FM index and cutoff; Y=drive; Z=aux ratio; W=resonance. Source and cutoff share X intentionally. 64 combinations. Nonlinear shapes and old engines not fully anti-aliased. Filter coefficient recalculated every 16 samples per part.
- ROM: eight generated banks plus one user bank, 16 frames x 128 samples, phase/frame interpolation, five harmonic-limited levels. Discrete mip changes at pitch boundaries. User DFT retains first 16 harmonics, not raw PCM playback. Empty user bank is a sine.
- Two routes per Alpha/Beta. Each contributes a linear interpolation from start to end to X/Y/Z/W or Off. Contributions add to base, clamp to [0,1], then smooth. Reverse endpoints invert. Defaults Alpha->X and Beta->Y direct; X/Y base zero, Z/W 64/127. CC16/17/18/7 unchanged.
- Program parameters persist under schema 1; previous performance keys migrate. Editor changes are live; Save performance persists. No patch bank exchange.

## WAV import
Android file picker: mono RIFF WAV, PCM signed 16-bit, exactly 2048 samples arranged as 16 consecutive 128-sample cycles. Sample rate is metadata; note pitch sets playback. Input limited to 64 KiB. Import persists one shared user bank in private storage and restarts running audio (notes clear, clock reacquires). Preprocessing off callback but on service main thread. Select User frames table 8. No storage/network permission.

## Acceptance
Test seven engines using touch audition without MIDI. Graph: ROM source, fold, lowpass; change X/Y/Z/W; reverse Alpha route; save and reopen. Import a 16-frame WAV, select user bank and scan Alpha. Run all 64 topologies and 32 voices, levels low. Verify MIDI, screen-off and USB once hardware arrives. Host tests exercise engines, graph combinations, matrix, frame interpolation and WAV parser. Device CPU/thermal and latency unknown. OT2 loop modes, full VAST DSP, fully click-free transitions, patch exchange, cross-part feedback and neural inference deferred.
