---
name: test-spec-review
description: >
  Automated test spec reviewer for Faire's brand and platform features. Mimics the
  review process performed by senior test engineers in #test-spec-reviews. Use this skill whenever someone asks to: review a test
  spec, run a test spec review, check a test spec for completeness, review specs waiting
  for review, or audit test plans in the Notion test spec library. This skill queries the
  Notion test spec database, reads the spec and linked artifacts, then produces
  structured reviewer feedback with actionable suggestions and missing test cases.
metadata:
  product_area: AI_TOOLS
  id: 39815df4-942b-4dc0-946f-63d477a21176
  version: 9
compatibility: "Requires Notion MCP (notion-query-database-view), Slack MCP (slack_read_channel, slack_send_message_draft), web_fetch, web_search"
---

# Test Spec Review Skill

> **Read `references/reviewer-patterns.md`, `references/review-checklist.md`, and
> `references/severity-rubric.md` before starting any review.** Those files encode
> recurring feedback patterns, the full review rubric, and what to publish vs keep
> internal. For output shape, see `references/review-output-template.md` and
> `references/output-examples.md`.

This skill automates the test spec review workflow that test engineers perform for every
spec posted to **#test-spec-reviews** (channel ID: `C01JA7CNEFR`) in the
faire-wholesale Slack workspace.

---

## When to Run

1. **Single spec** — a Notion URL is given: "review this test spec: [link]"
2. **Batch sweep** — "review all specs waiting for review" → query for `Status = "Waiting on review"`
3. **Slack trigger** — new message in #test-spec-reviews cc'ing a test engineer reviewer

---

## Step 0: Determine Scope

- Direct Notion URL given → skip to **Step 2**.
- Batch sweep requested → run Step 1, then loop through each `Waiting on review` spec.
- Triggered by Slack message → extract the Notion URL from the message, then continue.

---

## Step 1: Query the Notion Test Spec Library

**Database view URL:**

```text
https://app.notion.com/p/faire/0117848f4b8249de99c1ad729d79f344?v=c400de6fe6a446908f4dcb3820d68d60
```

Use `notion-query-database-view` to fetch specs. Parse the JSON response — results
are nested in `results[0].text` as a JSON string.

Filter to specs where `Status` is `"Waiting on review"`. Extract for each spec:

- `Name` — spec title
- `url` — the spec's Notion page URL
- `Eng Spec` — engineering spec link
- `PRD link` — PRD link(s) (may be an array)
- `Designs` — Figma or design link(s)
- `Epic link` — JIRA or Linear epic link
- `DRE` — assigned test engineer (user reference)
- `AI Co-authored` — whether AI was used to draft the spec
- `_prompts_db_link` — array of Notion sub-page URLs, one per prompt row (this is
  the live checklist; each URL is a separate Notion page containing the prompt
  text, its check-off status, and any linked test cases)

---

## Step 2: Read Supporting Artifacts

For each spec being reviewed, attempt to read **all three artifact types** — eng spec /
PRD, designs, and JIRA/epic — using `web_fetch` **before** reading the test spec itself.
This context is essential: without it the review cannot reliably catch scope gaps.

### 2a. Read the Eng Spec and PRD

For every URL in `Eng Spec` and `PRD link`, use this two-attempt fetch strategy —
apply it for every Notion URL throughout the review:

**Notion fetch strategy:** (1) Try `web_fetch` first. (2) If that fails or returns
empty/auth-blocked content and the URL is a Notion page (`app.notion.com/...` or
`notion.so/...`), retry with `Notion:notion-query-database-view` passing the page
URL directly — this tool reads individual Notion pages, not just database views.
Only declare a URL unreadable after both attempts fail.

For GitHub URLs (`github.com/Faire/...`): `web_fetch` only — if it 404s or auth-
blocks, mark as inaccessible after the single attempt.

**If any eng spec or PRD link is absent or unreadable** (fetch fails, auth error,
empty response, or page redirects to a login wall), continue the review with all
available evidence. Add one 🟡 action item identifying the document(s), URL(s), and
reason access or linking is needed. State that requirements and scope coverage could
not be fully verified; do not infer missing test cases from unavailable content.

Once successfully read, extract: feature summary, scope of changes, user personas
affected, platforms (web/mobile/admin), key data flows, API changes, experiment
flags/settings, rollout strategy, acceptance criteria.

### 2b. Read the Designs

For each URL in the `Designs` field:

- For Figma URLs: (1) If the Figma MCP is available, use it — do NOT use
  `web_fetch` for Figma. (2) Only if the MCP is not connected, try `web_fetch`, and
  record a login wall or other failure as unavailable context.
- For Notion-hosted design docs: apply the Notion fetch strategy from 2a.

