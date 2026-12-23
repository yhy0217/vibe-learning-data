# Update Service Extraction Status

This skill refreshes the parts of a `SERVICE_EXTRACTION.md` that can be derived
mechanically from the codebase (module list, migrating entities, source-of-truth-routed
surfaces, monolith residents, etc.). Narrative content (Summary, Known Cross-Service
Dependencies, Ordering Constraints, curated feature tables) is **never
modified** by this skill.

The skill is designed to run both ad-hoc (a human asks for a refresh) and
non-interactively (an automation / scheduled job spawns an agent with this skill loaded
and a service directory as input).

## Document scope

`SERVICE_EXTRACTION.md` is a **present-tense snapshot** of where the extraction
stands today. It answers "what features are in the service right now? what's still
in the monolith? what does the service currently talk to?". It does **not** carry
forward-looking analysis or aspirational ownership claims; those live in adjacent
docs:

| Document                | Tense           | Owns                                                                                 |
| ----------------------- | --------------- | ------------------------------------------------------------------------------------ |
| `SERVICE_BOUNDARY.md`   | Aspirational    | What the service should and shouldn't own when extraction is complete.               |
| `SERVICE_EXTRACTION.md` | Present-tense   | What lives in the service today, what's still in the monolith, current interactions. |
| Service design doc      | Forward-looking | Migration plan, per-feature blocker analysis, planned resolutions, rollout sequence. |

When the agent encounters content that obviously belongs in the design doc
(e.g. multi-paragraph "planned resolutions" lists for features that haven't moved
yet, detailed dependency-by-dependency extraction sequences), do **not** edit it —
this skill never modifies narrative — but flag it in `WARNINGS` so a human can
move it.

## Conciseness contract

`SERVICE_EXTRACTION.md` is meant to be **loaded as orientation by another agent
working on a different task**. That agent is doing something specific — adding
an endpoint, debugging a flow, planning the next migration step — and just
needs a quick read on what the service is and where the migration stands.

It is **not** a comprehensive index of the codebase. The reading agent has its
own tools (`Explore`, `Grep`, `Glob`) for digging into specifics. Loading this
doc should orient them in seconds, not push them up against their context budget.

Concretely:

- **Feature descriptions are 1–2 sentences max.** Say what the feature is, not
  every subsystem inside it.
- **Migration-status sub-paragraphs are terse.** Say what is and isn't owned
  yet at a coarse-grained level. Don't list class names, job names, entity
  names, or table names.
- **"What still lives in the monolith"** is a one-line bullet per feature.
- **"Cross-Service Interactions"** is a one-liner per interaction.
- When a new feature is discovered, the agent drafts a 1–2 sentence description
  from in-repo documentation (READMEs, KDoc,
  settings `docs`, headers of role-suffix classes). Drafts must still respect
  the length and "no class enumeration" rules below.
- The class-name hints the skill emits in `WARNINGS` for new features that
  **could not** be auto-drafted (see Step 5 `features`) are **only for the
  human author's research**, not material to copy into the doc.

