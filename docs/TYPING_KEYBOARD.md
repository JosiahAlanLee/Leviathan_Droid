# Pocket QWERTY instrument

Pair a Bluetooth or USB HID keyboard in Android settings. Start Leviathan Droid audio, then tap Keys OFF in the toolbar to arm the keyboard. The button shows the destination part and base octave. Tap again or press Esc to disable. In Instrument tools → QWERTY MIDI keyboard settings, select the internal part, base octave (C0–C7), and fixed velocity (1–127). Defaults: Part 1, C4 (MIDI 60), velocity 100. Mode and settings reset on activity recreation; no background key capture.

## Layout (default octave)
| Row | White keys | Black keys |
| --- | --- | --- |
| Lower | Z X C V B N M , . / | S D G H J L ; |
| Upper | Q W E R T Y U I O P | 2 3 5 6 7 9 0 |

Z=C4, Q=C5; both rows ascend chromatically using black keys above the white keys. The lower row extends through E5 and the upper row through E6. Minus/equals shift octave down/up; F1–F4 select parts (keyboard Fn behavior varies). Changing pitch or part releases held notes first. Hardware repeat never retriggers a note. Overlapping pitches from two keys share one note gate. Each part retains its existing eight-voice limit. Reserve the selected part for this keyboard: external MIDI and touch audition on the same pitch share the synth's note-off semantics. No system-wide virtual MIDI device or external MIDI output is added.

## Device acceptance
- Start playback, enable Keys, play scales and chords on both rows; check both audio channels. Compare Bluetooth HID to wired HID if available. Bluetooth audio is separate from keyboard latency.
- Hold Z through OS autorepeat; release; ensure silence after envelope release. Hold comma and Q, release one, then the other. Play on two keyboards if available.
- Change octave/part, open a dialog, switch apps, lock screen, unplug or turn off the keyboard while holding a chord; notes should release. OS disconnect notification latency varies. Press Panic if needed.
- Verify shortcuts, toggle off, normal navigation, text entry and external MIDI. No new permissions or audio callback work.
- Actual chord rollover, latency and some punctuation/function keys depend on keyboard firmware and Android's physical layout; test the Samsers directly. Audio interface distortion is not addressed by this feature.
