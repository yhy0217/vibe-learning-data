# Review Output Template

Use this template when generating the **published** review in Step 6. This is the
only format to post as a Notion comment or Slack reply unless the user explicitly
asks for a verbose review.

**Length targets:** ≤12 bullets, ≤25 words per bullet, no paragraphs. Hard cap: 15
bullets. If more gaps exist, keep the highest-priority items and end with:
`+N additional minor gaps — ask if you want the full list.`

**Do not include in the published output:**

- Summary or recap of what the spec covers
- Prompts table (built in Step 4a is internal only)
- Section-by-section findings (Feature Summary, Scope, Setup, etc.)
- Separate severity sections
- Full codebase signals table (fold missing flags into action items instead)
- 🔵 Nice-to-have items (internal notes only)

```markdown
## Test Spec Review: [Spec Name]

**Status:** [LGTM ✅ | Follow-ups 🟡]

**Action items**

1. [🟡|❓] [[Section]] [Imperative — exact name/value if applicable] — [why it matters, ≤10 words]
2. ...
```

**Bullet format:** `[severity] [Section] Imperative + specifics — short reason`

**Section labels:** `Setup`, `Scope`, `Test plan`, `Prompts`, `Mobile`, `XP`

**Status rules** (from `references/severity-rubric.md`):

- **Follow-ups 🟡** — one or more 🟡 action items, including unavailable source context
- **LGTM ✅** — no 🟡 action items; coverage is solid based on the readable sources

**LGTM with no action items:** use a single line instead of a numbered list:

```markdown
**Status:** LGTM ✅ — no follow-ups; spec is ready for the testing party.
```

**Figma inaccessible:** if designs could not be read, append after action items (or
alone if there are no action items). Do not use as an action item:

```markdown
> Note that Figma designs could not be reviewed because Cursor does not have access to Figma, there's a possibility some test cases might be missed.
```
