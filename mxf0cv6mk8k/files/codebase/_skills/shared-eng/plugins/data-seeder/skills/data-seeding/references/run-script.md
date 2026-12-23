# Data-seeder execution

The single source for how data-seeder skills run shell commands.

## Shell

Use `set -e`, `set -u`, or `set -o pipefail` only inside a child script or `bash -c`, never in
the agent's own shell. If the shell stops returning output, stop and report
`agent_shell_unresponsive: <command>` as the blocker.

## Repo-backed execution (`./run_script`)

For files under `data/` in a data-seeder checkout, the only valid execution command is the
repo-root runner. `run-command` owns this call. Other skills must not invent a second runner.

```bash
cd [data-seeder-checkout]
./run_script [environment] [subfolder] [url]
```

- `[subfolder]` is the **request folder**, not the nested `.sh` file. It may be
  `data/[location]/[use-case]/[name]`, `[location]/[use-case]/[name]`, or `[use-case]/[name]`
  when the selected environment already implies the location.
- If the input is a `.sh` path, use its parent folder.
- Do not execute nested `.sh` files directly, do not use `data_seeder.sh`, and do not use a
  broad changed-path runner for a single request.
- Do not substitute `faire create data` for repo-backed validation.

## Temporary (non-repo) execution

When there is no `data/` target, run the CLI directly — no `.sh` file:

```bash
DEFAULT_ENV="[environment]" faire create data \
  --template "[path/to/data_template.json]" \
  --output "/tmp/data-seeder/[slug]/.env"
```

Set `DEFAULT_ENV` from the requested `environment` for this command, not from the inherited
shell value. Without it, the CLI defaults to `new_staging`, not the skill's `prerelease` default.

## After execution

Capture the exact command, exit code, stdout/stderr, and the `.env` path. Success requires
exit code 0 (or credentials clearly identified in the output). Fixable/retryable errors: up to
3 total attempts. See `run-command/references/error-types-and-examples.md`.

`run-command` does **not** commit, push, or open a PR. That is `/data-seeding` when
`create_pr: true`, or the intake wrapper when `create_pr: false`.
