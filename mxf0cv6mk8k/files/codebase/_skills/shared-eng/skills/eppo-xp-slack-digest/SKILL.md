---
name: eppo-xp-slack-digest
description: Use when the user gives an Eppo experiment ID or Eppo URL, or asks for an Eppo/XP Slack digest, daily Eppo check-in, or paste-ready experiment summary for Slack.
metadata:
  id: 8c4d9f1e-2b3a-4c5d-8e9f-0a1b2c3d4e5f
  version: 1
  product_area: AI_TOOLS
---

# Eppo XP → Slack digest

## When this applies

User supplies a numeric **Eppo experiment ID** (or enough to find one) and wants paste-ready Slack text for a **daily check-in** (no tables, no bullet lists in the digest).

## Data: Eppo MCP (`user-eppo`) — **always two tools**

**`get_eppo_experiment_results` alone is not enough** for a correct digest: it often omits **`experiment_key`**, **human-readable experiment title**, and **which metric is primary**. Those come from **`search_eppo_experiments`**.

1. **Read both tool schemas** under the workspace MCP descriptors (`mcps/user-eppo/tools/`) before calling.
2. **Call `search_eppo_experiments`** and locate the row whose **`id`** matches the user’s experiment ID (search returns string `id`s). Paginate (`offset` / `limit`) or narrow with **`entity`** / **`tags`** if the default page does not include that experiment.
3. **Call `get_eppo_experiment_results`** with `{ "experiment_id": <number> }` (same ID as an integer).

### What each MCP tool supplies

From **`search_eppo_experiments`** (row whose `id` matches the experiment):

- Slack header **title** (display name): `experiments[].name`
- **DRI / setting** for git (`SETTING::segment`): `experiments[].experiment_key`
- **Which metric is primary** (for the ⭐ line): `experiments[].metrics[]` where `primary === true` — use that metric’s `name` to match a row in results

From **`get_eppo_experiment_results`**:

- **Link**, team, assignment window: `experimentUrl` (or `https://eppo.cloud/experiments/{experimentId}`), `teamName`, `assignmentStartDate`, `assignmentEndDate`
- **Lifts, CIs, stat sig, counts**: `variations[]` — use the **treatment** arm (`isControl` false). Per metric: `metricName`, `percentChange`, `confidenceIntervalLower`, `confidenceIntervalUpper`, `statisticallySignificant`, `assignmentCount`

**Merge rule:** Match **primary metric** from search to **`metricName`** on the treatment variation in `get_eppo_experiment_results` (names should align; normalize spaces if needed). All **numeric** lines in the digest come **only** from **`get_eppo_experiment_results`** treatment metrics.

**If search does not return the experiment** after reasonable pagination: say so, fall back to `{teamName} — XP {id} - {url}` for the header (using `teamName` from **`get_eppo_experiment_results`**), skip DRI until the user provides **`experiment_key`** or setting name, and resolve the ⭐ line with the user or best-effort from context.

**If the user only has a name/key and no ID:** search first to get `id`, then **`get_eppo_experiment_results`** as above.

## DRI line (optional but default)

Use **`experiment_key`** from **`search_eppo_experiments`** (not assumed on the results payload). If `experiment_key` contains a setting name before `::`:

1. Find the setting definition in the **repository that owns that flag** (for many Faire web experiments, `FE_*` settings live in **`Faire/frontend`** under paths like `packages/**/retailer-settings/src/SETTING_NAME.ts`; use `rg` / the user’s open workspace if unsure).
2. **Original author**: `git log --follow --format='%an %ae' --diff-filter=A -- <path>` (first commit that added the file).
3. Slack mention: use `@` + plausible Slack handle (often email local-part for `@faire.com`, e.g. `matthew.bojey@faire.com` → `@matthew.bojey`). If unsure, omit `@` and put GitHub name only, or ask the user.

If no setting file is found, omit the mention.

## Output format (exact structure)

