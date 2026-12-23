# Data-seeder repository preflight

Use this preflight before writing files, executing scripts, or creating PRs.

## Single setup wrapper

Before manually deciding where to write files, run the bundled setup wrapper
from the top-level `data-seeding` skill:

```bash
"[data-seeding skill folder]/scripts/setup-data-seeder-workspace.sh" \
  --mode local \
  --slug "[request-slug]"
```

Use `--mode local` for temporary/local-only work. Use `--mode persistent` when the run is
repo-backed (user asked to persist, commit, merge, or open a PR, or the caller passed
`target_directory` under `data/`). Honor `create_pr` from the parent `data-seeding` skill:
persistent wrapper mode does not by itself mean this run should open a PR. The wrapper:

- Fetches Faire CLI capabilities once into `/tmp/faire-cli/`
- Detects an existing data-seeder checkout
- In persistent mode, clones `Faire/data-seeder` into the sibling checkout
  path when no valid checkout exists
- Creates the local draft directory under `./tmp/data-seeder/[request-slug]/`
- Emits `DATA_SEEDER_WORK_DIR`, `DATA_SEEDER_REPO_ROOT`,
  `FAIRE_CLI_CAPABILITIES`, `DATA_SEEDER_SCRIPT_FORMAT`,
  `DATA_SEEDER_AUTH_MODE`, `DATA_SEEDER_CAPABILITIES_STATUS`, and
  `DATA_SEEDER_CAN_PERSIST`, and `DATA_SEEDER_CLONED`

If the wrapper returns `ERROR=missing_data_seeder_checkout` in persistent mode,
then automatic clone failed or was disabled. Follow the clone guidance below
and report the exact Git/auth blocker if cloning is unavailable. Do not ask the
user to choose between local and persistent mode when they already said "temp",
"temporary", "persist", "PR", or similar.

## Detect whether the repo is available

A valid data-seeder checkout contains:

- At least one of `data/common/`, `data/prerelease/`, or `data/sandbox/`
- Existing committed scripts/templates for comparison.
- Persistent scripts should use the repo-native
  `utils/create_data_from_template.sh` helper; local-only scripts can call
  `faire create data --template` directly.

Run commands from the checkout root after it is found. Do not create
`data/common/`, `data/prerelease/`, or `data/sandbox/` in an unrelated repo.

## Modes when the repo is missing

When the checkout is missing, choose the lightest mode that satisfies the user:

| User intent                                                          | Action                                                                                                                 |
| -------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------- |
| Wants a plan or wants to review data shape                           | Stay repo-free. Use S3 schema discovery and present the proposed entities, aliases, locations, and persistence choice. |
| Wants generated files but not execution or persistence yet           | Draft files under `./tmp/data-seeder/` and clearly say they have not been executed or committed.                       |
| Wants to execute scripts, seed real data, persist data, or open a PR | Require a checkout. Use the wrapper to find one or clone `Faire/data-seeder` as a sibling checkout.                    |

## Pulling the repo when persistence is requested

If the user approves the proposed data and asks to persist it:

1. Run the setup wrapper in persistent mode. It checks for an existing data-seeder checkout in this order:
   - The current workspace, if it is already `data-seeder`
   - The current git root, if that is already `data-seeder`
   - A sibling checkout at `../data-seeder`
   - Other common sibling directories under the same Faire repos parent
2. If none is found, the wrapper should clone into the sibling path automatically. For example, when the engineer is running from a repo like `frontend/`, use:

   ```bash
   "[data-seeding skill folder]/scripts/setup-data-seeder-workspace.sh" --mode persistent --slug "[request-slug]"
   ```

   This should produce a layout like `faire/frontend` and `faire/data-seeder`, not `faire/frontend/data-seeder`.

   The wrapper defaults to `git@github.com:Faire/data-seeder.git` and retries `https://github.com/Faire/data-seeder.git` if SSH auth fails. Use `--clone-url <url>` when the user or environment requires a specific authenticated URL. Report the exact auth error if both clone attempts fail.

3. Create a branch in that checkout, write files under the confirmed `data/` path, run the generated request folder from the repo root with `./run_script <environment> <subfolder> [url]`. If `create_pr` is true, then commit, push, and create a PR from that repo only if the runner exits 0. If `create_pr` is false, return `created_files` without committing.
4. If clone, push, or PR creation is unavailable, stop and return the generated draft files or patch plus the blocker.

Cloud agents can perform this flow when their Git credentials can clone and push to the data-seeder repo. If they cannot, they should not pretend the PR was created.

## Temporary vs persistent data

- Non-persistent data should use generated files under `./tmp/data-seeder/` in the current workspace. Do not clone the repo, write under `data/`, commit, or open a PR unless the user later asks to execute or persist it.
- Persistent data needs a normal PR that can be merged so the data is re-seeded after environment rebuilds.
