#!/usr/bin/env python3
"""Small read-only helpers for bounded ZEROCHILL repository inspection."""
import argparse
from pathlib import Path
import subprocess


def git(*args):
    return subprocess.check_output(["git", *args], text=True, encoding="utf-8")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    commands = parser.add_subparsers(dest="command", required=True)
    find = commands.add_parser("find", help="suggest tracked source/test paths by name")
    find.add_argument("term")
    find.add_argument("--limit", type=int, default=25)
    diff = commands.add_parser("diff", help="summarize committed changes and working tree")
    diff.add_argument("base")
    commands.add_parser("size", help="measure instruction-file bytes, not tokens")
    args = parser.parse_args()
    root = Path(git("rev-parse", "--show-toplevel").strip())
    paths = [p for p in git("-C", str(root), "ls-files", "-z").split("\0") if p]
    if args.command == "find":
        term = args.term.casefold().strip()
        if not term or args.limit < 1 or args.limit > 100:
            parser.error("provide a nonempty term and a limit from 1 to 100")
        matches = sorted(
            (p for p in paths if term in p.casefold()),
            key=lambda p: (term not in Path(p).name.casefold(), p),
        )
        for p in matches[:args.limit]:
            kind = "test" if any(part in {"test", "androidTest"} for part in Path(p).parts) else "file"
            print(f"{kind}: {p}")
        print(f"{len(matches)} matches; showing {min(len(matches), args.limit)}. Verify references and test relevance.")
    elif args.command == "diff":
        sha = git("-C", str(root), "rev-parse", "--verify", "--end-of-options", args.base + "^{commit}").strip()
        print(git("-C", str(root), "diff", "--stat=100,60,25", sha + "...HEAD"), end="")
        status = git("-C", str(root), "status", "--short")
        lines = status.splitlines()
        print("Working tree:")
        print("\n".join(lines[:25]) if lines else "clean")
        if len(lines) > 25:
            print(f"... {len(lines) - 25} more entries")
    else:
        groups = {
            "root instructions": [p for p in paths if p == "AGENTS.md"],
            "routing configuration": [p for p in paths if p == ".codex/config.toml"],
            "skill manifests": [p for p in paths if p.startswith(".agents/skills/") and p.endswith("/SKILL.md")],
            "on-demand guides": [p for p in paths if p == "PROJECT_MAP.md" or p.startswith("docs/engineering/") and p.endswith(".md")],
        }
        for name, files in groups.items():
            total = sum((root / p).stat().st_size for p in files if (root / p).is_file())
            print(f"{name}: {total} bytes ({len(files)} tracked files)")
        print("Bytes are not token counts, actual context, or quota usage.")


if __name__ == "__main__":
    main()
