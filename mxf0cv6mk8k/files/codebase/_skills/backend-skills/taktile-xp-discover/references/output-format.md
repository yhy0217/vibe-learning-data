# Discover output format

Use this skeleton every time, so `taktile-xp-draft-doc` can lift rows straight into the XP doc's
**Approach at a glance** table (under **Summary**) and the **Engineering notes** toggle. The six rows
match that table. Plain language in every column except **For Eng**.

```markdown
## Discover: <idea in five words>

**Overall: 🔴 Needs Eng design** — <one sentence: which parts are new and why>
**Pipeline:** shared limit-increase pipeline ✅ | shared pipeline plus a new action (🔴, designed with
Eng) | needs a new pipeline (🔴, designed with Eng) — <why>
**Similar live XP:** <registry XP> — <what it shares with this one>, or "None close"
**Catalog:** feature guide ✅ | missing — classifications marked _(from code — no catalog)_

| Part                               | Reuse | Approach (plain language)          | Reuses / new piece (For Eng)                         | Discussion points |
| ---------------------------------- | ----- | ---------------------------------- | ---------------------------------------------------- | ----------------- |
| Who's included                     | …     | …                                  | criterion names / "NEW: …"                           | …                 |
| When they're sent to Taktile       | 🔴    | …                                  | `None — net-new`; nearest: …                         | hook placement    |
| What Taktile receives              | …     | …                                  | request type; add-field tier per new field           | …                 |
| What happens after Taktile decides | …     | one line per outcome; storage note | output field(s); apply branch / tag / guard; storage | …                 |
| Data in Snowflake                  | …     | one line per output DS needs       | node; table it lands in, or the new piece and lift   | …                 |
| Rollout & monitoring               | …     | …                                  | standard settings set; monitors that cover it        | -                 |

### 🔴 parts in plain language

- <part> — <why it is new> — <what Ops and Eng need to agree>

### Overlap with live XPs

- <XP> — <shared population / setting / hashtag / timing risk>, or "None found".

### Checked

- <fact> — <answer> (<where: catalog / code / Snowflake / datascience repo>)

### Missing

- <section title>: <business decision or unsettled fact> — Unknown — <who can answer>

### Comment threads that changed the requirements

- <thread summary> → <what the doc should now say> _(omit when the input had no comments)_
```

Rules:

- One row per part, always all six, even when a part is "nothing to do" (say so).
- A part with several outcomes, rules or components gets the worst class; list the per-row classes
  inside the plain-language cell (e.g. "Approve 🟢 · No change 🟡 · Reject 🟢 · Error 🔴"). Use the
  classes `classification-rules.md` gives; anything on the error / no-decision path is 🔴.
- **What happens after Taktile decides** carries decision storage: add "storage: standard" or the 🔴
  reason to its cells. **Data in Snowflake** carries where each output DS needs lands, per output
  (e.g. "Decision and score 🟢 · Bureau data 🟢"); with no outputs named yet, classify on the
  decision alone and mark it _(provisional)_. **Rollout & monitoring** carries settings and
  monitoring.
- **Discussion points** names, in a few words, what is worth working through with Eng: every 🔴
  part's open design question, and the blast radius of a 🟡 extension that touches a path shared with
  live XPs, or a new field on a shared IDV object that other Taktile flows also send (the 🟡 rule in
  `taktile-xp-draft-doc/references/net-new-proposals.md`). Otherwise `-`.
- **Similar live XP** is context for the reader, never a statement that this XP is based on it.
