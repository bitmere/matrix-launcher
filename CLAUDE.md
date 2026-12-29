# Matrix Launcher instructions for Claude Code

Follow `AGENTS.md` strictly for all workflow, architecture, UI, and git rules.

## Mandatory Git Identity & No-Attribution Policy

- Commit and tag strictly as:
  - `user.name = bitmere`
  - `user.email = 358134869+bitmere@users.noreply.github.com`
- **NEVER** add `Co-authored-by:`, `Signed-off-by:`, `Generated-by:`, `Assisted-by:`, `Acked-by:`, `Reviewed-by:`, `Authored-by:`, `Committed-by:`, or any "Generated with ..." / AI-credit / certificate footer to commit messages, tag messages, or PR descriptions.
- **NEVER** use `--signoff` / `-s`.
- **NEVER** include personal names, personal email addresses, or `.local` hostnames in git metadata or messages.
- Before committing, check `git config user.name` and `git config user.email`.
- When running `gh pr merge --squash`, explicitly pass a clean message without any trailer or attribution lines.
- Keep `THIRD_PARTY_NOTICES.md` and `LICENSE` attributions unchanged.
