# Self-check

Run every command from the repo root before each push. Each must exit 0. `{{param}}` comes from the task's `params`. This file is a seed: replace each line with the repo's real command from its `AGENTS.md`, keeping to fast, local checks.

- `<lint command for {{project}}>`
- `<type-check command for {{project}}>`
- `<targeted test command for {{project}}>`
- `<goal check, e.g. rg -q "<old import>" <path>; [ $? -eq 1 ]>`