Paste-friendly **plain text**. Do **not** use Slack `<url|label>` mrkdwn (often breaks when `|` is encoded or when pasting in the composer).

```text
{Experiment title} - {experimentUrl}  @{slack.handle}

{One VERY short sentence — see “Summary sentence” below.}

{metric lines — see below}
```

- **Blank line** after the header line, before the summary.
- **Two spaces** before `@` on the header if the user wants visual separation (one space is OK).

### Summary sentence

- **Length:** **VERY short** — aim for **~15–25 words max** (shorter is better). **Never** a paragraph; **avoid** long compound sentences.
- **Shape:** One breath. Prefer a **single** independent clause; at most **one** semicolon **only if** you cannot fit the thought otherwise (try harder to fit without it).
- **Job:** Skeptical, outcomes-focused: e.g. primary noisy / CI crosses zero, early sample, or the one stat-sig callout worth attention. **Details belong in the metric lines**, not here.
- **Anti-patterns:** No metric names, no exact percentages, no laundry lists — those are redundant with the lines below.

### Metric lines

- One metric per line.
- Normalize Eppo names: collapse repeated spaces to a single space.
- **Colon** before the numeric part: `Name: +X.XX% [lo, hi]`.
- Round **percent** and **CI bounds** to **two** decimal places. Include `+` for positive lifts.
- **No** Control/Variant columns; deltas + CI only (absolutes live in Eppo).

### Emoji rules

**Circle (significance + direction)** and **⭐ (primary)** are **orthogonal**: the primary metric can be white, green, or red; any non-primary line can be white, green, or red. Put **⭐ on the same line** as the circle, **immediately after** the circle emoji(s), only for the one metric that is primary in **`search_eppo_experiments`** (`metrics[]` with `primary: true`).

#### Circle prefix (pick one per row)

- `:white_circle:` — **not** statistically significant on treatment (`statisticallySignificant` false), **or** `percentChange` is **null**/missing, **or** exactly **0** (neither positive nor negative).
- `:large_green_circle:` — statistically significant **and** treatment **`percentChange` > 0** (positive lift vs control).
- `🔴` — statistically significant **and** treatment **`percentChange` < 0** (negative lift vs control).

#### Star suffix

- `⭐` — this row is the experiment’s **primary** metric (same metric name as in search). Omit `⭐` on every other row.

**Examples (shape only):** `:white_circle: ⭐ Primary metric: +10.05% [-8, 28]` (primary, not sig); `:large_green_circle: ⭐ Primary metric: +5.00% [1, 9]` (primary, sig positive); `🔴 Speed …: -1.43% [-2.5, -0.36]` (non-primary, sig negative).

Use treatment **`percentChange`** sign as-is for green vs red — **do not** flip colors because a metric is “better when lower” (e.g. CLS); the digest encodes **direction of the reported lift**, not product preference.

**Which lines to include:** always the **primary** metric row (with the correct circle + `⭐`). Add other treatment metrics that are **stat-sig** and/or that the user asked for, up to a **sensible cap** (~6–10 lines); deprioritize duplicate slices unless the user wants everything.

## Tone and content

- Summary: follow **Summary sentence** above — **VERY short** beats clever.
- Skeptical but fair in that one line; do not restate the table.
- No markdown tables or bullet lists **inside** the digest block.

## Checklist

- [ ] Called **`search_eppo_experiments`** and matched **`id`** to the user’s experiment
- [ ] Called **`get_eppo_experiment_results`** with **`experiment_id`**
- [ ] Header **title** and **`experiment_key`** came from **search**; **URL** / **team** / **metrics** from **results**
- [ ] Header uses **plain URL** + title, not `<url\|text>`
- [ ] **Primary** row: circle from **sig + sign** of `percentChange`; **`⭐`** after the circle; name from **search** primary + numbers from **results**
- [ ] **Non-primary** rows: same circle rules; **no** `⭐`
- [ ] Numbers rounded; colon format; normalized metric names
- [ ] Summary is **VERY short** (~15–25 words max); no metric names or % in the summary
