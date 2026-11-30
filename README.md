# Leviathan Droid — Wave 1

Four-part external-MIDI synthesizer for stock Android and Zaquencer. This is a first native audio prototype, not a tested release. No tracker, network or root.

Open this project in Android Studio with JDK 17, SDK 35, NDK 27.0.12077973, CMake 3.22.1 and Gradle 8.9. Build with installed Gradle: gradle :app:assembleDebug. Install app/build/outputs/apk/debug/app-debug.apk. No Gradle wrapper is committed yet.

Hold each part's audition button to test without MIDI. For Zaquencer, set tracks to MIDI channels 1–4 and the two modulation lanes to CC16/17. Four selectable engines: folded phase, FM, inharmonic additive and phase feedback. Eight voices per part. Internal or USB audio according to Android's current default route. Start audio again after an audio disconnect or backgrounding. Panic sends all-sound reset. No clock sync or screen-off service yet.

Host smoke tests:
- c++ -std=c++17 -O2 tests/synth_test.cpp -o /tmp/ld-test && /tmp/ld-test
- javac -d /tmp/ld-java app/src/main/java/org/leviathan/droid/MidiParser.java tests/MidiParserTest.java && java -cp /tmp/ld-java org.leviathan.droid.MidiParserTest

See docs/ROADMAP.md for design decisions and device acceptance checks.
