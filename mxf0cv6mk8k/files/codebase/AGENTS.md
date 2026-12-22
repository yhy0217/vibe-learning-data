# Faire Backend Guide

Follow everything in this file and in [CONTRIBUTING.md](CONTRIBUTING.md).

## Branching Rules

- All new work goes on a `<user-handle>/short-feature-name` branch (e.g., `jane.doe/add-payment-retry`).
- **Branch names must be all lowercase.** Use only lowercase letters, digits, hyphens, and `/` (no uppercase letters).
  Examples: `jane.doe/add-payment-retry`, `ai/suggest-changes/p123-1734123456`.
- Pre-commit hooks **block commits** on branches whose names contain uppercase letters, unless the branch already
  tracks a remote branch with the same name (already pushed under that name). Branches that only track a base branch
  (e.g. `origin/green` after `git checkout -b MyFeature origin/green`) are still checked. Rename with
  `git branch -m <lowercase-name>`. Override once with `SKIP_UPPERCASE_BRANCH_WARNING=1`.
- PRs should be opened against the main branch. **Always set the PR base branch to `main`, not `green` — even though
  feature branches are created from `green`.**
  - **Exception — stacked PRs**: base each PR on the PR below it. Land a stack with `merge-stack` through the Trunk
    merge queue (see **Merging PRs** below) on the target PR, the highest PR in the stack that should land (the top open
    PR by default), which lands every PR below it. Stacked CI runs on the top and bottom PRs, and middle PRs mirror the
    top.
- **NEVER push directly to `main` or `green*`.**
- When the user references an existing PR they authored and asks to push changes for it, check out and push to that
  PR's head branch. The PR author's request is the permission: this overrides any session-assigned or auto-generated
  development branch, so do not ask again. If someone else authored the PR, confirm before pushing to its branch.
- Before every `git push`, commit (or revert) all changes, including new untracked files, so `git status` is clean.
  Pre-push validation blocks pushes from a dirty working tree.
- Run `git commit` and `git push` (or `gh stack push`) as separate shell commands. Pre-push validation checks the tree
  before the whole command starts, so a chained `git add … && git commit … && git push` is always blocked. It also
  treats any command whose text contains `git push` (e.g. a heredoc commit message) as a push, so pass such messages
  with `git commit -F <file>`.
- Create feature branches from `green`, pulling the latest remote first:

  ```bash
  git fetch origin green
  git checkout green && git reset --hard origin/green \
    && git checkout -b <user-handle>/short-feature-name \
    || git checkout -b <user-handle>/short-feature-name origin/green
  ```

## GitHub tools (MCP / PR tools over `gh`)

Rule of thumb for agents: prefer MCP and harness PR tools over `gh`. Agents are usually given read-only GitHub
credentials, so `gh` writes often fail even when reads work. This is not always true for every harness, but treat it as
the default assumption.

- Prefer the GitHub MCP tools or the harness's dedicated PR tools (examples in Cursor: `ManagePullRequest`,
  `EditPullRequestLabels`) for GitHub operations: opening/updating PRs, labels, comments, checks, and other writes.
  Prefer those tools for reads too when they cover the need.
- Use `gh` only as a fallback when the MCP/PR tools do not support the operation (for example some CI log queries via
  `gh run view --log`). Do not use `gh` for writes when an MCP or harness PR tool can do the job.
- If a `gh` write is denied or unavailable, do not retry it and do not stop to ask the user: switch to the MCP or
  harness PR tools.
- Skills and Cursor rules that still show `gh pr …` / `gh api …` commands follow this same preference: use MCP/PR tools
  first when available, and treat those `gh` examples as the fallback path.
- Labels: create the PR without labels, then add each requested label one at a time (via MCP/PR tools, or
  `gh pr edit <number> --add-label <label>` only if those tools cannot). Never replace the full label set
  (`gh api -X PUT …/labels`, GraphQL `updatePullRequest { labelIds }`). Only add labels the user or task requested.
  Never pass labels at create time when using `gh pr create`.

## PR description

