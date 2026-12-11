#!/usr/bin/env python3
"""
Syntax gate: parses every .java file of the given repositories with the tree-sitter Java grammar
and reports files that do not parse.

Why this exists: the sandbox has no JDK and Maven Central / maven.fabricmc.net are unreachable, so
`gradlew build` cannot run and the mods cannot be type-checked against Minecraft. A full parse is
still a real, executed check: it catches every structural mistake an edit can introduce (unbalanced
braces, stray tokens, broken try/finally, bad generic syntax, missing semicolons) before anything
is committed. It does NOT prove types or method signatures - those are covered by
check_yarn_api.py plus manual review against the mappings.

Usage: parse_check.py <dir> [<dir> ...]
"""
import os
import sys

from tree_sitter import Language, Parser
import tree_sitter_java as tj

parser = Parser(Language(tj.language()))


def java_files(root):
    out = []
    for dirpath, dirs, files in os.walk(root):
        dirs[:] = [d for d in dirs if d not in (".git", "build", ".gradle", "run", "node_modules")]
        out += [os.path.join(dirpath, f) for f in files if f.endswith(".java")]
    return sorted(out)


def walk_errors(node):
    """Yield (line, node) for nodes that indicate a parse failure."""
    if node.type == "ERROR" or node.is_missing:
        return [node]
    found = []
    for child in node.children:
        found += walk_errors(child)
    return found


def main():
    if len(sys.argv) < 2:
        print(__doc__)
        return 2
    total = bad = 0
    for root in sys.argv[1:]:
        files = java_files(root)
        fails = []
        for path in files:
            with open(path, "rb") as fh:
                tree = parser.parse(fh.read())
            errs = walk_errors(tree.root_node)
            total += 1
            if errs:
                bad += 1
                first = errs[0]
                fails.append((os.path.relpath(path, root), first.start_point[0] + 1,
                              len(errs)))
        print(f"{root}: {len(files) - len(fails)}/{len(files)} files parse cleanly")
        for rel, line, count in fails:
            print(f"    PARSE ERROR  {rel}:{line}  ({count} error node(s))")
    print(f"\nTOTAL: {total - bad}/{total} parse cleanly")
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
