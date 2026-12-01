# Leviathan Droid — Wave 10.1 / hybrid stabilization

Four-part external-MIDI synthesizer for stock Android and Zaquencer. This is an instrument-runtime prototype; see hardware acceptance before live use. No tracker or root. Optional ByteBus LAN is disabled by default.

Open this project in Android Studio with JDK 17, SDK 35, NDK 27.0.12077973, CMake 3.22.1 and Gradle 8.9. Build with installed Gradle: gradle :app:assembleDebug. Install app/build/outputs/apk/debug/app-debug.apk. No Gradle wrapper is committed yet.

Hold each part's audition button to test without MIDI. For Zaquencer, set tracks to MIDI channels 1–4 and the two modulation lanes to CC16/17. Seven engines: folded phase, FM, inharmonic additive, phase feedback, OTIS-inspired ROM scan, Twin scan and programmable graph. Eight voices per part. Tap Start instrument to start the foreground playback service. Screen can be turned off; Stop instrument or the notification Stop action releases audio and wake lock. Select an explicit audio output to wait for that route if disconnected; Android default follows system routing. CC18 sets beat-synchronized tremolo depth (zero by default); external MIDI Start/Continue plus clock enable it. Incoming CCs update the UI; Save performance persists the current settings. Panic clears scheduled events and voices.

See docs/WAVE3.md for the program editor, macro matrix, user frame WAV format and acceptance checks.

Wave 4: see docs/WAVE4.md for cross-part feedback, byte registers, deterministic generators and coupled performances. Coupling is off by default.

Wave 5 adds the Neural spectrum graph source, a factory-trained synthetic spectral decoder, custom LDN1 model import and workstation training tools. See docs/WAVE5.md.

Wave 6 adds four 16-slot performance banks, MIDI learn, input channel mapping, optional remote recall, patch exchange and per-part tremolo divisions. See docs/WAVE6.md.

Wave 7: four volatile two-second internal audio memories, granular playback and short-window spectral imprint. See docs/WAVE7.md.

Wave 8: deterministic patch evolution, scoped mutations, morph/crossover, parent audition, promotion and explicit accept/restore. See docs/WAVE8.md. No schema change.

Wave 9: responsive one/two/four-column instrument panel, live part scopes, matrix overview, quick banks and learned recurrent spectrum. See docs/WAVE9.md.

Stabilization: Bluetooth-aware shared compatibility mode, configurable/adaptive buffers, route names, mean/peak callback diagnostics, isolated host engine benchmark and interface scaling. See docs/STABILIZATION.md.

Host smoke tests:
- c++ -std=c++17 -O2 tests/memory_test.cpp -o /tmp/ld-memory && /tmp/ld-memory
- c++ -std=c++17 -O2 tests/neural_test.cpp -o /tmp/ld-neural && /tmp/ld-neural
- c++ -std=c++17 -O2 tests/coupling_test.cpp -o /tmp/ld-coupling && /tmp/ld-coupling
- c++ -std=c++17 -O2 tests/program_test.cpp -o /tmp/ld-program && /tmp/ld-program
- c++ -std=c++17 -O2 tests/runtime_test.cpp -o /tmp/ld-runtime && /tmp/ld-runtime
- c++ -std=c++17 -O2 tests/synth_test.cpp -o /tmp/ld-test && /tmp/ld-test
- javac -d /tmp/ld-java app/src/main/java/org/leviathan/droid/MidiParser.java tests/MidiParserTest.java && java -cp /tmp/ld-java org.leviathan.droid.MidiParserTest

See docs/ROADMAP.md for design decisions and device acceptance checks.

Transport continuity fix: [docs/TRANSPORT.md](docs/TRANSPORT.md) documents local flush versus real MIDI transport reset and mid-song recall regression tests.

Wave 9.2: optimized native debug builds and USB PCM16/float, sample-rate and isolated reference-tone diagnostics. See [docs/MBOX.md](docs/MBOX.md).

Wave 10 / 10.1: [hybrid Venom editor](docs/HYBRID_VENOM.md), [USB quirk backport](kernel/venom/README.md) and [ByteBus LAN](docs/BYTEBUS_LAN.md). Manual MIDI disconnect, bounded LFO/fine-tuning coupling and service-safe editor restoration.
