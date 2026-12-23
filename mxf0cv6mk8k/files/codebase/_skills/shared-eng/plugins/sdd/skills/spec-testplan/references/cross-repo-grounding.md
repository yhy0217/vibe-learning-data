# Cross-repo grounding (surfaces and flows)

This skill lives in **shared-eng**; authoritative UI behavior and flow-thinking patterns for
e2e-style coverage live in the **`frontend`** repo. **Do not duplicate** those docs
here—**read them in place** (local clone or remote fetch).

## Mandatory frontend pass (every `/spec-testplan` run)

**Always** complete this pass **before** drafting **`## Test Plan`** scenarios—not only when the
FRD mentions “UI” or “web.”

1. Resolve **`FRONTEND_ROOT`** (see below).
2. Read **`generate-test-cases.md`** from that repo (local file or remote fetch).
3. Search **`frontend`** for routes, pages, packages, or components tied to this feature (use
   product language from PRD/FRD/EDD, **`tasks.md`** file paths, component names from EDD).
4. Use findings to set accurate **navigation**, **URLs**, **surface names**, and **auth/public**
   behavior in scenarios.

If the change appears **backend-only**, still run steps **1–3** and document results under **`## Internal notes` → `### Frontend inspection (mandatory pass)`** — e.g. **Frontend inspection:**
searched for `[terms]`; **no retailer/brand surfaces** matched (backend-only contract). Skipping
the search without documentation fails the skill checklist.

If **`frontend`** cannot be read at all, document **remote-only** or **blocked** with reason—do
not invent URLs from memory.

## Canonical link (single source of truth)

**Relative path inside `frontend` repo root:**

`.agents/skills/e2e-test-case-generation/references/generate-test-cases.md`

**GitHub (browser or share with reviewers):**

