# Repo investigation

Use this reference in Step 2. Investigate in order: data-seeder, then the client, then the
backend. All access is read-only.

## Locating a repo

Locate all three required repos before investigating: `data-seeder`, the client repo for the
scenario, and `backend`. For each, use the first local checkout whose `origin` remote is
`Faire/<repo>`:

```bash
REPO=frontend   # data-seeder | frontend | android | ios | backend
REPO_PATH=""
for CANDIDATE in \
  "/workspace/agent-dependencies/${REPO}" \
  "$HOME/agent-dependencies/${REPO}" \
  "../${REPO}" \
  "../../${REPO}" \
  "$HOME/faire/${REPO}"; do
  if git -C "${CANDIDATE}" remote get-url origin 2>/dev/null | grep -q "Faire/${REPO}"; then
    REPO_PATH="${CANDIDATE}"
    break
  fi
done
```

For `data-seeder`, also accept `/tmp/data-seeder-checkout`, the checkout the intake uses.

If `REPO_PATH` is empty for any required repo, the prerequisite fails. Do not clone the repo,
search GitHub, or continue with the other repos. Report each missing repo with the candidate
paths checked, using the `ERROR: Missing required repositories` output in SKILL.md Step 2.

The capability sources below live in `Faire/frontend`. For an Android or iOS scenario, read them
from a local `frontend` checkout when one exists; when it does not, use the data-seeder catalog
and `discover-faire-data-capabilities` instead. `frontend` is only a prerequisite when it is the
client repo.

## 1. Data-seeder capabilities

Goal: know what the seeder can produce and what it calls things.

- The capability ground truth is in `Faire/frontend`:
  `packages/internal-tools/faire-cli/src/commands/create/` (the `faire create` commands and the
  `DataTemplate` entity lists in `data.ts`) and `packages/core/data-creation-tools/` (schemas and
  enums). `discover-faire-data-capabilities` describes the same sources.
- In the data-seeder checkout, read `data/README.md`, then search `data/common/` and
  `data/prerelease/` for folders that seed a state similar to the scenario. They show which
  template fields and post-steps reach that state.
- Read `../data-seeding/references/request-rewrite-cache.md` for known mappings from feature
  wording to template fields.

Record the entity names, field names, and enum values you will use in the seeding request. If
something the scenario needs is not supported, still request it; `data-seeding` Step 0 files the
capability ticket and decides on a workaround.

## 2. Client repo

Goal: learn what each screen and action needs, from the code that renders it.

Choose the client from the scenario: Android → `android`, iOS → `ios`, anything else → `frontend`.

For each surface the scenario names:

1. Find it from the text the tester sees. Search for the visible copy (section titles, button
   labels) in localized string resources, then follow the string to the component or screen
   that renders it.
   - Web: `frontend/packages/retailer/`, `packages/brand/`, `packages/brand-portal/`, and the
     packages they import.
   - Android: `strings.xml` resources, then the screen and its ViewModel, then the Retrofit API
     interface (files importing `retrofit2.http`).
   - iOS: `Localizable.strings` resources, then the view and the service that loads it.
2. Note the conditions that decide whether the surface renders: required login or account type,
   empty-state branches (what data must be present for the section to show anything), and
   feature-flag or setting checks.
3. Note the API calls the surface makes on load and on the scenario's action (for example the
   checkout or place-order call) and what the client sends with them. These are the entry points
   for the backend step.

## 3. Backend repo

Goal: learn the states and settings the data must satisfy.

1. Find the handlers for the API routes from the client step, then follow them to the service
   logic.
2. Record validations and eligibility rules the action must pass: required entity states (order
   state, account lifecycle, verification), required child records (payment method, shipping
   address), and relationships between entities.
3. Record settings that gate the behavior. Settings are declared in Kotlin setting configuration
   modules (`SettingConfigurationModule`) or FSL config. Trace the setting from where it is read
   to the branch it controls, and note which value the scenario needs. When the
   `setting-code-mapping` or `settings-environment-map` skills are installed, use them to check
   the staging/prerelease value. A setting that is already in the needed state in prerelease is
   not a requirement.

## Recording evidence

For each requirement you derive, keep the repo and file or symbol that decided it. List these in
`sources_checked` in the Step 8 output. Do not include source excerpts in the rewritten plan.
