#!/usr/bin/env python3
"""Fail-closed source-only backport for the M-Audio Venom (0763:2084).
No flash, kernel build, root, network or automatic git commit.
"""
from __future__ import annotations

import argparse
from pathlib import Path
import re
import subprocess
import sys

PATCH_NAME = "maudio-venom-0763-2084-gs-caimito-6.1.patch"
PATHS = ("sound/usb/quirks.c", "sound/usb/quirks-table.h")
UPSTREAM = (
    "b3be0e5bed8ab9adbf127a3eee3806e61190ec14",
    "4c0ec35e011309bd7091053ad5bbc01420967a66",
)
C_PATCH = "diff --git a/sound/usb/quirks.c b/sound/usb/quirks.c\n--- a/sound/usb/quirks.c\n+++ b/sound/usb/quirks.c\n@@ -2127,6 +2127,8 @@ static const struct usb_audio_quirk_flags_table quirk_flags_table[] = {\n \t\t   QUIRK_FLAG_GENERIC_IMPLICIT_FB),\n \tDEVICE_FLG(0x0763, 0x2031, /* M-Audio Fast Track C600 */\n \t\t   QUIRK_FLAG_GENERIC_IMPLICIT_FB),\n+\tDEVICE_FLG(0x0763, 0x2084, /* M-Audio Venom */\n+\t\t   QUIRK_FLAG_GET_SAMPLE_RATE | QUIRK_FLAG_DISABLE_AUTOSUSPEND),\n \tDEVICE_FLG(0x07fd, 0x000b, /* MOTU M Series 2nd hardware revision */\n \t\t   QUIRK_FLAG_CTL_MSG_DELAY_1M),\n \tDEVICE_FLG(0x08bb, 0x2702, /* LineX FM Transmitter */\n"
H_PATCH = "diff --git a/sound/usb/quirks-table.h b/sound/usb/quirks-table.h\n--- a/sound/usb/quirks-table.h\n+++ b/sound/usb/quirks-table.h\n@@ -1800,6 +1800,28 @@ YAMAHA_DEVICE(0x7010, \"UB99\"),\n \t\t}\n \t}\n },\n+{\n+\t/*\n+\t * M-Audio Venom\n+\t *\n+\t * The AudioControl interface times out on every GET_CUR request,\n+\t * which adds around 47 seconds to the card registration and\n+\t * freezes the device, blocking streaming.\n+\t * Using an explicit composite quirk to skip the mixer entirely.\n+\t */\n+\tUSB_DEVICE_VENDOR_SPEC(0x0763, 0x2084),\n+\tQUIRK_DRIVER_INFO {\n+\t\t.vendor_name = \"M-Audio\",\n+\t\t.product_name = \"Venom\",\n+\t\tQUIRK_DATA_COMPOSITE {\n+\t\t\t{ QUIRK_DATA_IGNORE(0) },\n+\t\t\t{ QUIRK_DATA_STANDARD_AUDIO(1) },\n+\t\t\t{ QUIRK_DATA_STANDARD_AUDIO(2) },\n+\t\t\t{ QUIRK_DATA_STANDARD_MIDI(3) },\n+\t\t\tQUIRK_COMPOSITE_END\n+\t\t}\n+\t}\n+},\n \n /* Casio devices */\n {\n"

PATCHES = (C_PATCH, H_PATCH)
ID = ("0x0763", ",", "0x2084")

# Tokenize strings as units and discard comments, rather than searching text.
LEX = re.compile(r'/\*[\s\S]*?\*/|//[^\n]*|"(?:\\.|[^"\\])*"|\'(?:\\.|[^\'\\])*\'|[A-Za-z_]\w*|0[xX][0-9a-fA-F]+|\d+|[^\s]')
def tokens(text):
    out = []
    for m in LEX.finditer(text):
        word = m.group()
        if word.startswith(("/*", "//")):
            continue
        out.append(word.lower() if word.startswith(("0x", "0X")) else word)
    return tuple(out)

def count(haystack, needle):
    return sum(haystack[i:i+len(needle)] == needle for i in range(len(haystack)-len(needle)+1))

def added(diff):
    return "\n".join(line[1:] for line in diff.splitlines()
                     if line.startswith("+") and not line.startswith("+++"))

