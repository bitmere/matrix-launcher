---
name: git-identity
description: Enforce bitmere git identity and forbid Co-authored-by, Signed-off-by, AI credits, certificates, personal names/emails, and .local hostnames in all commits, tags, and PRs. Always apply before committing, tagging, merging, or opening PRs.
---

# Matrix Launcher Git Identity Policy

Before creating any commit, tag, merge commit, or PR in `bitmere/matrix-launcher`:

1. **Required identity:**
   - `user.name`: `bitmere`
   - `user.email`: `358134869+bitmere@users.noreply.github.com`
   - Verify with `git config user.name` and `git config user.email` before committing or tagging.
   - If unset or different locally, set repo-local config only:
     ```bash
     git config user.name "bitmere"
     git config user.email "358134869+bitmere@users.noreply.github.com"
     ```

2. **Forbidden trailers, credits, and certificates:**
   - NEVER add `Co-authored-by:`, `Signed-off-by:`, `Generated-by:`, `Assisted-by:`, `Acked-by:`, `Reviewed-by:`, `Authored-by:`, or `Committed-by:` lines to commit messages, tag messages, or PR bodies.
   - NEVER add AI/tool credit footers (e.g., `Generated with ...`, `Made with ...`, `Built by ...`).
   - NEVER pass `-s` / `--signoff`.
   - NEVER include personal real names, personal email addresses, or `.local` machine hostnames anywhere in git metadata or commit/tag messages.

3. **Squash merges & verification:**
   - Strip any auto-populated `Co-authored-by:` lines in GitHub's squash-merge commit message box before merging.
   - Verify before pushing:
     ```bash
     python3 tools/check_git_identity.py --base origin/main --head HEAD
     ```
   - Enable the local commit-msg hook once per clone:
     ```bash
     git config core.hooksPath .githooks
     ```

4. **Preserve legal notices:**
   - This rule applies to git metadata, commit/tag messages, and PR bodies only. Keep open-source attributions in `THIRD_PARTY_NOTICES.md` and `LICENSE` intact.