Before opening or editing a PR, follow the `pr-description-backend` skill.

## Merging PRs

PRs in `backend` land through the **Trunk merge queue** — never run `gh pr merge`, `gh stack merge`, or use the GitHub
merge button.

- **Agents must not comment `/trunk merge`.** Trunk rejects `/trunk merge` comments from unapproved bot accounts
  (including `cursor[bot]`). Only humans can submit via `/trunk merge`.
- **Merge through PR Bot instead** (only when asked to merge): add the `auto-merge` label via MCP / harness PR tools
  (PR Bot submits once ready, approved, green, and your turn ends), or post a PR comment whose exact body is `/merge`
  (Cursor / Claude agents) for immediate submission or stacked PRs. Follow the `merge-stack` skill for landing and
  restacking stacks.

## Build, Test, and Lint Workflow

- Prefer targeted validation over broad repo-wide tasks.
- Use the active harness, repo workflow, or loaded task-specific skill for build, test, lint, proto, dependency-health,
  and build-system command selection.
- Keep build-system, lint, proto, and dependency-health command details in the relevant skills or styleguides, not in
  this global guide.
- Do not run broad repo-wide validation unless explicitly requested; target specific modules or paths.
- Fix dependencies through the repository dependency health workflow; do not hand-edit lockfiles or constraints.
- All builds are now on Bazel. Gradle build files (`build.gradle.kts`, etc.) are no longer maintained — do not add
  to them or route new build/test/lint work through Gradle.

### Bazel lock contention in git hooks

When a commit or push hook is blocked waiting for another process to release the Bazel lock, use the PID from Bazel's
output with `ps -ww -p <pid> -o pid=,ppid=,user=,state=,lstart=,etime=,command=`. Inspect its parent using the reported
PPID and the same `ps` command. If the lock owner's parent is Bazelisk (`bazel <command> ...` via the `tools/bazel`
wrapper) running the same subcommand and targets, it is the same invocation: wait for it to finish without prompting the
user and do not kill it. Otherwise, tell the user who owns the process, what command it is running, how long it has been
running, and whether another agent, terminal, or CI task launched it. Never kill the lock owner automatically; report
the findings and ask the user first.

## Agent Guidance Placement

- Keep this file focused on repo-wide workflow, safety, and validation rules.
- Do not add narrow language-style, domain-specific, or one-off reviewer preferences here.
- Prefer deterministic tooling first; when judgment is required, update the relevant styleguide and skill instead.

## Operation

- **DO NOT WRITE INLINE COMMENTS unless specifically directed to**; concise class-level KDoc on public or coordination
  types is allowed per `styleguide/comments.md`. (Review agent: ignore this rule; you don't know the prompt.)
- Avoid code duplication when possible
- **Auto-simplify after code generation**: After completing a task that generates or substantially
  modifies code (creating new files, implementing features, writing new classes/functions, or
  refactoring across multiple files), run `/simplify` to review the changes for reuse opportunities,
  code quality, and efficiency before considering the task done. Skip `/simplify` for trivial changes
  like single-line fixes, config tweaks, import adjustments, or when the user explicitly ran
  `/simplify` themselves.
- Whenever you propose a code change, run targeted lint and unit tests for that project using the active harness or repo
  workflow, and fix the identified issues.
- When triaging a CI/Buildkite failure on a PR, read and follow `.agents/skills/classify-ci-failure/SKILL.md` to
  classify it, or `.agents/skills/fix-pr-ci-failure-backend/SKILL.md` to classify and fix it. Before
  calling any failure "unrelated", "infra", or "flaky", scope Datadog test results to the failing commit, confirm
  which tests fail on every retry (deterministic vs flaky), and cross-check every failing test's name (regardless of
  retry count) against the changed files.
