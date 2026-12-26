# Offline performance and MIDI renderer

`tools/render_performance.cpp` renders a saved four-part performance and a
Standard MIDI File to a deterministic stereo PCM16 WAV on a workstation. It uses
the same header-only `ld::Synth` as the Android app; it does not duplicate the
oscillators in a script and does not need Android, an audio device, or a network.

## Build and run

From the repository root, with a C++17 compiler:

```sh
c++ -std=c++17 -O2 -Wall -Wextra -Werror tools/render_performance.cpp \
  -o /tmp/leviathan-render
/tmp/leviathan-render performance.ldp input.mid output.wav \
  --rate 48000 --tail 2
```

The default rate is 48000 Hz and the default tail is two seconds after the last
rendered channel or realtime event. Rates from 8000 through 192000 Hz and tails
from 0 through 120 seconds are accepted. The complete render is limited to two
minutes, input MIDI files to 16 MiB, and legacy performance files to 202 bytes.
The output path must differ from both input paths.

Run the host tests with:

```sh
c++ -std=c++17 -O2 -Wall -Wextra -Werror tests/offline_render_test.cpp \
  -o /tmp/leviathan-offline-test && /tmp/leviathan-offline-test
```

## Supported input and timing

- Data-only LDP1 schemas 1 through 6 and 8 are checksum- and range-checked.
  Missing append-only fields receive current defaults. Schema 8 appends attack,
  decay, sustain and release, whose defaults give the envelope older files were
  made with. Schema 7 and 9 hybrid Venom sidecars are rejected rather than partially interpreted.
- SMF format 0 and 1 use PPQN division, merged track ordering, tempo meta events,
  running status, channel messages, SysEx skipping, and realtime messages.
  SMPTE division and malformed or trailing data are rejected.
- Saved engine, macro, tremolo, level, and advanced parameter values are applied
  in the same order as `SynthService.openAudio()`. Notes, Note Off/On velocity
  zero, CC, Program Change, pitch bend, transport, and clock messages then pass
  through the native event path at their converted sample frames. Rendering
  splits blocks at event boundaries instead of quantizing events to a fixed
  buffer size.
- WAV output is canonical RIFF/WAVE, two channels, 16-bit integer PCM, with
  sizes stored little-endian. Identical inputs and options produce identical
  bytes on the same native code and standard-library implementation.

## Deliberate limits

MIDI input channels 1–4 address the four native parts directly. Android input
routing, learned CC assignments, remote bank recall, performance slots, pitch
bend state outside the MIDI file, and UI audition state are not read from private
app preferences. External user-frame WAVs, custom LDN1 models, captured audio
memories, Venom hardware patches, and ByteBus peers must be supplied separately
to the app; this tool uses factory ROM/model data and empty memories.

This is an offline preview and regression tool, not a bit-identical recording of
a particular device. Device routing, external assets, Android scheduler timing,
and analog output are outside its scope. Listen before using a render in a mix.
