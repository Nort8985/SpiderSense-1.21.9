#!/usr/bin/env python3
"""Prove what a mixin actually references inside a built Fabric jar.

A mixin is only resolved when the game starts, so a wrong method string never shows up as a
compile error. Loom 1.13+ no longer runs the legacy Mixin annotation processor by default and
ships no refmap: the expectation is then that the target ids are already remapped into the
class file, i.e. the shipped annotation carries `method_...` and not the yarn name. This script
reads the shipped bytecode and says so explicitly, instead of trusting the build.

Usage: check_jar_mixin_strings.py <jar> [yarn-name=intermediary-id ...]
Exit status: 0 = every mixin reference found in intermediary form, 1 = a mapped name survived,
2 = nothing to check.
"""
import re
import sys
import glob
import zipfile

# Default pairs for Minecraft 1.21.11 (yarn 1.21.11+build.6).
DEFAULTS = [
    ("playerTick", "method_14226"),      # ServerPlayerEntity
    ("tick", "method_1574"),             # MinecraftClient
    ("hasOutline", "method_27022"),      # MinecraftClient
    ("render", "method_1735"),           # InGameHud
    ("handledScreenTick", "method_37432"),  # HandledScreen
]


def ascii_runs(data):
    """Every printable ASCII run of length >= 3 in a class file (constant pool strings)."""
    return {run.decode("ascii") for run in re.findall(rb"[ -~]{3,}", data)}


def main():
    args = sys.argv[1:]
    jar = args[0] if args else None
    if jar is None:
        candidates = [j for j in glob.glob("build/libs/*.jar")
                      if not j.endswith(("-sources.jar", "-dev.jar"))]
        if not candidates:
            print("no jar to inspect")
            return 2
        jar = candidates[0]
    pairs = DEFAULTS[:]
    for extra in args[1:]:
        name, _, inter = extra.partition("=")
        if name and inter:
            pairs.append((name, inter))

    z = zipfile.ZipFile(jar)
    refmaps = [n for n in z.namelist() if "refmap" in n.lower()]
    print(f"jar: {jar}")
    print(f"refmap entries in jar: {refmaps if refmaps else 'NONE'}")

    mixin_classes = [n for n in z.namelist() if n.endswith(".class") and "/mixin/" in n]
    if not mixin_classes:
        print("no mixin classes in the jar")
        return 2

    problems = 0
    seen_any = False
    for cls in mixin_classes:
        strings = ascii_runs(z.read(cls))
        ids = sorted(s for s in strings if re.fullmatch(r"(method|field)_\d+", s))
        interesting = sorted(
            s for s in strings
            if re.search(r"[A-Za-z][A-Za-z0-9_]{3,}", s)
            and not s.startswith(("(", "L", "[", "com/", "net/", "org/"))
            and any(name in s for name, _ in pairs)
        )
        print(f"\n== {cls}")
        print(f"   intermediary ids ({len(ids)}): {', '.join(ids) or '-'}")
        print(f"   strings matching a mapped target name ({len(interesting)}): "
              f"{', '.join(interesting) or '-'}")
        for name, inter in pairs:
            named = name in strings
            intermediary = inter in strings
            if not named and not intermediary:
                continue
            seen_any = True
            if named and not intermediary:
                problems += 1
                print(f"   ::error:: {name!r} is present but {inter!r} is NOT -> "
                      f"unremapped mixin reference, the injection cannot resolve at runtime")
            else:
                print(f"   ok: {name} -> {inter}")

    if "--dump" in sys.argv:
        for cls in mixin_classes:
            strings = sorted(ascii_runs(z.read(cls)))
            keep = [x for x in strings if not x.startswith("L") and "[" not in x]
            print(f"\n---- all strings of {cls} ({len(keep)})")
            for i in range(0, len(keep), 12):
                chunk = ", ".join(keep[i:i + 12])
                print(f"::notice::{cls.split('/')[-1]} | {chunk}"[:1500])

    print()
    if problems:
        print(f"RESULT: {problems} unremapped mixin reference(s)")
        return 1
    if not seen_any:
        print("RESULT: none of the checked names appear in the jar at all - the pairs do not "
              "match this jar, nothing was verified")
        return 2
    print("RESULT: every checked mixin reference is present in intermediary form")
    return 0


if __name__ == "__main__":
    sys.exit(main())
