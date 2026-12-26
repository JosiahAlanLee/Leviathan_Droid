# Leviathan Droid

A four-part synthesizer for stock Android, played from external MIDI. It was
built for use with a Zaquencer and needs no root. There is no tracker; for
that, see [Leviathan](https://github.com/JosiahAlanLee/Leviathan).

**Status: Wave 10.1, an instrument-runtime prototype at version 0.1.0.** Read
the device acceptance checks in the [design contract](docs/ROADMAP.md) before
using it live.

## What it does

- Four parts on MIDI channels 1 to 4, eight voices each.
- Seven engines: folded phase, FM, inharmonic additive, phase feedback,
  OTIS-inspired ROM scan, Twin scan and a programmable graph.
- An attack, decay, sustain and release envelope for each part, saved with the
  performance. **Envelope** on a part's panel opens it.
- Plays with the screen off, from a foreground playback service.
- Performance banks, MIDI learn, patch evolution, audio memory with granular
  playback, and a small learned spectrum source. Each is described in its
  wave note below.
- Optional [ByteBus LAN](docs/BYTEBUS_LAN.md), disabled by default.

## Build and install

There are no prebuilt downloads in this repository. CI uploads a debug APK as
an artifact on each run.

You need JDK 17, Android SDK 35, NDK 27.0.12077973, CMake 3.22.1 and Gradle
8.9. No Gradle wrapper is committed, so use an installed Gradle or open the
project in Android Studio.

```sh
gradle :app:assembleDebug
```

Install `app/build/outputs/apk/debug/app-debug.apk`. The app requires Android
9 (API 28) or newer and a device with MIDI support.

## Play it

1. Tap **Start instrument** to start the foreground playback service. The
   screen can then be turned off.
2. Hold a part's audition button to hear it without MIDI.
3. For a Zaquencer, set the tracks to MIDI channels 1 to 4 and the two
   modulation lanes to CC16 and CC17.
4. **Stop instrument**, or the notification's Stop action, releases audio and
   the wake lock.

Other controls:

- **Audio output:** select an explicit output to wait for that route if it is
  disconnected. The Android default follows system routing.
- **Tremolo:** CC18 sets beat-synchronized tremolo depth, zero by default.
  External MIDI Start or Continue plus clock enables it.
- **Saving:** incoming CCs update the UI. **Save performance** persists the
  current settings.
- **Panic:** clears scheduled events and voices.

## Guides

### Features, in the order they were added

| Wave | Adds | Guide |
| --- | --- | --- |
| 2 | Instrument runtime: foreground service, wake lock, audio focus | [WAVE2](docs/WAVE2.md) |
| 3 | Program editor, macro matrix, user frame WAV format | [WAVE3](docs/WAVE3.md) |
| 4 | Cross-part feedback, byte registers, deterministic generators, coupled performances (off by default) | [WAVE4](docs/WAVE4.md) |
| 5 | Neural spectrum graph source, custom LDN1 model import, workstation training tools | [WAVE5](docs/WAVE5.md) |
| 6 | Four 16-slot performance banks, MIDI learn, input channel mapping, optional remote recall, patch exchange, per-part tremolo divisions | [WAVE6](docs/WAVE6.md) |
| 7 | Four volatile two-second audio memories, granular playback, short-window spectral imprint | [WAVE7](docs/WAVE7.md) |
| 8 | Patch evolution: scoped mutations, morph and crossover, parent audition, explicit accept and restore | [WAVE8](docs/WAVE8.md) |
| 9 | Responsive one, two or four-column panel, live part scopes, matrix overview, quick banks, learned recurrent spectrum | [WAVE9](docs/WAVE9.md) |
| 10 | Hybrid Venom editor, ByteBus LAN | [HYBRID_VENOM](docs/HYBRID_VENOM.md) · [BYTEBUS_LAN](docs/BYTEBUS_LAN.md) |
| 10.1 | Manual MIDI disconnect, bounded LFO and fine-tuning coupling, service-safe editor restoration | [HYBRID_VENOM](docs/HYBRID_VENOM.md) · [NATIVE_CONCURRENCY](docs/NATIVE_CONCURRENCY.md) |

### Playing and setup

- [Pocket QWERTY instrument](docs/TYPING_KEYBOARD.md): play from a Bluetooth
  or USB keyboard.
- [Stereo mixer and channel diagnostics](docs/STEREO.md)
- [MIDI transport continuity](docs/TRANSPORT.md): local flush versus a real
  MIDI transport reset.
- [Offline performance and MIDI renderer](docs/OFFLINE_RENDER.md): render a
  saved performance and Standard MIDI File to deterministic stereo PCM16 WAV.

### Audio trouble

- [Runtime stabilization](docs/STABILIZATION.md): Bluetooth-aware
  compatibility mode, configurable and adaptive buffers, callback diagnostics.
- [USB audio diagnostics](docs/MBOX.md) (Wave 9.2): optimized native debug
  builds, PCM16 and float, sample rate, and an isolated reference tone.
- [Perfetto laboratory](docs/PERFETTO.md): record traces with
  `tools/record-perfetto.sh`.

### Design

- [Design contract and device acceptance checks](docs/ROADMAP.md)
- [Native concurrency boundary](docs/NATIVE_CONCURRENCY.md)

## Also in this repository

| Path | Contents |
| --- | --- |
| [venom-editor/](venom-editor/README.md) | A separate Android app, `org.leviathan.venom`, that edits an M-Audio Venom over MIDI. No audio path or network. Build with `gradle -p venom-editor :app:assembleDebug`. |
| [kernel/venom/](kernel/venom/README.md) | A source-only USB audio quirk backport for the Venom on Pixel 9 family kernels. Not a flashable kernel or an installer. |
| `tools/` | Spectral model training (`train_spectral.py`), single-cycle conversion (`cycles_to_csv.py`), offline performance/MIDI rendering (`render_performance.cpp`) and Perfetto recording. |

## Tests

The tests run on a workstation and need no Android device.

Every C++ test is a single file. This runs all of them:

```sh
for t in tests/*_test.cpp; do
  c++ -std=c++17 -O2 -Wall -Wextra -pthread "$t" -o "/tmp/ld-$(basename "$t" .cpp)" \
    && "/tmp/ld-$(basename "$t" .cpp)" || break
done
```

Each Java test compiles with the few source files it covers, for example:

```sh
javac -d /tmp/ld-java app/src/main/java/org/leviathan/droid/MidiParser.java tests/MidiParserTest.java \
  && java -cp /tmp/ld-java org.leviathan.droid.MidiParserTest
```

The full list of commands, including the source files each Java test needs
and the engine benchmark, is in
[.github/workflows/android.yml](.github/workflows/android.yml). CI runs that
list and builds the APK on every push. Three more workflows cover the Venom
editor, the kernel backport script and a privacy audit of the public history.

## License

Leviathan Droid is licensed under [BSD-3-Clause](LICENSE). Two parts carry
other terms:

- The OTIS ROM bank design is adapted from Leviathan. Its BSD-3-Clause license
  is included at `app/src/main/assets/Leviathan-LICENSE.txt` and ships in the
  APK.
- `kernel/venom/` holds a patch against the Linux kernel's
  `sound/usb/quirks.c`. The patch is a derivative of that file and is covered
  by the kernel's GPL-2.0 terms, not by the license above.
