# Venom / Editor — Wave 1

Independent stock Android application org.leviathan.venom. No audio path, root, network, or changes to Leviathan Droid's app. Build with JDK 17, Gradle 8.9 and Android SDK 35: gradle -p venom-editor :app:assembleDebug. CI builds the APK and protocol tests separately.

## Physical setup
Turn the Venom on using its own power supply and select Single mode. Connect its DIN IN and OUT to the USB/DIN adapter (CME U4MIDI or other bidirectional interface) using both directions, or try direct USB MIDI if Android enumerates it. In the editor choose To Venom (Android device input port) and From Venom (Android device output port). A port already owned exclusively by another app may be unavailable; close Leviathan if needed. Avoid MIDI loops. Read current, check name and checksum, then Arm writes. Move one cutoff or resonance control at a time and read back. Sliders send on release to avoid flooding MIDI. Current buffer writes only; no permanent bank writes or factory reset command. Saving patches to permanent hardware memory is deliberately manual via the Venom panel. If receive fails, inspect MIDI log; no guessed patch data is sent.

## Scope
Single program editor covers oscillator wave indices/tune/levels, FM/ring, boost, analog/USB input routing, 14-bit cutoff, resonance, channel levels, three five-stage envelopes, three LFOs, 16 modulation routes and selected insert/aux effects. Raw numeric IDs for wave/LFO and modulation choices in this first wave; no claim of complete Vyzex replacement yet. Values above conservative documented bounds display raw until deliberately edited. Read valid current-buffer SysEx only (239 bytes, 198 decoded bytes). Bank dumps have a distinct 240-byte layout and are rejected. Data pack/checksum preserves unknown/reserved bytes from received patches. Export/import current-buffer .syx via Android document picker; offline edits never send automatically. Explicit whole-buffer send and restore last read use edit buffer only; full write acknowledgement not yet implemented, read back to verify. Hardware knobs are not tracked live; re-read when changed. App rotation disconnects MIDI and locks writes; local patch snapshot retained. No auto reconnect yet. Device ID request defaults to 127, follows received ID for subsequent edits.

## Protocol provenance
Original independent implementation from M-Audio Venom User Guide Appendix B, pp.86–101: https://venom-synth.com/installers/files/manuals/M-Audio-Venom-Manual-English.pdf .
Cross-checked practical current-buffer size, separate bank layout, destination-ID gap and cancel handshake workaround against Edisyn's MAudioVenom.java: https://github.com/eclab/edisyn/blob/master/edisyn/synth/maudiovenom/MAudioVenom.java .
No Edisyn source copied. No Vyzex binary dependency. No device testing yet. Cancel after validated requested dump is a documented practical Edisyn workaround for repeated ACK-triggered retransmission; actual firmware behavior needs confirmation. No bank restore or bulk firmware commands.

## Next
Hardware verify read/parameter/write-back, named waveform and modulation choices, all effect and flag controls, Multi/part/global/pattern editing, bank librarian, safe permanent save, patch evolution. USB audio kernel/userspace driver work separate.
