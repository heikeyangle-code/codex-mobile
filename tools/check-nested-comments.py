#!/usr/bin/env python3
"""Fail on a nested `/*` or prematurely closed `*/` block comment in any Kotlin file."""

from __future__ import annotations

import sys
from pathlib import Path

DEFAULT_ROOTS = [
    Path("app/src"),
    Path("codex-protocol/src"),
    Path("core-i18n/src"),
    Path("core-runtime/src"),
    Path("core-render/src"),
    Path("core-terminal/src"),
    Path("benchmark/src"),
]


def scan(path: Path) -> list[tuple[int, str, str]]:
    try:
        text = path.read_text(encoding="utf-8")
    except (OSError, UnicodeDecodeError) as exc:
        return [(0, f"could not read: {exc}", "nested")]

    hits: list[tuple[int, str, str]] = []
    depth = 0
    i = 0
    n = len(text)

    def line_of(pos: int) -> int:
        return text.count("\n", 0, pos) + 1

    def line_text(pos: int) -> str:
        start = text.rfind("\n", 0, pos) + 1
        end = text.find("\n", pos)
        return text[start : n if end == -1 else end].strip()

    def next_line_starts_comment_continuation(pos: int) -> bool:
        j = text.find("\n", pos)
        if j == -1:
            return False
        while True:
            k = j + 1
            while k < n and text[k] in " \t\r":
                k += 1
            if k >= n:
                return False
            if text[k] == "\n":
                j = k
                continue
            return text[k] == "*"

    while i < n:
        ch = text[i]
        if ch == "\n":
            i += 1
            continue
        if depth > 0:
            if text.startswith("/*", i):
                hits.append((line_of(i), line_text(i), "nested"))
                depth += 1
                i += 2
                continue
            if text.startswith("*/", i):
                depth -= 1
                close_at = i
                i += 2
                if depth == 0 and next_line_starts_comment_continuation(i):
                    hits.append((line_of(close_at), line_text(close_at), "early"))
                continue
            i += 1
            continue
        if text.startswith("//", i):
            nl = text.find("\n", i)
            i = n if nl == -1 else nl
            continue
        if text.startswith("/*", i):
            depth += 1
            i += 2
            continue
        if text.startswith('"""', i):
            end = text.find('"""', i + 3)
            i = n if end == -1 else end + 3
            continue
        if ch == '"':
            i += 1
            while i < n:
                if text[i] == "\\":
                    i += 2
                    continue
                if text[i] == '"':
                    i += 1
                    break
                i += 1
            continue
        if ch == "'":
            i += 1
            while i < n:
                if text[i] == "\\":
                    i += 2
                    continue
                if text[i] == "'":
                    i += 1
                    break
                i += 1
            continue
        i += 1
    return hits


def main(argv: list[str]) -> int:
    roots = [Path(a) for a in argv[1:]] or DEFAULT_ROOTS
    files = sorted(p for root in roots if root.exists() for p in root.rglob("*.kt"))
    if not files:
        print(f"nothing scanned under {', '.join(str(r) for r in roots)}", file=sys.stderr)
        return 2

    problems = 0
    for path in files:
        for line, snippet, kind in scan(path):
            problems += 1
            label = "early block-comment close" if kind == "early" else "nested block comment"
            print(f"::error file={path},line={line}::{label}: {snippet}")
            print(f"{path}:{line}: {label}: {snippet}")

    if problems:
        print(f"\nnested-comments: FAILED ({problems} occurrence(s) in {len(files)} file(s))")
        return 1
    print(f"nested-comments: OK ({len(files)} Kotlin file(s) scanned)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main(sys.argv))
