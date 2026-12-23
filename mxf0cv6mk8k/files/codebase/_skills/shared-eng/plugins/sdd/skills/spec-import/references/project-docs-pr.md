# Project-Docs PR Flow

Read this file **only if Step 6 is reached**:

- at least one artifact imported successfully
- the user wants a PR in `Faire/project-docs`

## Goal

Best-effort sync of imported spec artifacts into `Faire/project-docs`, then
create or surface a reviewable PR.

All operations use the GitHub API via `gh api` — no local clone of
`Faire/project-docs` is required.

## Critical: always use the bundled script

The **only** way to create, detect, or update a spec-import PR is by running
`create_spec_pr.py`. Do not skip, short-circuit, or replace it.

Rules:

- Spec-import PRs always live on a branch named `spec/<spec-id>`. Any PR on a
  different branch (e.g. `pmai/*`, `feature/*`, a research brief) is unrelated
  to spec-import, even if it was created earlier in the same session and touches
  the same topic.
- Never conclude that spec artifacts are "already pushed" without running the
  script. The script itself checks for an existing `spec/<spec-id>` PR and
  returns its URL when one exists.
- PRs created by other tools (PM AI Toolkit, research briefs, manual pushes) are
  not spec-import PRs. Ignore them entirely when deciding whether to run
  `create_spec_pr.py`.

## 1. Ask before pushing

Confirm with the user before creating a PR.

If they skip, record:

- PR status = skipped
- continue the import normally

## 2. Resolve project folder

Target repo: `Faire/project-docs`

Destination inside that repo:

```text
projects/<project-name>/.specs/<spec-id>/
```

### Discover existing projects

Run the bundled script in list mode:

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/create_spec_pr.py --list-projects --json
```

This returns a JSON object:

```json
{ "projects": ["project-a", "project-b", "..."] }
```

### Folder matching

1. Derive a project name from the spec name/ID.
2. Compare by token overlap (split on `-`) against the returned project list.
3. Score overlap as:

```text
len(intersection) / len(union)
```

Use these rules:

- multiple matches with score `>= 0.5` → ask the user which one to use
- one strong match with score `>= 0.5` → use it automatically
- no matches → create a new project folder

## 3. Run the bundled script

Invoke:

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/create_spec_pr.py \
  --spec-dir {SPEC_DIR} \
  --spec-name "{spec-name}" \
  --project "{PROJECT_NAME}" \
  --artifacts "{comma-separated imported artifacts}" \
  --source "{manifest source}" \
  --format "{resolved format}" \
  --description "{spec description}" \
  --json
```

The script is responsible for:

- reading local spec files and uploading them via the GitHub Git Data API
- excluding `.local/`
- creating or updating a branch (`spec/<spec-id>`)
- creating a commit
- creating the PR or returning an existing PR URL

## 4. Parse the result

### On success

Capture the PR URL and include it in the final summary.

### On failure

Show the script's error and any manual fallback instructions, but do not fail
the import itself.

Common failure cases:

- `gh` CLI not authenticated — suggest `gh auth login`
- no push access to `Faire/project-docs`
- GitHub API rate limit exceeded
- PR already exists (script handles this gracefully and returns the existing URL)

## 5. Validate the PR

After Step 4 succeeds (a PR URL was returned), run the bundled validation
script to confirm the PR contents match expectations.

```bash
python3 ${CLAUDE_SKILL_DIR}/scripts/create_spec_pr.py \
  --validate \
  --spec-dir {SPEC_DIR} \
  --project "{PROJECT_NAME}" \
  --artifacts "{comma-separated imported artifacts}" \
  --json
```

The script checks:

- the PR exists on branch `spec/<spec-id>`
- the PR body contains the required sections (Summary, What was done,
  Recommended next steps) and mentions every imported artifact
- the branch tree contains the expected files (`prd.md`, `frd.md` if imported,
  `spec.json`) and no `.local/` files leaked
- `prd.md` has SDD-required YAML frontmatter (`references`, `last_modified_at`)
  and H2 headings (Opportunity, Customer Problem, Business Value, Objectives,
  Success Metrics, Target Users, Key Risks, Constraints, Dependencies)
- `frd.md` (if imported) has SDD-required YAML frontmatter and H2 headings
  (Overview & Scope, Actors & Roles, Functional Requirements,
  Edge Cases & Error Handling)
- `spec.json` has `import_metadata` with required keys (`source`, `format`,
  `imported_at`, `manifest_path`, `artifacts`)

### Handling validation results

- If all checks pass, proceed normally to the final summary.
- If any check fails, surface the specific failures in the summary (e.g.
  "PR was created but `frd.md` is missing from the branch" or "prd.md is
  missing the Key Risks heading").
- Validation failure is **non-blocking** — it does not roll back the import or
  the PR. Report the warnings and continue.
- If the PR creation itself failed or the user skipped, skip validation
  entirely.

## 6. Success criteria for this step

This step is successful when either:

- a PR URL was returned **and** validation passed, or
- a PR URL was returned but validation surfaced warnings (report them in the
  summary), or
- the user explicitly skipped, or
- a non-blocking failure was reported clearly