**If a Figma design link is present but unreadable** (MCP not connected or auth
failure), continue with the accessible spec and supporting artifacts. Do **not** add
a `[Design]` action item — use the Figma note in `references/review-output-template.md`.

For other unreadable design links (Notion-hosted, etc.), add one 🟡 action item asking
the author to restore access or attach the relevant frames.

If `Designs` is **empty** and the feature appears to be non-UI (e.g., backend-only,
data migration, email logic): proceed — no design review needed.

If `Designs` is **empty** but the feature summary or eng spec describes UI changes:
→ Flag as 🟡 Suggestion: "Feature appears to have UI changes but no design link is
provided. Add a Figma link or confirm designs are not applicable."

Once successfully read, extract: new UI components, viewport-specific layouts (mobile
vs desktop), empty states, error states, loading states, edge case states.

### 2c. Read the Epic / JIRA Link

- For Atlassian JIRA (`fairewholesale.atlassian.net/...`) and Linear
  (`linear.app/faire/...`): `web_fetch` only.
- For Notion-hosted epic pages: apply the Notion fetch strategy from 2a.

**If an epic link is present but unreadable**, continue with the accessible spec and
supporting artifacts. Add one 🟡 action item identifying the ticket and access reason;
do not assume unverified acceptance criteria or edge cases are absent.

If `Epic link` is **empty**: proceed — not all specs have a linked epic. Note it as
🔵 Nice-to-have: "Linking a JIRA/Linear epic helps reviewers find acceptance criteria."

Once successfully read, extract: acceptance criteria, known edge cases, open questions,
out-of-scope callouts, dependent tickets.

---

## Step 3: Scan the Codebase for Flags, Experiments, and Settings

**This step surfaces context the spec author may not be aware of.** Before reviewing
the test plan, scan Faire's frontend and backend repos for any experiments, feature
flags, or settings that are relevant to the feature being tested.

Use `web_search` and the **GitHub (Internal) MCP** (if connected) to search both repos.

### 3a. Derive Search Terms

From the eng spec, PRD, and spec name, extract 3–6 search terms:

- The feature name (e.g., `brand_bestsellers_carousel`)
- Key component or service names mentioned in the eng spec
- Any flag or experiment names already mentioned in the spec
- Domain keywords (e.g., `pdp`, `cart`, `checkout`, `onboarding`)

### 3b. Search the Frontend Repo (`Faire/frontend`)

Search for experiment flags and feature settings in these common locations:

```bash
# LaunchDarkly / feature flag definitions
grep -r "<search_term>" --include="*.ts" --include="*.tsx" --include="*.js"

# Experiment key constants (common patterns at Faire)
- files matching: *experiment*, *xp*, *flag*, *feature-flag*
- string patterns: experimentKey, EXPERIMENT_KEY, featureFlag, ldFlag

# Eppo experiment configs
- files matching: *eppo*, *experiment-config*
```

Use `web_search` with queries like:

- `repo:Faire/frontend <search_term> experiment`
- `repo:Faire/frontend <search_term> featureFlag`
- `repo:Faire/frontend <feature_name> LaunchDarkly`

### 3c. Search the Backend Repo (`Faire/backend`)

Search for:

```text
# Settings / config keys
- files matching: *settings*, *config*, *feature*
- string patterns: SettingKey, SETTING_KEY, featureGate, ExperimentKey

# Common backend patterns at Faire
- Guice/Spring config classes for feature flags
- Proto definitions for experiment configs
```

Use `web_search` with queries like:

- `repo:Faire/backend <search_term> SettingKey`
- `repo:Faire/backend <search_term> ExperimentKey`
- `repo:Faire/backend <feature_name> featureGate`

### 3d. Collate Findings (internal)

Produce a structured list for Step 5 cross-reference. **Do not paste this table into
the published review** — convert gaps into action items in Step 5b/6.

```markdown
## Codebase Signals Found

### Experiment Flags

| Flag/Key Name           | Repo     | File                     | Status (active/archived/unknown) |
| ----------------------- | -------- | ------------------------ | -------------------------------- |
| brand_bestsellers_xp_v2 | frontend | src/experiments/brand.ts | active                           |

...

### Feature Flags / Settings

| Setting Name              | Repo    | File                        | Notes |
| ------------------------- | ------- | --------------------------- | ----- |
| BRAND_BESTSELLERS_ENABLED | backend | settings/BrandSettings.java | —     |

...

### Other Relevant Code

- [file path]: [brief description of relevance]
```

### 3e. Cross-Reference Against the Test Spec

For each flag/experiment/setting found:

- Is it mentioned in the test spec's **Test Setup** section? If not → flag as 🟡
  Suggestion: "Setting `<name>` found in the codebase but not mentioned in Test Setup."
