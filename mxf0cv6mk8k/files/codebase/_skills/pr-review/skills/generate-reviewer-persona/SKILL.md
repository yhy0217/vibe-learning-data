---
name: generate-reviewer-persona
description: Interviews the user to generate a personal reviewer-persona file used by interactive PR reviews to shape tone, focus areas, and verdict defaults. Use when the user asks to create a reviewer persona, personalize PR reviews, set up their PR review style, or runs `/pr-review:generate-reviewer-persona`.
metadata:
  id: 3e494b15-51b8-4823-bc6a-f074b4ebc4cf
  product_area: AI_TOOLS
  version: 1
allowed-tools:
  - Bash(${CLAUDE_PLUGIN_ROOT}/scripts/resolve-persona-path.sh *)
  - Bash(${CLAUDE_SKILL_DIR}/scripts/fetch-review-samples.sh *)
  - Bash(gh api user *)
  - Bash(gh api /user/teams *)
---

# Generate Reviewer Persona

Interviews the user and writes a `pr-review-persona.md` file that `github-interactive-pr-review` loads to shape tone, framing, focus areas, severity, verdict defaults, and example phrasings.

## Persona file locations

The resolver script picks the first candidate whose parent directory exists:

1. `~/.claude/pr-review-persona.md`
2. `~/.cursor/pr-review-persona.md`
3. `~/faire/.faire-reviews/pr-review-persona.md`
4. `./.faire-reviews/pr-review-persona.md` (workspace fallback)

## Workflow

### 1. Resolve persona path

```bash
TARGET_PATH=$(${CLAUDE_PLUGIN_ROOT}/scripts/resolve-persona-path.sh --write)
EXISTING_PATH=$(${CLAUDE_PLUGIN_ROOT}/scripts/resolve-persona-path.sh --read || true)
```

**Output:** `TARGET_PATH` (where to write); `EXISTING_PATH` (existing file, or empty).

### 2. Handle an existing persona

If `EXISTING_PATH` is empty, skip to step 3.

If non-empty: Read the file, show it to the user, ask via AskUserQuestion (single-select):

- `Replace` — overwrite with fresh answers
- `Edit (Recommended)` — pre-fill the interview from this file; confirm or change each section
- `Cancel` — exit

**Output:** chosen action; if `Edit`, the parsed prior answers are loaded as pre-fills.

### 3. Pre-fill from authoritative sources

1. `gh api user --jq .login` → user's GitHub login.
2. **Pod** — call `mcp__dev-portal__who_is` with the login. On success, capture `pod`, `pillar`, `area` for Q1. On unavailable/empty, silently skip; Q1 asks cold.
3. **GitHub teams** — `gh api /user/teams --paginate --jq '.[] | {slug, org: .organization.login, description}'`. Build `[{handle: "@{org}/{slug}", description}]` for Q3. Drop obvious org/membership teams (`department-*`, `pillar-*`, lone-pod membership); keep ambiguous ones and let the user prune in Q3.

**Output:** `{ pod, github_teams: [{handle, description}] }`. SME areas come from the user in step 4.

### 4. Interview

Ask each question below **one at a time, in order**, waiting for the user's answer before moving on. Use AskUserQuestion for every question — the auto-injected "Other" covers free-form input. Plain chat is for follow-ups after "Other" or "different" branches.

Patterns:

