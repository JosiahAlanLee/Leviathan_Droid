# Venom USB audio backport (Pixel 9 family / Android common 6.1)

Source-only experiment; **not a flashable kernel, APK, driver binary or automatic installer**.
The two changes originate in Linux commits
[b3be0e5bed8ab9adbf127a3eee3806e61190ec14](https://github.com/torvalds/linux/commit/b3be0e5bed8ab9adbf127a3eee3806e61190ec14)
and [4c0ec35e011309bd7091053ad5bbc01420967a66](https://github.com/torvalds/linux/commit/4c0ec35e011309bd7091053ad5bbc01420967a66),
both authored by Federico Valentín Andrade and signed off by the author and Takashi Iwai. All 24 added lines match upstream exactly; the first hunk context is adapted to Android common 6.1 (Fast Track C600 anchor rather than Fast Track Ultra). The supplied mail bundle had a placeholder author; the replacement is a plain reviewed diff, not a fabricated author commit. Preserve upstream attribution when committing your backport.

The device hangs on sample-rate and mixer GET_CUR requests. The first quirk skips the rate query and disables autosuspend; the second bypasses mixer discovery on interface 0 while keeping standard audio on 1 and 2 and MIDI on 3. This is a targeted USB ID 0763:2084 fix, not a guarantee that Android's audio policy will expose the device after ALSA registration.

## Usage (run from Leviathan_Droid)

    python3 kernel/venom/apply_venom_quirks.py --repo /path/to/caimito --check
    python3 kernel/venom/apply_venom_quirks.py --repo /path/to/caimito --no-commit
    python3 kernel/venom/apply_venom_quirks.py --repo /path/to/caimito --verify

The root can be the kernel Git repo, or a workspace containing aosp/ or common/. Exactly one matching tree must exist. --check reports either VERIFIED (already present) or APPLICABLE (not installed); --verify returns nonzero unless both reviewed entries are present. Apply is intentionally unstaged by default; unlike the original script it never stages or commits anything. It refuses dirty repositories, in-progress Git operations, unexpected patch content, ambiguous/partial/duplicate entries, and incompatible context. If a tree already contains one exact fix, only the missing hunk is applied. No fuzzy insertion. Source verification ignores ordinary comments and whitespace, but is deliberately conservative about alternate implementations and conditional compilation. This is textual source verification, not a C compiler or proof of runtime behavior.

After application inspect git diff --check and git diff. Commit only the two reviewed files yourself, recording upstream hashes and attribution. If post-apply validation fails, inspect the unstaged changes; no automatic reset or destructive cleanup.

## Build and runtime gates

- Identify the exact installed device, fingerprint, SPL, kernel version and corresponding pinned manifest. Do not infer compatibility from a 6.1.x version number alone. Save the original kernel/build configuration and factory recovery images.
- Google documents caimito for Pixel 9 (tokay), 9 Pro (caiman), and 9 Pro XL (komodo). See https://source.android.com/docs/setup/build/building-pixel-kernels . The actual branch must match the installed platform, not simply the latest available branch.
- In a matching production workspace run BUILD_AOSP_KERNEL=1 ./build_caimito.sh to force local GKI sources instead of prebuilt GKI. Verify the resulting USB audio module or built-in code came from the patched source and that matching kernel/module/ABI artifacts are present. Build command can vary by manifest. Do not flash a lone image or mix arbitrary modules; follow Google's instructions for the exact device.
- Unlocking/verification changes may wipe data and weaken verified boot. A compatible factory recovery path and backup are prerequisites. No flash commands are automated or included.
- On stock firmware collect adb shell uname -a, adb shell getprop ro.build.fingerprint, adb shell getprop ro.build.version.security_patch, adb shell getprop ro.product.device; compare to the custom build. Check dumpsys usb, cat /proc/asound/cards and dumpsys audio where permissions allow. Verify the Venom is powered and reconnect/power-cycle it after a failed probe. Record registration time, timeout logs if readable, playback at 44.1 kHz, stereo, MIDI input/output, disconnect/reconnect and suspend/resume. Test a known-good DAC first. Avoid excessive headphone gain during tests.

## Verification

    python3 kernel/venom/test_apply_venom_quirks.py

CI exercises temporary Git repos using exact hunk contexts and deliberately malformed entries. It does not compile an Android kernel, test a Pixel, or prove inclusion in any particular 6.1.193 release. Independently checked Android common android14-6.1 source contexts via repository mirror, but no complete caimito checkout or physical device was available.

An external Wave 10 review supplied with the patch reported an applicability check against the November Pixel kernel revision 8d0115b07367 (6.1.172). We could not retrieve that exact source revision independently. This is a reported test result, not a verified kernel/firmware support claim; no device serial or build fingerprint is required in the public repository. Confirm both quirk entries against the exact installed source and test USB enumeration before flashing anything.

## License

The patch modifies the Linux kernel's `sound/usb/quirks.c` and is covered by the kernel's GPL-2.0 terms for that file, not by the BSD-3-Clause license at the root of this repository.
