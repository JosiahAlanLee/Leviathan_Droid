# Claude conservatism audit: Leviathan_Droid

Date: 2026-12-21

## Scope

Pattern-based review of selected Claude-touched Android service, audio-policy, concurrency, transport, and stabilization material. This was not exhaustive. Recommendations only; no source files were changed.

## Findings

### Simplification candidate: distinguish absent frames from corrupt frames

[SynthService.java](https://github.com/JosiahAlanLee/Leviathan_Droid/blob/8dd15d2aa3df6daa00e77b3f9e00410648e6743c/app/src/main/java/org/leviathan/droid/SynthService.java), lines 105-115, ignores every `IOException` while reading the user frame file. Distinguish a missing file from corruption or an unreadable stored frame, and surface invalid stored data instead of treating every failure as absence.

### Intentional safeguards to keep

- The model factory fallback is reported through `modelState`; keeping that visible fallback is preferable to hiding it.
- [AudioPolicy.java](https://github.com/JosiahAlanLee/Leviathan_Droid/blob/8dd15d2aa3df6daa00e77b3f9e00410648e6743c/app/src/main/java/org/leviathan/droid/AudioPolicy.java), lines 15-19, bounds buffer growth. Lines 280-285 retry for compatibility without substituting a different device when the user explicitly selected one.
- Native generation and overflow recovery, plus the snapshot-mailbox checks described in [NATIVE_CONCURRENCY.md](https://github.com/JosiahAlanLee/Leviathan_Droid/blob/8dd15d2aa3df6daa00e77b3f9e00410648e6743c/docs/NATIVE_CONCURRENCY.md), protect audio continuity and cross-thread state. Do not remove them as generic defensive coding.

### Direct-prose opportunity: consolidate repeated evidence caveats

[STABILIZATION.md](https://github.com/JosiahAlanLee/Leviathan_Droid/blob/8dd15d2aa3df6daa00e77b3f9e00410648e6743c/docs/STABILIZATION.md) repeats evidence caveats. Consolidate only the duplicates, while preserving device-specific results and the limits of each test.

## Verification

Documentation-only report. No Android build, device test, or other test suite was run, and no source file was changed.