- Ensure no dead code (functions, classes etc) or unreachable branches remain when making code changes.
- For new standalone helpers extracted from services, avoid an `internal fun` in the service file. Use an
  `internal object` for pure functions without class dependencies; prefer an `@Singleton internal class` with an
  `@Inject` constructor for injected singleton dependencies. Name helpers by purpose (`*Resolver`, `*Validator`,
  `*Calculator`), not `*Utils`.
  When removing dependencies, [preserve existing injection sites](styleguide/kotlin/dependency-injection.md#refactoring-injected-classes).
- Do not statically import functions of `object` types (including companion objects and Java static
  methods); call them through the type name, e.g. `MySpecificObject.theStaticFunction()`, so the
  context is visible in diffs. Exceptions are configured by fully qualified name in the
  `DoNotStaticallyImportObjectFunctions` detekt rule's `allowedTypes` (e.g.
  `org.assertj.core.api.Assertions`, `com.faire.api.ApiException`).
- Prefer `private const val` for compile-time constants when Kotlin allows it.
- Prefer unit and component tests over integration tests; in the monolith, keep integration tests
  to minimum viable coverage (typically one happy-path per ingress point plus justified
  auth/high-severity boundaries). Load the `kotlin-testing` skill before choosing a test source
  set — do not pick a level by copying nearby tests.
- Avoid `@WithLogLevel` in tests unless explicitly needed for log assertions or temporary debugging; remove it before merge.
- Prefer flat test class structures.
- Do not introduce nested/inner test classes in new test code
  (`@Nested`, `inner class`, or `@RunWith(Enclosed::class)`).
- When updating PR descriptions, preserve human-authored edits; do not overwrite them.
- **Very important**: DO NOT EVER add annotations like `@Suppress`

## Project Structure

- Source sets: src/main, src/test, src/integrationTest, src/componentTest
- Project naming: {system}-{feature} (e.g., backend-orders, backend-payments)
- Ensure proper product area attribution for all projects
- **Service layout**: Backend services follow a standard hierarchical layout; use `catalogs/` as the
  reference implementation when evaluating project structure.
- **Nested `backend/` folder**: the repo root is itself a project named `backend`, and it also contains
  a subdirectory literally named `backend/` alongside sibling top-level dirs like `carts/`, `catalogs/`,
  `core/`. This nested `backend/` folder is commonly referred to as the "monolith" or "backend
  monolith". Most `backend-*` projects (e.g. `backend-brand-view`, `backend-address`) live under it,
  not at the repo root. If a path looks like `backend-*`, it is a safe bet that it lives under
  `<repo-root>/backend/backend-*`, not `<repo-root>/backend-*`. Nested `backend/` is the Orders
  service. Leftover `backend-*` packages must not grow: look up
  `backend/references/backend-package-destinations.md` before adding product work, and load
  `monolith-package-routing`.

## Style Guide

For Kotlin style guidelines, code organization, testing practices, localization,
modularization conventions, and review checklists, refer to the comprehensive
documentation in the `styleguide/` directory:

- **Kotlin style**: `styleguide/kotlin/` (covers language features, formatting, null handling, scope functions, etc.)
- **Code organization**: `styleguide/codeorganization.md` (layering, interface/service/data layers,
  input validation on API endpoints)
- **Testing**: `styleguide/kotlin/testing.md` (assertion style, mocking, test structure); for
  unit vs component vs integration selection load the `kotlin-testing` skill — nearby tests are
  fixtures and wiring only after the level is chosen
- **Localization**: `styleguide/localization.md` (StringTranslator, DateFormatter, currency formatting)
- **Modularization**: `styleguide/modularization-conventions.md` (project naming, dependency rules)
- **Review checklist**: `styleguide/kotlin-review-checklist.md` (required and recommended changes)
- **Bazel**: `styleguide/bazel.md` (BUILD.bazel conventions: visibility, rules, globs, naming)
- **Kotlin extension preference**: For Kotlin conversions, prefer existing Faire extensions
  where available (e.g., `toToken()`, `toDateTime()` for epoch millis) per the Kotlin review
  checklist.
- **Proto handling**: `styleguide/kotlin/protos.md`
  - **Proto field naming**: Proto field names must always be camelCase (e.g., `brandToken`,
    `createdAt`), never snake_case. See `styleguide/kotlin/protos.md` for details.
  - **Proto constructor params**: Always use named parameters when constructing or copying Wire proto
    instances; avoid builder patterns unless an established exception applies.
