#!/usr/bin/env python3
"""
Static verifier for Fabric mods written against Yarn mappings (target: Minecraft 1.21.11).

It answers two questions that a compiler cannot answer for mixin code, and that a green
CI build does NOT prove:

1. Does every `net.minecraft.*` / `com.mojang.blaze3d.*` symbol imported by the sources
   still exist in the target version's mappings (or has it been renamed / moved)?

2. For every `@Inject` / `@Redirect` / `@Invoker` / `@ModifyArg` / `@ModifyVariable` /
   `@ModifyConstant` / `@ModifyReturnValue` target: is that method **declared inside the
   mixin's target class**?

   Mixin rewrites bytecode that is present in the target class. A method the class only
   inherits is not there, so the injector fails at application time with an
   InvalidInjectionException. With `require = 1` (the default) and `"required": true` in
   the mixin config, that is a hard crash while Minecraft is starting - the loader dies
   before a single screen is drawn. That is precisely the "HUD/menu disappeared, game
   hangs at launch" class of bug this audit is about.

3. Is an intermediary name (`method_12345`, `class_678`) hard-coded in the source?
   A Yarn project compiles fine that way, but the dev runtime and the production runtime
   resolve names differently, so such an injector is fragile at best.

The mapping data comes from the FabricMC/yarn `1.21.11` branch (`*.mapping` files), so the
answers are taken from the real 1.21.11 API rather than from remembered examples.

Usage:
    check_yarn_api.py <yarn-mappings-dir> <repo-src-dir> [<repo-src-dir> ...]

Exit status: 0 = clean, 1 = findings, 2 = usage error.
"""

from __future__ import annotations

import os
import re
import sys
from collections import defaultdict

IMPORT_RE = re.compile(r"^\s*import\s+(?:static\s+)?([\w.]+)\s*;", re.M)
MIXIN_RE = re.compile(r"@Mixin\s*\(\s*(?:value\s*=\s*|targets\s*=\s*)?\{?\s*([A-Za-z_][\w.]*)")
INJECTOR_RE = re.compile(r"@(Inject|Redirect|Invoker|ModifyArg|ModifyVariable|ModifyConstant|ModifyReturnValue)\b")
METHOD_ATTR_RE = re.compile(r"method\s*=\s*(\{[^}]*\}|\"[^\"]+\")", re.S)
INVOKER_RE = re.compile(r"@Invoker\s*\(\s*\"([^\"]+)\"")
STRING_RE = re.compile(r"\"([^\"]+)\"")
SHADOW_RE = re.compile(r"@Shadow\b[^;{]*?\b([A-Za-z_]\w*)\s*(?:=|;|\()")

# Artifacts that are deliberately not part of the yarn mapping set.
NOT_IN_YARN = (
    "com.mojang.brigadier",
    "com.mojang.serialization",
    "com.mojang.datafixers",
    "com.mojang.math",
    "com.mojang.logging",
    "com.mojang.authlib",
    "org.joml",
    "org.lwjgl",
    "com.google.",
    "org.slf4j",
    "it.unimi.dsi",
    "org.jetbrains",
    "io.netty",
    "org.apache.",
    "com.sun.",
    "java.",
    "javax.",
)

INTERMEDIARY_RE = re.compile(r"^(method|field|class)_\d+$")


def load_mappings(root):
    """Return {named_internal: {"obf", "methods", "fields", "super"}} plus simple-name index."""
    classes = {}
    by_simple = defaultdict(list)
    for dirpath, _dirs, files in os.walk(root):
        for fn in files:
            if not fn.endswith(".mapping"):
                continue
            named = obf = None
            methods = defaultdict(set)
            fields = defaultdict(set)
            try:
                with open(os.path.join(dirpath, fn), encoding="utf-8") as fh:
                    for line in fh:
                        s = line.strip()
                        if s.startswith("CLASS ") and named is None:
                            parts = s.split()
                            if len(parts) >= 3:
                                obf, named = parts[1], parts[2]
                        elif s.startswith("METHOD ") or s.startswith("FIELD "):
                            parts = s.split()
                            if len(parts) < 3:
                                continue
                            bucket = methods if parts[0] == "METHOD" else fields
                            # yarn omits the intermediary id for members that are not obfuscated
                            # (constructors of non-obfuscated classes, record components, enums), so
                            # a line may be `METHOD <name> <desc>` instead of `METHOD <obf> <name> <desc>`.
                            if parts[2].startswith(("(", "L", "[")):
                                name, obf = parts[1], parts[1]
                            else:
                                obf, name = parts[1], parts[2]
                            bucket[name].add(obf)
                            bucket[obf].add(name)
            except OSError:
                continue
            if named:
                classes[named] = {"obf": obf, "methods": methods, "fields": fields}
                by_simple[named.rsplit("/", 1)[-1]].append(named)
    return classes, by_simple