def state(source, index):
    t = tokens(source)
    expected = tokens(added(PATCHES[index]))
    occurrences = count(t, ID)
    if not occurrences:
        return "missing"
    if occurrences != 1 or count(t, expected) != 1:
        return "conflict"
    # Reject an exact match outside the actual quirk flag table.
    if index == 0:
        marker = tokens("static const struct usb_audio_quirk_flags_table quirk_flags_table[] = {")
        starts = [i for i in range(len(t)) if t[i:i+len(marker)] == marker]
        if len(starts) != 1:
            return "conflict"
        start = starts[0]+len(marker)
        depth = 1
        end = start
        while end < len(t) and depth:
            depth += (t[end] == "{") - (t[end] == "}")
            end += 1
        if depth or count(t[start:end-1], expected) != 1:
            return "conflict"
    # Preprocessor conditionals cannot be evaluated safely without the target
    # config. Refuse a matching entry inside a conditional rather than claiming
    # that compiled code is present. Strip comments while keeping line breaks.
    def uncomment(m):
        s = m.group()
        return ("\n"*s.count("\n")+" ") if s.startswith(("/*", "//")) else s
    clean = LEX.sub(uncomment, source)
    depth = 0
    for line in clean.splitlines():
        directive = re.match(r"\s*#\s*(if|ifdef|ifndef|endif)\b", line)
        if directive:
            depth += -1 if directive.group(1) == "endif" else 1
        if re.search(r"\b0[xX]0763\s*,\s*0[xX]2084\b", line, re.I) and depth:
            return "conflict"
    return "present"

def git(root, *args, data=None):
    return subprocess.run(["git", "-C", str(root), *args], input=data,
                          text=True, capture_output=True, check=True).stdout

def kernel_root(base):
    candidates = [p.resolve() for p in (base, base/"aosp", base/"common")
                  if all((p/f).is_file() for f in PATHS)]
    candidates = list(dict.fromkeys(candidates))
    if len(candidates) != 1:
        raise ValueError("Expected exactly one kernel tree under --repo, ./aosp or ./common")
    root = candidates[0]
    if Path(git(root, "rev-parse", "--show-toplevel").strip()).resolve() != root:
        raise ValueError("Kernel tree must be its own Git repository")
    for f in PATHS:
        if (root/f).is_symlink() or (root/f).resolve() != root/f:
            raise ValueError("Refusing symlinked kernel source: "+f)
        git(root, "ls-files", "--error-unmatch", "--", f)
    return root

def read_sources(root):
    return [(root/f).read_text(encoding="utf-8") for f in PATHS]

def main(argv=None):
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("--repo", type=Path, default=Path("."))
    p.add_argument("--patch", type=Path, default=Path(__file__).with_name(PATCH_NAME),
                   help="Reviewed plain diff; alternate path must be byte-identical")
    mode = p.add_mutually_exclusive_group()
    mode.add_argument("--check", action="store_true", help="Read-only: verify or test applicability")
    mode.add_argument("--verify", action="store_true", help="Read-only: require both fixes present")
    mode.add_argument("--no-commit", action="store_true", help="Apply only (default)")
    args = p.parse_args(argv)
    try:
        root = kernel_root(args.repo)
        if args.patch.read_bytes() != "".join(PATCHES).encode("utf-8"):
            raise ValueError("Patch is not the reviewed backport; refusing")
        sources = read_sources(root)
        states = [state(s, i) for i,s in enumerate(sources)]
        print("Kernel tree:", root)
        for path, s in zip(PATHS, states):
            print(path+":", s.upper())
        if "conflict" in states:
            raise ValueError("Partial, conflicting, conditional or duplicate device entry; review manually")
        if states == ["present","present"]:
            print("VERIFIED: both reviewed source entries present")
            return 0
        if args.verify:
            print("NOT INSTALLED: one or both entries missing", file=sys.stderr)
            return 1
        pending = "".join(PATCHES[i] for i,s in enumerate(states) if s == "missing")
        # Check only absent hunks; git apply is atomic across files without --reject.
        git(root, "apply", "--check", "-", data=pending)
        if args.check:
            print("APPLICABLE (not installed): missing hunks pass git apply --check")
            return 0
        # Refuse all tracked/staged and untracked edits; never stage or commit.
        if git(root, "status", "--porcelain", "--untracked-files=all"):
            raise ValueError("Dirty kernel repository; commit/stash changes first")
        for operation in ("rebase-apply", "rebase-merge", "MERGE_HEAD", "CHERRY_PICK_HEAD", "REVERT_HEAD", "sequencer"):
            path = Path(git(root, "rev-parse", "--git-path", operation).strip())
            if not path.is_absolute():
                path = root/path
            if path.exists():
                raise ValueError("Git operation in progress: "+operation)
        if read_sources(root) != sources:
            raise ValueError("Kernel sources changed during preflight")
        git(root, "apply", "-", data=pending)
        after = read_sources(root)
        if [state(s,i) for i,s in enumerate(after)] != ["present","present"]:
            raise ValueError("Post-apply verification failed; inspect working tree manually")
        git(root, "diff", "--check", "--", *PATHS)
        print("APPLIED AND VERIFIED: unstaged source changes only; inspect git diff")
        return 0
    except (OSError, ValueError, subprocess.CalledProcessError) as exc:
        print("ERROR:", getattr(exc,"stderr",None) or str(exc), file=sys.stderr)
        return 1

if __name__ == "__main__":
    raise SystemExit(main())
