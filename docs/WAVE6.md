# Wave 6 — Performance instrument

Existing seven engine IDs, graph source IDs, neural decoder, foreground runtime and default channels/CCs remain unchanged. Schema 4 adds one per-part parameter for tremolo period. No Internet permission.

## Banks and patch exchange

Four banks with sixteen slots each (64 total), initially empty. Store captures all four parts including macros, coupling, seeds, graph, neural mix and tremolo period. Recall replaces all part settings, resets pitch bend to center and clears held notes and queued events by restarting running audio. Clock and dynamics reacquire. UI requires confirmation for recall, overwrite and import. Current performance save remains independent of slots. Slots persist in app-private preferences. Remote recall is not gapless and may take time to reopen AAudio; do not use during a sustained note. No automatic note replay.

LDP1 portable single-performance file: magic LDP1, one schema byte, one parameter-count byte, four consecutive part arrays of unsigned bytes, CRC32 little-endian of preceding bytes. Schema 4 count 38, total 162 bytes. Bounded parser accepts known earlier append-only schemas (1/25, 2/36, 3/37), fills appended defaults, rejects invalid ranges, unknown versions, wrong length/checksum. Export/import via Android file picker. Custom WAV bank and LDN1 decoder are shared external assets, NOT embedded in LDP1: transfer separately and import them for matching sound. Device routes, MIDI assignments, pitch bend and transient state are not part of patch exchange. No bulk bank file or slot naming yet.

## MIDI routing

Each of four parts can listen to any of 16 MIDI channels or Off. Duplicate channel assignments layer parts intentionally. Touch audition and UI still address native parts directly, even when external MIDI is off. Channel change clears voices/queued MIDI to avoid stuck notes. Fixed native destinations: Alpha CC16, Beta CC17, tremolo depth CC18, level CC7; user-facing mappings independent per part and stored globally. Learn one destination, send a CC on that part's configured channel within 15 seconds. Learned CC consumed without changing any sounding parameter; duplicate assignment in same part rejected. Channel mode/safety messages CC120/121/123 retain semantics; bank, RPN/NRPN and data entry controls cannot be learned. CC64 (sustain pedal) holds released notes per part, unless it is learned as a control. Other unassigned CCs ignored. No pickup/soft takeover or arbitrary parameter learn yet. Default mapping reset per part.

Optional remote control reserves all MIDI channel 16 traffic; disabled by default. Channel 16 CC0 values 0–3 select banks 1–4. Program Change values 0–15 recall corresponding slots. CC32 ignored (only LSB 0 supported conceptually). Out-of-range/empty slot ignored. Other channels retain engine Program Change modulo 7. Incoming recall posts to service main thread (not audio or MIDI callback), coalesces pending requests, suppresses intervening external channel voice messages until recall completes; this can lose notes. UI panic and disconnect invalidate pending recalls. Real-time transport continues through normal dispatch; restart reacquires clock. Channel 16 can be used as an ordinary part input when remote mode off.

## Clock

Tremolo period per part: four beats, two beats, one beat (legacy default), half beat or quarter beat. Based on 24 PPQN clock and Song Position, resets on Start and resumes on Continue as existing transport semantics permit. Missing clock or Stop restores unity. Existing independent register clock divisions unchanged. No internal note sequencer. No changes to existing coupling beat LFO (still one beat).

## Hardware acceptance

1. Verify upgrade retains Wave 5 patch, WAV/model assets, and external routing.
2. Store contrasting performances in bank 1 slot 1 and bank 4 slot 16; recall after app restart. Export/import with a custom waveform/model separately, corrupt file rejection, current settings preserved on failure.
3. Map MIDI part 1 to channel 10, part 2 also channel 10, disable part 3. Verify layering, note release, safety CCs, direct audition. Learn CC74 to Alpha, reject duplicate, verify external CC16 no longer controls it, reset. Test persisted mappings after screen-off/restart.
4. Enable remote recall; CC0=3 + PC15 on ch16 recalls bank4 slot16. Test empty slots, fast consecutive recalls, panic/disconnect, and remote disabled behavior. Measure recall interruption; not promised gapless.
5. Verify tremolo periods at 60/120/180 BPM, SPP, stop/continue, missing clock. Confirm existing register division behavior.
6. Run neural and coupled patches under 32-voice load, record callback peak, xruns, missed budgets and thermal status on real Pixel/hub. Confirm screen-off operation and route recovery.

Host tests cover format bounds, corruption, schema migration, all 64 distinct keys, input mapping/layering/learning conflicts, safety CC translation and clock division math. Android service/UI and physical MIDI/USB behavior require device testing. USB output remains stereo; actual multichannel interface negotiation and channel routing deferred pending physical interface capability and route tests.


**Transport continuity correction (PR after Wave 7):** Local panic/flush and stream reopen no longer reset external transport intent. Tempo and beat position are retained/reacquired from the received MIDI journal; actual Stop/System Reset still stop transport. See [TRANSPORT.md](TRANSPORT.md) for current behavior and limitations. This supersedes earlier statements about clock reset on local operations.