- Is there a test case for the **flag-off / control** behavior? If not → flag as 🟡
  follow-up, with the feature gate as supporting evidence.
- Is there an **ongoing experiment** in the same code area (not directly this feature)
  that could interact with this feature? If so → flag as 🟡 Suggestion: "Experiment
  `<name>` is active in the same code area — consider adding an interaction test case."

---

## Step 4: Read the Test Spec

### 4a. Fetch each prompt sub-page

`_prompts_db_link` from Step 1 contains one Notion URL per prompt row — these are
the live, source-of-truth checklist items. **Do not rely on the parent spec page to
embed this content accurately.** For every URL, apply the Notion fetch strategy
defined in Step 2a (`web_fetch` first, then `Notion:notion-query-database-view` as
fallback if `web_fetch` fails).

For every URL, extract: the prompt category text, checked (✅) or unchecked (☐)
status, and any N/A note or linked test case. Build a prompt table **for internal
use in Step 5** — do not echo it in the published review:

```markdown
| #   | Prompt category | Checked? | Notes / linked test case |
| --- | --------------- | -------- | ------------------------ |
| 1   | [text]          | ✅ / ☐   | [any note or link]       |
```

**If any prompt sub-page fails to load**, continue with the main spec and readable
prompt rows. Add one 🟡 action item naming the inaccessible rows and reason. Do not
classify unread prompt categories as missing or unchecked.

**If `_prompts_db_link` is empty** — old-template spec. Note it and proceed; review
the prompts table from the main page only.

### 4b. Fetch the main spec page

Apply the Notion fetch strategy from Step 2a to the spec's Notion `url` — try
`web_fetch` first with a high `text_content_token_limit`, then fall back to
`Notion:notion-query-database-view` if `web_fetch` fails or returns empty content.

Confirm all sections are present and untruncated:

1. Feature Summary — 2. Test Spec Scope — 3. Test Setup — 4. Test Plan

**If the main-spec fetch fails or the response is truncated**, publish a completed
limited-context review rather than stopping. Add one 🟡 action item that names the
unavailable page or incomplete sections and the access reason. Review any readable
content, but never represent unobserved sections as missing.

When all prompt sub-pages and the full main page are confirmed read, continue to
Step 5 and state:

> "Full spec read confirmed: [N] prompt rows ✅ | Feature Summary ✅ | Scope ✅ |
> Setup ✅ | Test Plan ✅"

---

## Step 5: Run the Review

> **Evidence-only rule: only flag what you can confirm is absent after reading the
> full spec. Never flag a gap based on feature type alone or because it is "typical"
> for this kind of feature. If it is unclear whether something is covered, raise a
> ❓ clarification question rather than flagging it as missing.**

Load `references/review-checklist.md` as a verification tool — not a list of things
to add. For every checklist item:

