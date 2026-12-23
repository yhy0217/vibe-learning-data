# Trunk setup (shared-eng)

**Using trunk in this worktree:**

1. Install the Trunk CLI if needed: <https://docs.trunk.io/cli/install>
2. From the repo root run:
   - `trunk init` — one-time setup (downloads runtimes/tools)
   - `trunk check` — lint and format check
   - `trunk fmt` — auto-fix formatting

Cache symlinks (`out`, `logs`, `actions`, etc.) are created by `trunk init` and are gitignored.