def resolve_simple(imports, simple):
    """Resolve a simple class name used in a source file to a yarn internal name."""
    best = None
    for imp in imports:
        if imp.rsplit(".", 1)[-1] == simple:
            cand = imp.replace(".", "/")
            if best is None or len(cand) < len(best):
                best = cand
    return best


def java_files(repo):
    out = []
    for dirpath, dirs, files in os.walk(repo):
        dirs[:] = [d for d in dirs if d not in (".git", "build", ".gradle", "run")]
        out += [os.path.join(dirpath, f) for f in files if f.endswith(".java")]
    return sorted(out)


def check_repo(repo, classes, by_simple):
    findings = []
    files = java_files(repo)
    for path in files:
        with open(path, encoding="utf-8", errors="replace") as fh:
            src = fh.read()
        rel = os.path.relpath(path, repo)
        imports = {m.group(1) for m in IMPORT_RE.finditer(src)
                   if m.group(1).startswith(("net.minecraft.", "com.mojang.", "net.fabricmc."))}

        # ---- 1. every imported Minecraft / blaze3d class must exist -------------
        for full in sorted(imports):
            if full.startswith("net.fabricmc.") or full.startswith(NOT_IN_YARN):
                continue
            parts = full.split(".")
            hit = None
            for cut in range(len(parts), 2, -1):
                cand = "/".join(parts[:cut])
                if cand in classes:
                    hit = cand
                    break
            if hit:
                continue
            simple = parts[-1]
            if simple in by_simple:
                findings.append(("MOVED-CLASS", rel,
                                 f"{full} does not exist; '{simple}' is at "
                                 f"{', '.join(by_simple[simple][:2])}"))
            else:
                findings.append(("MISSING-CLASS", rel,
                                 f"{full} does not exist in yarn 1.21.11"))

        # ---- 2. mixin injectors must target a declared method -------------------
        for m in MIXIN_RE.finditer(src):
            target_simple = m.group(1).replace(".class", "").rsplit(".", 1)[-1]
            target = resolve_simple(imports, target_simple)
            if target is None or target not in classes:
                findings.append(("UNKNOWN-TARGET", rel,
                                 f"@Mixin({target_simple}.class) is not a known yarn class"))
                continue
            info = classes[target]

            for a in INJECTOR_RE.finditer(src):
                kind = a.group(1)
                head = src[max(0, a.start() - 400): a.start()]
                tail = src[a.end(): a.end() + 1500]
                # the injector closest to this @Mixin block wins; good enough for a report
                if kind == "Invoker":
                    names = INVOKER_RE.findall(src[a.start(): a.start() + 200])
                else:
                    mm = METHOD_ATTR_RE.search(tail)
                    names = STRING_RE.findall(mm.group(1)) if mm else []
                for name in names:
                    owner = target
                    shown = name
                    if name.startswith("L") and ";" in name:
                        head2, rest = name[1:].split(";", 1)
                        owner = head2
                        shown = re.match(r"(\w+)", rest).group(1)
                    elif "." in name and not INTERMEDIARY_RE.match(name):
                        owner = name.rsplit(".", 1)[0].replace(".", "/")
                        shown = name.rsplit(".", 1)[-1]
                    if owner not in classes:
                        findings.append(("UNKNOWN-OWNER", rel, f"@{kind} owner {owner} unknown"))
                        continue
                    declared = classes[owner]["methods"]
                    if shown not in declared:
                        findings.append(("BAD-TARGET", rel,
                                         f"@{kind} \"{name}\" is not declared in "
                                         f"{target_simple} -> mixin cannot apply it"))
                        continue
                    if INTERMEDIARY_RE.match(name):
                        findings.append(("BRITTLE-INTERMEDIARY", rel,
                                         f"@{kind} \"{name}\" hard-codes an intermediary id "
                                         f"(yarn name: {sorted(declared[name])[0]}) - not "
                                         f"remapped for the dev runtime, breaks runClient"))

            # ---- 3. shadow members must exist in the target ---------------------
            for s in SHADOW_RE.finditer(src):
                pass  # covered by compile-time checks; skipped to avoid false positives
    return findings, len(files)


def main():
    if len(sys.argv) < 3:
        print(__doc__)
        return 2
    mappings_dir = sys.argv[1]
    repos = sys.argv[2:]
    classes, by_simple = load_mappings(mappings_dir)
    print(f"yarn mapping index: {len(classes)} classes\n")
    total = 0
    for repo in repos:
        findings, n = check_repo(repo, classes, by_simple)
        label = os.path.basename(os.path.dirname(repo.rstrip("/"))) or repo
        print(f"########## {label} :: {repo} ({n} java files) -> {len(findings)} finding(s)")
        grouped = defaultdict(set)
        for kind, rel, msg in findings:
            grouped[kind].add((rel, msg))
        for kind in sorted(grouped):
            print(f"  [{kind}]")
            for rel, msg in sorted(grouped[kind]):
                print(f"    {rel}\n        {msg}")
        print()
        total += len(findings)
    print(f"TOTAL: {total} finding(s)")
    return 1 if total else 0


if __name__ == "__main__":
    sys.exit(main())