1. Search the full spec content for evidence it is addressed.
2. **Clearly present** → mark ✅, move on silently.
3. **Clearly absent** → flag with severity + cite exactly what is missing and why you
   know it should be there (e.g., "Eng spec confirms feature is flag-gated; no test
   case with flag disabled exists anywhere in the test plan").
4. **Ambiguous** → raise ❓ and quote the specific part of the spec that is unclear.

Findings severity:

- 🟡 **Follow-up** — confirmed absent, incomplete, or inaccessible; state the
  concrete action needed and why it matters
- 🔵 **Nice-to-have** — present but improvable
- ❓ **Needs clarification** — cannot confirm without author input

### Section-by-section verification (against the spec text you just read)

**Feature Summary** — does the actual text describe the change and who is affected?
If this is an XP per the eng spec, is the experiment key named?

**Test Spec Scope** — do the platforms and user types here match what the eng spec
confirms is in scope? Do Step 3 codebase signals introduce scope not called out?

**Test Setup** — for each setting/flag confirmed in the eng spec or Step 3: is the
exact setting name present? Are credentials present for every user type used in the
test plan? For mobile: is a build link present? Apply **Setup omit rules** in
`references/severity-rubric.md` (boolean toggles, entity tokens).

**Prompts Table** — use the table built from the fetched sub-pages in Step 4a (not
the embedded prompt summary on the main spec page, which may be stale or incomplete):

- For each row marked ✅ checked: confirm there is a corresponding test case in the
  test plan. If not, flag it — the author checked it off without writing the case.
- For each row marked ☐ unchecked: confirm it is explicitly noted as N/A with a
  reason. If neither checked nor N/A, flag it as unaddressed.
- Do not flag an unchecked row if the feature clearly makes it inapplicable — but
  only accept that if it is self-evident from the eng spec, not assumed.

**Test Plan** — read every test case fully. For each of the 12 prompt categories in
`references/reviewer-patterns.md`, check the category against what is written — not
against what you expect to see. Flag only confirmed absences, citing the eng spec or
PRD as the source of truth for what should be tested. For every flag/experiment from
Step 3, verify both the enabled and disabled state have test cases.

### 5b. Synthesize findings (internal → publishable)

Steps 3–5 produce **internal** analysis (prompts table, codebase signals, section
notes). Before writing output:

1. Collect every confirmed gap and ❓ from Step 5.
2. Apply the **actionability gate** in `references/severity-rubric.md` — drop 🔵 and
   omit low-impact timing/schedule nits unless they materially affect testability.
3. **Deduplicate** — one gap → one bullet; never split across follow-ups,
   questions, and action items.
4. **Rank** by priority in `severity-rubric.md`; keep ≤12 bullets (15 max).
5. Apply **scope-aware rules** (e.g. do not flag mobile builds for platforms the eng
   spec excludes).

Keep prompts table, codebase signals table, and section-by-section notes **internal**
unless the user explicitly asks for a verbose review.

---

## Step 6: Generate the Review Output

Produce a **short, action-items-only** Notion-comment using
`references/review-output-template.md`. Read `references/output-examples.md` for
good vs bad examples.

**Published output rules:**

- **No summary** — the author already wrote the spec.
- **No prompts table** — do not echo Step 4a back to the author.
- **No section-by-section findings** — fold gaps into numbered action items.
- **No separate severity sections** — single **Action items** list with 🟡/❓ prefixes.
- **≤12 bullets**, ≤25 words each; imperative voice; cite exact setting/flag names.
- **Codebase signals:** only as action items when a flag/setting is missing from setup
  (e.g. `🟡 [Setup] Add ENABLE_X — found in frontend, not in Test Setup`).

**Verbose mode** (full section findings, codebase table, prompts audit): only when the
user explicitly asks (e.g. "full review", "verbose output").

---

## Step 7: Deliver the Review

### Notion comment (primary)

Post the Step 6 output as a comment on the test spec Notion page. **Verify the comment
URL** resolves to the correct page block before posting anywhere else.

### Slack thread (when triggered from #test-spec-reviews)

Mirror the Notion comment — do not write a second narrative. Format:

```text
The review for *[Spec Name]* is complete. *[Status emoji + one-word status]*

Full review (action items): [verified Notion comment URL]

Key findings (top follow-ups, max 3):
• [one-line action item]
• ...

@[requester] Was this review helpful? React with 👍 or 👎 on this message.
```

For automations, post directly without asking for delivery-method approval.

**Interactive / manual runs:** use `Slack:slack_send_message_draft` and show the draft
before sending, unless the user says to post immediately.

**Return inline:** if Notion comment is not possible, return the Step 6 markdown for
copy-paste.

---

## Step 8: Update the Spec Status (Optional)

If the review is clean (no follow-ups), offer to update Notion `Status` to
`"Review completed"`. Do not update automatically — confirm with the user first.

---

## Edge Cases & Limited Context Rules

**The overarching rule: complete every review, clearly distinguish observed evidence
from unavailable context, and never invent gaps from content that could not be read.**

- **Any artifact unreadable (Steps 2–4)**: continue; add one 🟡 follow-up identifying
  the inaccessible artifact and why it limits review coverage.
- **Spec page truncated**: continue with readable sections; flag the inaccessible
  sections as a 🟡 follow-up and avoid conclusions about them.
- **Codebase search returns no results**: note it, proceed — absence of signals is
  informative. Do not infer flags must exist.
- **GitHub Internal MCP not connected**: fall back to `web_search` with
  `repo:Faire/frontend` / `repo:Faire/backend` modifiers. If those also fail,
  note "codebase scan skipped — GitHub not accessible" and proceed without Step 3.
  This is the one step that does not hard-stop on failure, because the spec itself
  is still fully readable.
- **Spec uses old template**: apply the same read-and-verify approach. Note the
  template version in an internal ❓ or 🟡 action item only if it affects testing. Do
  not assume sections are absent because they are named differently — scan for
  equivalent content.
- **Spec marked "AI Co-authored: Yes"**: read every test case with extra care.
  Verify each one maps to a real change described in the eng spec. Flag any test
  case that appears generic or ungrounded — but cite specifically why it seems
  ungrounded, do not assume.
- **Multiple specs in batch**: complete the full best-effort Steps 2–5b for each spec
  independently before moving to the next. Produce separate action-item blocks per
  spec. End with a one-line batch tally only (e.g. `3 specs: 2 follow-ups, 1 LGTM`) — no per-spec summary
  paragraphs.