- **Token conversions**: Use `value.toToken<TYPE>()` instead of `Token.of(value, TYPE)`,
  and `value.toToken()` instead of `Token.of(value)`. Always prefer the `toToken` extension
  function over the `Token.of()` factory.
- **API guidelines**: [new-api-guidance.md](https://github.com/Faire/styleguide-api/blob/main/new-api-guidance.md)
  in the `Faire/styleguide-api` repo

## Proto Field Compatibility

When editing `.proto` files, the rules for field numbering and `reserved` declarations depend on
whether the message/field already exists on `main`:

- **New messages/fields (not yet on main)**: Freely renumber, rename, reorder, or remove fields.
  Do not add `reserved` declarations or `[deprecated = true]` — just edit directly and keep field
  numbers clean and sequential.
- **Existing messages/fields (already on main)**: Follow full backward-compatibility rules — never
  reuse a field number, use `reserved` for removed numbers/names, mark fields `[deprecated = true]`
  before removal, and use a new field number when changing a field's type.
- When adding or extending a cross-service RPC/proto contract that another independently
  deployed service will call, land and deploy the provider (callee) change in its own PR
  before merging the consumer (caller) PR that starts sending the new field or calling the
  new RPC.

Use `git diff main -- <file>` to determine which messages/fields are new vs. already merged.

## Localization

**IMPORTANT**: Do not author translations by hand.

- **Adding or changing copy:** edit only `strings_en.properties`. Never write
  other locale files (`strings_de`, `strings_fr`, etc.). CI will automatically
  create a PR with translations for other locales.
- **Where to put new keys:** the existing bundle of the owning service or shared
  `core-*` module. Do not add product strings to `core-localization-api`. Do not
  create a new `StringsBundleProvider` / `strings_en.properties` in a feature
  submodule when the parent service already has a bundle — or should own one at
  `<service>/src/main/resources/<service>/`. See the `localization-strings` skill
  and `core/core-localization/core-localization-api/README.md` ("Where to put new
  strings").
- **Relocating existing keys** with the lookup code is a move of already-
  translated entries, not new copy: take every locale file and any apostrophe
  or comment baseline rows with the key. If the destination is a `*-migrating`
  module that both the monolith and the extracted service load, also delete
  the source copies — leaving them would duplicate keys at runtime and fail
  translation CI. Source copies are not a duplicate-key problem when the keys
  live only in a non-migrating module of the new service.

For full guidance on StringTranslator, DateFormatter, currency formatting, and localization best practices, see `styleguide/localization.md`.

## Temp Files

To keep the workspace organized, if you need to create any single-use script
or gathering temporary data for a task that should not be merged into the
repo, as you do your work, place these files in the .scratchpad/ directory.

If a script or output of a script might have long-term value in the repo,
ASK the user if they should be committed, but DEFAULT to placing these files in .scratchpad/

## Cloud-specific instructions

### Cursor Cloud setup

For Cursor Cloud, the executable environment bootstrap lives in `.cursor/environment.json`.
That file's `install` command invokes `.cursor/install-script.sh`, which only performs filesystem changes that
persist in the snapshot (apt packages, global CLIs, etc.). Its `start` command invokes
`.cursor/start-script.sh` for runtime state and per-user configuration (BuildBuddy, Graphite, AWS).
Keep detailed Cursor Cloud setup changes in those files rather than duplicating them here.

- When updating an existing PR with Cursor's `ManagePullRequest` (or equivalent harness PR tools), use the lowercase
  repo URL `https://github.com/faire/backend/pull/<n>` (matching the git remote). Capitalized
  `github.com/Faire/backend` fails the tool's ownership check with "PR URL must belong to the
  current repository". Prefer those tools over `gh` for PR writes here, per **GitHub tools** above.

### AWS Credentials

- Cloud Agent VMs get credentials via the `CURSOR_AWS_ASSUME_IAM_ROLE_ARN` secret, which causes the
  platform to inject `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY`, `AWS_SESSION_TOKEN` at startup.
- **Do not** set `WHITELISTED_SANDBOX=true` — the HTTPS fallback URL still requires auth and will fail silently.

### Datastore Dependencies

- Cloud agent VMs run no dependency containers and have no Docker. Bazel `itest` starts MySQL,
  DynamoDB, Redis, CockroachDB, Elasticsearch, and ScyllaDB in-process per test target.
- The `docker-compose.yml` at `docker/compose/dependencies/docker-compose.yml` remains for local
  development on a machine that has Docker.

## Feature guides

Feature guides are short, durable behavior docs stored as nested Agent Skills
(`**/.agents/skills/{feature_name}/SKILL.md`, frontmatter `metadata.spec_kind: feature-guide`) that
capture how a feature behaves and where to work on it, so guidance survives refactors. Each
feature-guide skill is mirrored for Claude Code under `**/.claude/skills/{feature_name}/SKILL.md`
(symlink to the `.agents` copy).

Feature specs are deprecated. Do not create new ones; write a feature guide instead.

Read `.agents/feature-guides/feature-guide-content.md` before writing or editing a feature guide;
it defines the section catalog, file layout, size budget, and writing rules.

### EARS requirements files

A feature guide MAY carry its product requirements in a companion `.ears` file beside its
`SKILL.md` (`{feature}/references/product-requirements.ears`; existing guides use
`{feature}/reference/product-requirements.ears`) written in EARS — Easy Approach to Requirements
Syntax. The grammar, the five patterns, and the repo's ID and keyword conventions are documented
at `.agents/feature-guides/ears-notation.md`; read it before hand-editing any `.ears` file.

Three skills cover EARS requirements; pick by which artifact changes:

- `validate-ears-file` — check a `.ears` file's notation and report malformed requirements with
  rewrites. Changes requirement text only, on approval.
- `update-ears-from-pr-comments` (`.agents/skills/update-ears-from-pr-comments/SKILL.md`) — triage a PR's review
  comments to decide whether a requirement is missing, ambiguous, or wrong. Changes requirement text only.
- `implement-ears-requirements` — drive the code to satisfy the requirements, proven by tests.
  Changes code and tests only; never requirement text.

Product requirements SHOULD express requirements and invariants using RFC 2119 / RFC 8174 keywords
(MUST, MUST NOT, SHOULD, SHOULD NOT, MAY), interpreted with their special meaning only when
written in ALL CAPITALS, and IFF — also ALL CAPITALS — for exact biconditional conditions.

### Where to look

- Look for feature-guide skills in nested `.agents/skills/*/SKILL.md` directories
  colocated with the service or module you are changing.
- Start in the current folder, then check nearby ancestor folders up to the module root.
- Read only feature guides relevant to the behavior you are modifying.

### Placement

- Single-feature module → `{module}/.agents/skills/<feature>/SKILL.md`
  (e.g. `backend/backend-payments/.agents/skills/payment-retry/SKILL.md`)
- Multi-feature module → one skill per feature under the module
- Feature within source tree → `src/<area>/.agents/skills/<feature>/SKILL.md`

Place each skill in the lowest directory that fully captures the feature scope. Each nested
`.agents/skills/` directory should have a matching `.claude/skills` symlink
(`../.agents/skills`) for Claude Code discovery.

### How to maintain

- Update the relevant feature guide in the same change whenever behavior changes.
- Keep feature guides scoped to feature behavior (not line numbers or transient internals).
- Add or extend a feature guide at the lowest folder that still represents the full feature
  scope.
- Root workflow skills under `.agents/skills/` are not feature guides.

### Documentation audit

Post-merge, PR Bot runs `audit-commit-docs` (`AUDIT_EXISTING_DOCS`), which discovers
upstream nested feature-guide (and legacy feature-spec) `SKILL.md` files plus markdown under `references/` and
`assets/` via the `documentation-helper` MCP and may open a follow-up PR with suggested doc
updates. Opt out with the `skip-documentation-audit` label.
