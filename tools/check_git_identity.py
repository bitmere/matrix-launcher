#!/usr/bin/env python3
"""Enforce Matrix Launcher git identity and forbid attribution/certificate trailers."""
from __future__ import annotations

import argparse
import re
import subprocess
import sys
from pathlib import Path

ALLOWED_EMAILS = {
    "358134869+bitmere@users.noreply.github.com",
    "cosmiccrestmatrix@gmail.com",
    "noreply@github.com",
    "cursoragent@cursor.com",
}

FORBIDDEN_TRAILER_RE = re.compile(
    r"^(?:co-authored-by|signed-off-by|generated-by|assisted-by|acked-by|reviewed-by|authored-by|committed-by)\s*:",
    re.IGNORECASE,
)
FORBIDDEN_FOOTER_RE = re.compile(
    r"^(?:[^\w\s]*\s*)?(?:generated|created|written|made|authored)\s+(?:with|by)\s+"
    r"(?:claude|cursor|codex|copilot|gemini|antigravity|chatgpt|openai|anthropic|ai)\b",
    re.IGNORECASE,
)
LOCAL_HOST_RE = re.compile(r"\b[A-Za-z0-9-]+\.local\b", re.IGNORECASE)
IDENT_EMAIL_RE = re.compile(r"<([^>]+)>")
ZERO_SHA = "0" * 40


def check_message(message: str, label: str = "commit") -> list[str]:
    """Return violations found in a commit or tag message."""
    errors: list[str] = []
    for raw_line in message.splitlines():
        line = raw_line.strip()
        if not line or line.startswith("#"):
            continue
        if FORBIDDEN_TRAILER_RE.match(line):
            errors.append(f"{label}: forbidden attribution/certificate trailer: {line}")
        elif FORBIDDEN_FOOTER_RE.match(line):
            errors.append(f"{label}: forbidden AI-credit footer: {line}")
        elif LOCAL_HOST_RE.search(line):
            errors.append(f"{label}: forbidden .local hostname in message: {line}")
    return errors


def check_identity(role: str, name: str, email: str, label: str = "commit") -> list[str]:
    """Return violations found in an author or committer identity."""
    errors: list[str] = []
    norm_email = email.strip().lower()
    if LOCAL_HOST_RE.search(name) or LOCAL_HOST_RE.search(email):
        errors.append(f"{label}: forbidden .local hostname in {role}: {name} <{email}>")
    if norm_email not in ALLOWED_EMAILS:
        errors.append(
            f"{label}: disallowed {role} email '{email}' "
            f"(use 358134869+bitmere@users.noreply.github.com)"
        )
    return errors


def check_commit_data(
    sha: str,
    author_name: str,
    author_email: str,
    committer_name: str,
    committer_email: str,
    message: str,
) -> list[str]:
    """Check one commit's metadata and message."""
    label = f"commit {sha[:10]}"
    errors: list[str] = []
    errors.extend(check_identity("author", author_name, author_email, label))
    errors.extend(check_identity("committer", committer_name, committer_email, label))
    errors.extend(check_message(message, label))
    return errors


def _git(*args: str, cwd: Path | None = None) -> str:
    return subprocess.check_output(
        ["git", *args],
        cwd=str(cwd) if cwd else None,
        text=True,
        errors="replace",
    )


def _parse_ident(ident_line: str) -> tuple[str, str]:
    match = IDENT_EMAIL_RE.search(ident_line)
    if not match:
        return ident_line.strip(), ""
    name = ident_line[: match.start()].strip()
    email = match.group(1).strip()
    return name, email


def check_message_file(path: Path, cwd: Path | None = None) -> list[str]:
    """Check a commit-msg hook file along with current git author/committer."""
    errors: list[str] = []
    message = path.read_text(encoding="utf-8", errors="replace")
    errors.extend(check_message(message, "commit message"))
    for role, var in (("author", "GIT_AUTHOR_IDENT"), ("committer", "GIT_COMMITTER_IDENT")):
        try:
            name, email = _parse_ident(_git("var", var, cwd=cwd))
        except (subprocess.CalledProcessError, FileNotFoundError):
            continue
        errors.extend(check_identity(role, name, email, "local git config"))
    return errors


def check_range(base: str, head: str, cwd: Path | None = None) -> list[str]:
    """Check every commit in base..head."""
    if not base or base == ZERO_SHA:
        rev_range = [head, "-n", "1"]
    else:
        rev_range = [f"{base}..{head}"]
    raw = _git("log", *rev_range, "--format=%H%x1f%an%x1f%ae%x1f%cn%x1f%ce%x1f%B%x1e", cwd=cwd)
    errors: list[str] = []
    for entry in raw.split("\x1e"):
        if not entry.strip():
            continue
        parts = entry.lstrip("\n").split("\x1f", 5)
        if len(parts) < 6:
            continue
        errors.extend(check_commit_data(*parts))
    return errors


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    group = parser.add_mutually_exclusive_group(required=True)
    group.add_argument("--message-file", type=Path, help="Path to commit message file (commit-msg hook).")
    group.add_argument("--base", help="Base commit/ref for range check (used with --head).")
    parser.add_argument("--head", default="HEAD", help="Head commit/ref for range check.")
    args = parser.parse_args(argv)

    if args.message_file is not None:
        errors = check_message_file(args.message_file)
    else:
        errors = check_range(args.base, args.head)

    if errors:
        print("Git identity policy check FAILED:", file=sys.stderr)
        for err in errors:
            print(f"  - {err}", file=sys.stderr)
        print(
            "Fix: commit as 'bitmere <358134869+bitmere@users.noreply.github.com>' "
            "with no Co-authored-by, Signed-off-by, AI-credit, or .local hostname lines.",
            file=sys.stderr,
        )
        return 1
    print("Git identity policy check passed.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