When an agent reading the doc needs class-level detail (e.g. "where exactly is
`CreateUpmarketPlusLeadAction` wired up?"), it should `Explore` or `Grep` from
the feature module path. The doc tells it which module to look in; the codebase
tells it the rest.

If the agent running this skill notices the doc has slipped into class-level
enumerations (e.g. parenthetical lists of `*Action`, `*Service`, `*Job`,
`*Sender` names in feature descriptions or migration-status text), surface this
in `WARNINGS` so a human can trim it. Do **not** edit the prose itself — that's
off-limits.

## When to use

- User asks to update / refresh / sync a service's `SERVICE_EXTRACTION.md`.
- User asks "what's drifted in `<service>`'s extraction doc?".
- An automation invokes this skill on a service path on a cadence.
- User asks to onboard a new service's `SERVICE_EXTRACTION.md` to the auto-update flow.

## Boundaries (not in scope)

- Editing `SERVICE_BOUNDARY.md`. That file is the desired end-state and stays
  human-authored.
- Package-level domain inventories. Do not maintain or regenerate a `domains`
  list of packages under the service source tree; owned product areas belong in
  `SERVICE_BOUNDARY.md`.
- Editing narrative sections of `SERVICE_EXTRACTION.md` (`## Summary`,
  `## What Still Lives in the Monolith`, `## Cross-Service Interactions`,
  `## Ordering Constraints`, curated feature descriptions and
  migration-status sub-paragraphs inside the `features` markers). These are
  **off-limits** even if they look stale.
- Opening a PR. The skill ends at "the file is updated and a drift report has been
  printed". Anything that wraps this skill (cron, `gh pr create`) is out of scope.
- Inferring service architecture or ownership decisions. The skill only reflects what
  the code currently says.
- Treating leftover `backend-*` modules as Orders-owned features. Nested
  `backend/` already holds code that must leave; those directories are
  not `features`. See
  [`update-status/occupancy-is-not-ownership.md`](update-status/occupancy-is-not-ownership.md).

## Inputs

The skill takes one input: the path to a service directory (e.g. `retailers/`,
`crm/`). If `<service>/SERVICE_EXTRACTION.md` does not exist yet, Step 1 below
bootstraps it.

If the user did not specify a service path, ask them which service before proceeding.
Do not guess.

## Workflow

### Step 1 — Bootstrap `SERVICE_EXTRACTION.md` if it does not exist

If `<service>/SERVICE_EXTRACTION.md` is missing, create it from the template below
before proceeding. If the file already exists, skip this step and go straight to
Step 2.

When bootstrapping:

1. Derive a human-readable service name from `<service>` (capitalize the last path
   segment; for known acronyms like `crm`, use the uppercased form: `CRM`). If you're
   unsure, pick a reasonable guess and tell the user to adjust the title after the run.
2. Check whether `<service>/SERVICE_BOUNDARY.md` exists. If it does not, tell the
   user (in the final summary) that they should create `SERVICE_BOUNDARY.md`
   separately — that file is not in scope for this skill.
3. Write the bootstrap template from
   [`update-status/bootstrap-template.md`](update-status/bootstrap-template.md) to
   `<service>/SERVICE_EXTRACTION.md` (substitute `<service>`, `<Service>`, and
   `<SERVICE>` with the appropriate casings). If `SERVICE_BOUNDARY.md` does not exist
   yet, leave the reference as-is and surface the missing file in the
   `WARNINGS` block of the drift report (see Step 6).

4. Note the bootstrap in the drift report under a new `BOOTSTRAP` block (see
   Step 6). Then continue to Step 2 — the same run that created the file should
   also populate the `features` and `service-infrastructure` sections from the
   codebase.

The template intentionally includes only the `features` and `service-infrastructure`
auto-generated sections because those are the most universally applicable. Other
sections (`migrating-entities`, `sot-surfaces`, `monolith-residents`) are opt-in:
the human who set up the service can add their markers + uncomment the matching
config field once the service adopts those patterns. See
[`update-status/onboarding.md`](update-status/onboarding.md).

Do **not** invent a package-level `domains` inventory in `SERVICE_EXTRACTION.md`.
Owned product areas and authoritative data belong in `SERVICE_BOUNDARY.md`.

### Step 2 — Read the service-extraction config

Open `<service>/SERVICE_EXTRACTION.md`. The first HTML comment block at the top of the
file is the per-service config and looks like this:

```markdown
<!-- service-extraction-config
service-root: crm
monolith-modules:
  - backend/backend-brand-crm
migrating-entity-base-classes:
  - DbCrmMigratingEntity
  - DbCrmMigratingReplicatedEntity
sot-setting-prefix: CRM_SERVICE_AS_SOURCE_OF_TRUTH_
-->
```

Every field is optional except `service-root`. Fields that are missing simply mean the
corresponding auto-generated section does not apply to this service. **Do not invent
values for missing fields**, and do not skip the run if optional fields are missing.

If `service-root` is `backend`, read
[`update-status/occupancy-is-not-ownership.md`](update-status/occupancy-is-not-ownership.md)
before Step 5. That path is only for nested `backend/`. Do not add leftover
modules as owned features. Do not look for a config flag or marker.

`service-domain-package` and `auto-generated: domains` are **retired**. If either is
still present, do **not** regenerate a domains list. Leave existing marker content
untouched and add a `WARNINGS` entry that package-level ownership belongs in
`SERVICE_BOUNDARY.md` and that the domains markers / config field should be removed.

If the config block is missing entirely (e.g. someone manually deleted it from an
existing file — Step 1 always emits one when bootstrapping), stop and tell the user:
"This service's `SERVICE_EXTRACTION.md` is missing its `service-extraction-config`
block. See the 'Onboarding a new service' section of the
`service-extraction` status route."

### Step 3 — Locate the auto-generated sections

Each auto-managed section in `SERVICE_EXTRACTION.md` is wrapped in matching HTML
comment markers:

```markdown
<!-- BEGIN auto-generated: <section-name> -->

...content...

<!-- END auto-generated: <section-name> -->
```

The recognised section names are:

| Section name             | What it contains                                                                      |
| ------------------------ | ------------------------------------------------------------------------------------- |
| `features`               | Modules under `<service-root>/`, grouped by detected feature key                      |
| `service-infrastructure` | Cross-cutting modules under `<service-root>/` that don't belong to a specific feature |
| `migrating-entities`     | Classes extending any base class named in `migrating-entity-base-classes`             |
| `sot-surfaces`           | Settings whose name starts with `sot-setting-prefix`                                  |
| `monolith-residents`     | Top-level packages under each path in `monolith-modules`, grouped by module           |

**Only sections that have BOTH a config field AND a marker pair in the file are
regenerated.** A service can opt into one section at a time. If a marker pair exists
without the corresponding config field, leave that section alone and surface it in the
drift report under "WARNINGS".

Retired / never regenerate: `domains` (and config field `service-domain-package`).
Package inventories are not part of extraction status; document owned product areas
in `SERVICE_BOUNDARY.md` instead.

### Step 4 — Preserve curated content

Most auto-generated sections mix curated prose with mechanically-derived content. The
agent must parse what's already there, identify the curated parts, and only regenerate
the mechanical parts.

#### `features` section

Each feature is a top-level bullet that looks like:

```markdown
- **Insider** — Insider free-shipping membership for retailers, including coverage
  computation, sign-up, renewal, and refresh.

  _Modules in the service:_ `retailers-insider`, `retailers-insider-api`.

  _Migration status:_ Coverage computation and the public API live in the service;
  legacy free shipping and membership handling still in monolith.
```

Parse the existing marker-bounded content into a per-feature map keyed by the bolded
feature display name. For each existing feature block, capture:

- **Display name** (the bolded text after `- **`).
- **Description** (the prose between the em-dash on the heading line and the next
  blank line).
- **Migration-status sub-paragraph** and any other non-`_Modules in the service:_`
  sub-paragraphs.

When emitting the new content:

- If the feature key (computed from a module's name; see Step 5 `features`) already
  exists in the map and its description is not a placeholder, **reuse the display
  name, description, and all curated sub-paragraphs verbatim**. Replace only the
  `_Modules in the service:_` sub-paragraph with the freshly-derived module list.
- If a feature is new, draft a 1–2 sentence description (see Step 5 `features`
  → "Determine the description"), emit the auto-generated `_Modules in the
service:_` line, and nothing else. Surface new features in the drift report.
- If a feature in the map has no remaining modules in the codebase, drop the entire
  bullet (record under `~ removed feature` in the drift report).

A "placeholder" description is `_TODO: describe feature_`, `TODO`, empty, or any
italicised-only TODO-style text. Re-derive these on each run; do not preserve them.

#### `service-infrastructure` section

This section is a flat bullet list keyed by module name, identical in shape to the
old `modules` section. The same per-module description-preservation logic applies:

- Preserve curated descriptions verbatim, where "curated" means non-placeholder.
- Re-derive placeholder descriptions following the signal chain in
  Step 5 `service-infrastructure`.
- Drop modules no longer in the codebase.

#### Other sections

The same general rule applies elsewhere:

- For sections whose entries include human-authored prose, parse into a key-keyed
  map and preserve curated values; re-derive placeholders.
- For purely-mechanical sections (e.g. `sot-surfaces`, which is just a list of
  setting names), regenerate from scratch.

### Step 5 — Regenerate each enabled section

Run the section-specific procedure for each section that has both a marker pair and
the relevant config field. **Read
[`update-status/regenerate-sections.md`](update-status/regenerate-sections.md)** before
regenerating — it contains the full procedures for `features`,
`service-infrastructure`, `migrating-entities`, `sot-surfaces`, and
`monolith-residents` (module discovery, feature-key rules, auto-drafted descriptions,
and drift-report hints for new features).

Replace the content between the markers in place. Do not touch the markers themselves.
Sort entries deterministically (alphabetically by name) so reruns produce stable diffs.

### Step 6 — Print the drift report

After writing, print a structured report to the agent's output. This is the skill's
machine-readable contract — wrappers (cron, PR-opening scripts) parse this to decide
whether to act.

```text
=== Service Extraction Drift Report: <service-root> ===
BOOTSTRAP:
  (file already existed)
FEATURES:
  + <feature-display-name-added>
  - <feature-display-name-removed>
  ~ <feature-display-name-with-changed-modules-or-description>
SERVICE_INFRASTRUCTURE:
  + <module-name-added>
  - <module-name-removed>
MIGRATING_ENTITIES:
  + DbXxx
SOT_SURFACES:
  (no change)
MONOLITH_RESIDENTS:
  - backend/backend-brand-crm/com.faire.brand.crm.<old-package>
WARNINGS:
  (none)
```

Rules for the report:

- The `BOOTSTRAP` block is always present. Write `(file already existed)` if Step 1
  was a no-op, or `(created from template; SERVICE_BOUNDARY.md present|missing)` if
  Step 1 created the file. A wrapper script can treat anything other than
  `(file already existed)` as "this is a brand-new doc — open a PR even if every
  other block is `(no change)`".
- One block per recognised section name (in the order listed in Step 3).
- Use `+` for added, `-` for removed, `~` for changed (e.g. preserved description was
  used for a renamed/moved module).
- If a section is enabled and unchanged, write `(no change)`.
- If a section is not enabled (no marker pair, or no config field), omit it.
- Never emit a `DOMAINS` block. If retired `domains` markers or
  `service-domain-package` remain, note them only under `WARNINGS`.
- If a marker pair exists without a config field, or vice versa, list it under
  `WARNINGS` with a one-line explanation.
- If `SERVICE_BOUNDARY.md` is missing, list it under `WARNINGS` so the human
  reviewing the PR knows to follow up.

### Step 7 — Stop

The skill ends here. **Do not commit, do not push, do not open a PR.** A wrapper
(cron, automation) is responsible for those side effects and may treat any output
without `(no change)` in every block as "open a PR with these changes".

## Off-limits sections

Never modify content outside an `auto-generated` marker pair. Specifically, do not
edit any of these sections, even if you notice they are stale:

- `## Summary`
- `## What Still Lives in the Monolith`
- `## Cross-Service Interactions` (or the legacy `## Known Cross-Service Dependencies`)
- `## Ordering Constraints`
- Curated feature descriptions and migration-status sub-paragraphs inside the
  `features` markers (only the `_Modules in the service:_` line is owned by the
  skill)
- Any prose under a `##` heading that is not enclosed in markers

If a narrative section appears clearly stale, mention it in `WARNINGS` so a human can
follow up. Do not edit it.

## Onboarding a new service

See [`update-status/onboarding.md`](update-status/onboarding.md).

## Bundled references

| File                                                                                         | When to read                                    |
| -------------------------------------------------------------------------------------------- | ----------------------------------------------- |
| [`update-status/bootstrap-template.md`](update-status/bootstrap-template.md)                 | Step 1 — creating a new `SERVICE_EXTRACTION.md` |
| [`update-status/regenerate-sections.md`](update-status/regenerate-sections.md)               | Step 5 — regenerating marker-bounded sections   |
| [`update-status/occupancy-is-not-ownership.md`](update-status/occupancy-is-not-ownership.md) | Nested `backend/` / leftover occupancy          |
| [`update-status/onboarding.md`](update-status/onboarding.md)                                 | Adding a service to the auto-update flow        |

## Idempotence and safety

- Auto-drafted feature descriptions become curated content on the next run:
  Step 4 preserves any non-placeholder description verbatim, so a draft is
  written exactly once per feature. Subsequent runs leave it alone unless a
  human edits or removes it (or replaces it with a placeholder, which triggers
  re-derivation).
- Running the skill twice in a row with no codebase changes must produce zero file
  changes. Test this before committing changes to the skill.
- The skill must never delete a marker pair, change a marker name, or move content
  outside its marker.
- The skill must never edit `SERVICE_BOUNDARY.md`.
- All ordering inside generated content is alphabetical, so reruns produce stable
  diffs.