- **Single-select** — single-choice questions; mark a `(Recommended)` default where one applies.
- **Multi-select** — list-style answers. For an "I have nothing here" path, gate first with a single-select (multiSelect + "skip" is awkward).
- **Yes/No confirm** — pre-filled fields. Options: `Yes — {value} is correct` (Recommended), `No — different {field}`. On "No", follow up in plain chat for the correction.
- **Packaged philosophies** — multi-line policies (severity, REQUEST_CHANGES). Offer 2–3 named stances that span a real spectrum; verify they're genuinely distinct (e.g. "rarely" and "almost never" collapse).
- **Multi-tab subject areas** — when one question covers multiple categories (focus areas, won't-flag list), pass 1–4 questions in a single AskUserQuestion call. Each tab is a category with its own multiSelect of canonical items. Lets users tick across categories in one round-trip and surfaces granular options without a 16-item flat list.

Questions (all via AskUserQuestion):

1. **Pod** — yes/no confirm the dev-portal pre-fill.
2. **SME product areas** — gate single-select: `I have specific SME areas`, `Use plugin defaults` (Recommended). On the first, follow up in plain chat for a comma-separated list.
3. **GitHub teams you're tagged from** — show the pre-filled list from step 3 as a numbered markdown table. multiSelect AskUserQuestion: tick teams to **drop** as membership-only. Plain-chat follow-up if any descriptions need editing. AskUserQuestion caps at 4 options — for >4 teams, use multiple calls or plain chat with the table.
4. **Tone** — single-select: `direct`, `questioning`, `casual / friendly`, `formal`. No Recommended.
5. **Comment framing** — single-select: `leading questions`, `assertions`, `mix of both` (Recommended).
6. **Conciseness** — single-select: `terse`, `thorough`, `situational` (Recommended).
7. **Focus areas** — gate single-select first: `Pick specific areas`, `Use plugin defaults` (Recommended). On `Pick`, fire a single AskUserQuestion with 4 multiSelect tabs:
   - `Correctness`: `logic correctness`, `null-safety`, `error handling`, `concurrency / race conditions`
   - `Tests`: `test correctness`, `test overlaps`, `test coverage`, `flakiness`
   - `Code quality`: `naming / clarity`, `dependency direction`, `abstraction level`, `dead code`
   - `Architecture`: `module boundaries`, `event/RPC contracts`, `guice patterns`, `scope creep`
8. **Won't-flag list** — gate single-select first: `Pick specific skips`, `Use plugin defaults` (Recommended). On `Pick`, fire a single AskUserQuestion with 4 multiSelect tabs:
   - `Formatter / lint`: `formatter-handled style`, `import order`, `whitespace`, `line length`
   - `Naming`: `bikeshedding`, `casing preferences`
   - `Comments`: `missing comments`, `comment style`, `redundant comments`
   - `Out-of-scope`: `nit-level perf`, `refactor suggestions outside scope`, `unrelated cleanup`
9. **Severity framing** — single-select philosophies: `Standard` (Recommended — block: correctness/security; nit: style/preference; regular: design/quality), `Strict` (block: anything that could break prod), `Loose` (block: critical correctness only).
10. **Verdict preference** — two single-selects:
    - Default verdict: `APPROVE`, `COMMENT` (Recommended), `REQUEST_CHANGES`.
    - When REQUEST_CHANGES applies: `Liberally — any correctness or design issue`, `Reserved — only for things that must not ship` (Recommended — data loss, security, broken contracts), `Almost never — prefer COMMENT even for correctness`.

**Output:** structured answers for all 10 questions, held in memory for steps 5–9.

### 5. Offer a review-sample cross-check

AskUserQuestion (single-select):

- Question: "Want me to pull your recent GitHub PR review comments to cross-check this against how you already review? Nothing is saved without your confirmation per sample."
- `Yes — pull samples` (Recommended) — continue to step 6.
- `No — skip the cross-check` — skip to step 9.

**Output:** `SAMPLE_CONSENT` = `yes` or `no`.

### 6. Fetch review samples

```bash
${CLAUDE_SKILL_DIR}/scripts/fetch-review-samples.sh 15
```

Parse the JSON array. Entries: `{ pr, review_url, path, body }` — one entry per inline comment authored by the user. Review-level bodies (verdict stamps like "LGTM") are filtered at the script level.

**Output:** `SAMPLES` — list of recent inline review comments (may be empty).

### 7. Auto-curate and confirm

If `SAMPLES` is empty, skip to step 9.

1. **Auto-curate ≤4 inline comments** spanning voice variety (e.g. one leading question, one assertion, one technical-reasoning comment, one short observation). Prefer one comment per PR for diversity. Drop very short comments (<40 chars) that won't carry voice.
2. **Present the curated picks in plain markdown** as labeled samples (A / B / C / D), each with the body, PR reference, and a one-line characterization.
3. **Single yes/skip AskUserQuestion** — `Embed these as example phrasings (Recommended)` or `Skip — no example phrasings`. The user reviews the agent's picks in one click rather than ticking each sample.

**Output:** `CONFIRMED_SAMPLES` — the auto-curated list (if user confirmed) or empty (if skipped).

### 8. Calibrate interview answers against confirmed samples

For each discrepancy on **tone, framing, or conciseness** between `CONFIRMED_SAMPLES` and step 4's answers, ask a single-select preference question. Options: original answer, sample-implied alternative, middle option when one exists. Frame as "which would you rather the plugin default to?".

Example:

- Q: "You picked 'terse', but Sample C runs 3 sentences with technical reasoning. Which would you rather the plugin default to?"
- Options: `Terse — keep it as picked`, `Situational — terse for nits, thorough for patterns (Recommended)`, `Thorough`.

Skip calibration for severity, focus areas, and verdict unless a sample directly contradicts the answer.

**Output:** reconciled answers and a final list of sample phrasings.

### 9. Write the persona file

Render the persona using the template below and write it to `TARGET_PATH`.

**Output:** file at `TARGET_PATH`.

### 10. Report path and portability options

Print:

1. The absolute `TARGET_PATH`.
2. All candidate paths from `${CLAUDE_PLUGIN_ROOT}/scripts/resolve-persona-path.sh --list`.
3. Note: "If you review from another environment (e.g. Cursor when this was generated from Claude Code), copy the file to one of the other candidate paths so that environment can find it."

**Output:** user knows the file's location and how to make it portable.

## Persona template

Omit any section with no content (e.g. omit "Example phrasings" when `CONFIRMED_SAMPLES` is empty).

```markdown
# Reviewer Persona — {github_login}

_Generated {YYYY-MM-DD} via /pr-review:generate-reviewer-persona_

## Organizational context

- **Pod:** {pod}
- **SME areas:** {sme_areas_comma_separated}
- **GitHub teams I'm tagged from:**
  - `@{team_handle}` — {team_description}

## Review voice

- **Tone:** {tone}
- **Comment framing:** {framing}
- **Conciseness:** {conciseness}

## Focus areas

{focus_areas_bulleted}

## Won't-flag list

{wont_flag_bulleted}

## Severity framing

- **Block:** {block_criteria}
- **Regular comment:** {comment_criteria}
- **Nit:** {nit_criteria}

## Verdict preference

- **Default verdict:** {default_verdict}
- **Use REQUEST_CHANGES when:** {request_changes_criteria}

## Example phrasings

> {sample_body_or_inline_comment}
> — from {pr_ref}
```

## Troubleshooting

- **`gh api graphql` auth error**: ask the user to run `gh auth login` and retry step 6.
- **`resolve-persona-path.sh --write` exits 1**: no candidate parent directory exists. Ask which candidate to create, then retry.
- **`mcp__dev-portal__who_is` unavailable**: silently skip step 3 — pre-fill is best-effort.