[Faire/frontend `generate-test-cases.md` on `main`](https://github.com/Faire/frontend/blob/main/.agents/skills/e2e-test-case-generation/references/generate-test-cases.md)

When **`main`** may drift, prefer reading from a **local checkout** at a known branch/SHA, or
fetch file contents via **`github-remote:fetch_github_file_contents`** (see
`references/environment-setup.md`) if no clone exists.

Optional: other files under
`frontend/.agents/skills/e2e-test-case-generation/references/` may refine behavior; consult
that directory if `generate-test-cases.md` points to them.

## Resolving the `frontend` repo root (`FRONTEND_ROOT`)

Try in order until one works:

1. **Sibling checkout:** `../frontend` relative to the **shared-eng** / spec workspace root
   (common local layout).
2. **User-provided path** for this session (absolute path to `frontend` repo root).
3. **Multi-root workspace:** another root folder named like `frontend`—use its path.
4. **Environment variable** if your team defines one (e.g. `FAIRE_FRONTEND_ROOT`)—only when
   documented in project `AGENTS.md` / team conventions.

If none apply: use **GitHub** or **`github-remote:fetch_github_file_contents`** for the path
above; note in **`## Internal notes` → Frontend inspection** (or **Scope → Assumptions /
unknowns** if you only need one line) that grounding was remote-only.

## Optional: reuse `spec-explore` output

If `.specs/{id}/.local/EXPLORATION.md` (or per-repo notes under
`.specs/{id}/.local/explore/`) exists from **`spec-explore`**, **read it first** for routes,
components, and repo pointers—then still consult **`generate-test-cases.md`** for how to turn
that into scenarios (states, edges, navigation discipline). Avoid redoing large exploration
when exploration artifacts already exist.

## What to take away for `test-spec.md`

After reading **`generate-test-cases.md`** (and exploration notes if present):

- **Navigation and surfaces** — accurate steps, not guessed URLs (still align with staging URL
  patterns from code when the FRD is vague).
- **Component-relevant states** — loading, empty, error, permission-denied, etc., when the
  linked guidance expects them.
- **Real-world flow shape** — entry points and ordering consistent with product usage, not
  only API-shaped narratives.

Record **residual gaps** (could not read `frontend`, branch mismatch, etc.) under **`## Internal notes` → Frontend inspection**.

## Prompt-table applicability (all 12 categories)

When filling the **prompt-table grid** in **`## Scope and Sources`** (see
`references/prompt-table-test-case-suggestions.md` and **`SKILL.md`** — **Prompt-Table Scenario
Guidance**), use **specs first**, then **frontend code** from the **mandatory frontend pass**, so
each category gets a **grounded** decision—not a guess.

**Always:** Inspect the **same route/feature folders** you identified during the pass
(`generate-test-cases.md`, routes, layout, parents). **No local clone:** Still fill every row;
cite FRD/EDD/tasks and write **`remote-only`** / **`no matching routes`** where code was not
available after fetch + search.

Use this map from **category → what to check** (adapt names to your codebase’s patterns):

| #   | Prompt category              | Ground with specs                          | Ground with `frontend` (every run — see **Mandatory frontend pass**)                                                              |
| --- | ---------------------------- | ------------------------------------------ | --------------------------------------------------------------------------------------------------------------------------------- |
| 1   | International & Localization | FRD locales, markets, copy scope           | i18n usage on touched strings/components; locale-sensitive formatting                                                             |
| 2   | Control vs. Treatment        | tasks.md flags, FRD rollout, EDD           | Flag/experiment reads on the render path (`references/experiments-and-rollouts.md`)                                               |
| 3   | Different Platforms          | FRD platforms (web/app/mWeb)               | Whether this route is web-only vs shared with native; responsive breakpoints                                                      |
| 4   | Intersecting Features/XPs    | FRD dependencies, market/Insider callouts  | Other flags/services on same surface; siblings from frontend overlap pass                                                         |
| 5   | Multi-User / Multi-brand     | FRD actors, sub-users, brands              | Permission/role guards, brand switcher, “acting as” flows touching this UI                                                        |
| 6   | Analytics                    | EDD/event contracts, FRD measurement       | `track`/analytics calls tied to this surface                                                                                      |
| 7   | Logged-out retailer          | FRD pre-auth / marketing scope             | **Route auth:** public vs behind login (route config, guards, redirects)—decides **logged-out scenario vs `N/A (auth-required)`** |
| 8   | Backwards Compatibility      | FRD non-goals, historical data, migrations | Less often in UI—prefer EDD/API notes; UI only if legacy states rendered                                                          |
| 9   | Error Handling               | FRD negatives, edge cases                  | Error/empty/loading UI, API failure handling on this surface                                                                      |
| 10  | Emails & Notifications       | FRD comms, triggers                        | Triggers may be BE-only—cite EDD/FRD if no FE surface                                                                             |
| 11  | Accessibility                | FRD a11y reqs                              | Interactive controls you touched; focus traps, semantics in components                                                            |
| 12  | Money-related                | FRD money flows, calculators               | Price/checkout/payout UI tied to this change                                                                                      |

**Outcome per row (pick one, no silent skip):**

- **`scenario`** — add at least one **`### Scenario`** (or equivalent) before returning; list **`S#`** ids in the Scope grid when finalized.
- **`N/A (grounded)`** — category does not apply; one-line **why** citing FRD/EDD/task **and**
  **what you checked** in `frontend` after the mandatory pass (e.g. “route requires auth—no public logged-out surface”).
- **`Deferred`** — only when blocked (missing doc access, legal-only email verification, etc.); say **what blocks** and **what would unlock** it.

If **`frontend`** could not be read, you may still complete the grid: mark findings
**`unknown — remote-only`** and prefer **`Deferred`** or narrow **`N/A`** only when specs clearly
exclude—do **not** default to skipping category **7** without stating why. **Never** skip the
attempt to read/search **`frontend`**—document the outcome instead.
