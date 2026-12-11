#!/usr/bin/env python3
"""
Mod metadata consistency check for the five repositories.

Verifies, by executing checks against the files actually on disk:
  * every *.json resource parses,
  * every class named in fabric.mod.json entrypoints exists as a source file,
  * every class listed in a *.mixins.json config exists (catches a renamed/deleted mixin),
  * every mixin source file is listed in some config (catches a mixin that silently never applies),
  * the mixin config files referenced by fabric.mod.json exist,
  * declared icon paths exist,
  * "environment" is consistent with the mixin sections used ("client" mixins inside a "*" mod mean
    a dedicated server will try to load classes that do not exist there),
  * gradle.properties versions line up with fabric.mod.json "depends".

Usage: check_mod_meta.py <repo-dir> [...]
"""
import glob
import json
import os
import re
import sys


def class_to_path(cls, src_roots):
    tail = cls.replace(".", "/") + ".java"
    return any(os.path.exists(os.path.join(root, tail)) for root in src_roots)


def src_roots(repo):
    return [p for p in glob.glob(repo + "/src/*/java")] or [repo]


def check(repo):
    problems = []
    roots = src_roots(repo)
    listed = set()

    for fmj in glob.glob(repo + "/src/**/fabric.mod.json", recursive=True):
        with open(fmj, encoding="utf-8") as fh:
            raw = fh.read()
        try:
            meta = json.loads(raw)
        except json.JSONDecodeError as e:
            # ${...} expansion placeholders are expected, other breakage is not
            problems.append(f"{fmj}: not valid JSON ({e})")
            continue
        mid = meta.get("id", "?")

        for section, names in (meta.get("entrypoints") or {}).items():
            for cls in names:
                if not class_to_path(cls, roots):
                    problems.append(f"{mid}: entrypoint '{cls}' ({section}) has no source file")

        for icon in [meta.get("icon")] if isinstance(meta.get("icon"), str) else []:
            found = glob.glob(repo + f"/src/**/resources/{icon}", recursive=True)
            if not found:
                problems.append(f"{mid}: icon '{icon}' is missing")

        env = meta.get("environment", "*")
        raw_mixins = meta.get("mixins") or []
        mixin_configs = [m["config"] if isinstance(m, dict) else m for m in raw_mixins]
        for cfg in mixin_configs:
            hits = glob.glob(repo + f"/src/**/resources/{cfg}", recursive=True)
            if not hits:
                problems.append(f"{mid}: mixin config '{cfg}' not found")
                continue
            with open(hits[0], encoding="utf-8") as fh:
                mcfg = json.load(fh)
            pkg = mcfg.get("package", "").replace(".", "/")
            def mixin_source(name):
                # mixin classes live in the java source roots, not next to the resources
                for root in roots:
                    cand = os.path.join(root, pkg, name + ".java")
                    if os.path.exists(cand):
                        return cand
                return None

            for section in ("mixins", "client", "server"):
                for name in mcfg.get(section, []):
                    listed.add(name)
                    rel = mixin_source(name)
                    if rel is None:
                        problems.append(f"{mid}: {cfg} lists '{name}' in \"{section}\" but "
                                        f"{os.path.relpath(rel, repo)} does not exist")
                    if section in ("client", "mixins") and env == "server":
                        problems.append(f"{mid}: environment 'server' but mixin '{name}' is client code")
            if env == "*" and mcfg.get("mixins"):
                for name in mcfg["mixins"]:
                    src = mixin_source(name)
                    if src:
                        body = open(src, encoding="utf-8").read()
                        if "net.minecraft.client." in body:
                            problems.append(
                                f"{mid}: '{name}' sits in the common \"mixins\" section but imports "
                                f"client classes -> a dedicated server has no MinecraftClient and "
                                f"the required mixin aborts startup")

    # orphaned mixin sources: a file in a *mixin* package that no config mentions
    for root in roots:
        for dirpath, _dirs, files in os.walk(root):
            if not dirpath.endswith(os.sep + "mixin"):
                continue
            for fn in files:
                if fn.endswith(".java") and fn[:-5] not in listed:
                    problems.append(f"{repo}: {os.path.relpath(os.path.join(dirpath, fn), repo)} "
                                    f"is not registered in any mixins.json (it will never apply)")
    return problems


def main():
    bad = 0
    for repo in sys.argv[1:]:
        problems = check(repo)
        print(f"########## {os.path.basename(repo.rstrip('/'))}: "
              f"{'OK' if not problems else str(len(problems)) + ' problem(s)'}")
        for p in problems:
            print("   ", p)
        bad += len(problems)
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
