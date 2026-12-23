# Notion insight schema

The **App Feedback Insights** database schema and write rules for Step 8 of `SKILL.md`.

- Human URL — [App Feedback Insights](https://app.notion.com/p/ce19e6146fd34d3b8ef33ebea994f25f)
- Data source for querying — `collection://20afeac6-48c2-436b-9be5-23ccba73a84f`

Search it for a row describing the **same underlying problem** — match on the problem, not the
wording. The schema below is already live; the select options are fixed, so use the exact option
strings or the write will fail.

**Found** → increment `Occurrences`, append the verbatim quote and record id to `Evidence`, update
`Last seen`, add the `app_version` (in-app / Zendesk parsed only — never from the Decagon events join)
and platform if new (including a clear native-majority Decagon guess), recompute `Distinct retailers`
per the rule below, and union any newly observed source channel (`retailer_app` / `zendesk` /
`salesforce` / `decagon` / `grain`) onto `Sources` — don't leave a found row's `Sources` stuck at
whichever channels first created it.
**Not found** → create a row with the next sequential `Insight ID` (`APP-INS-0001`, …), never reused.

**Recomputing `Distinct retailers` on a found row.** The value is a distinct count, so never add this
week's count to the stored number — that double-counts a retailer who reported the same problem in an
earlier week. A true union isn't reachable either: `Evidence` retains quotes and record ids, not
retailer identifiers, so the identifiers behind earlier weeks' occurrences can't be recovered from the
row. Approximate the union by storing **the greater of the stored number and this week's distinct
identifier count**, which never double-counts a returning retailer at the cost of under-counting a
genuinely new one. Records carrying no identifier are excluded from this week's count (see Retailer
identity in `SKILL.md`), so an occurrence from one leaves the number unchanged.

| Property               | Type         | Notes                                                                                                                                   |
| ---------------------- | ------------ | --------------------------------------------------------------------------------------------------------------------------------------- |
| Name                   | title        | `Surface: symptom in customer language`                                                                                                 |
| Insight ID             | text         | `APP-INS-0001`, assigned once, never reused                                                                                             |
| Scope                  | select       | `App experience` / `Platform / policy`                                                                                                  |
| Surface                | select       | from Step 7b                                                                                                                            |
| Platform               | multi-select | `iOS` / `Android` / `iPadOS`; in-app `app_os`, Zendesk parsed OS, or a **clear native-majority Decagon guess** (label guessed in Slack) |
| Type                   | select       | `Broken / Buggy` · `Feature request` · `Confusing` · `Performance`                                                                      |
| Status                 | select       | `New` · `Recurring` · `Escalated` · `Fixed` · `Won't do`                                                                                |
| Focus area             | select       | `Technical foundations` · `UI/UX foundations` · `Vision & IA` · `Mobile-native` · `Cart to checkout flow` · `None`                      |
| Relevance score        | number       | 0–8 from Step 3; blank for platform-tagged sources                                                                                      |
| Occurrences            | number       | all-time, directional                                                                                                                   |
| Distinct retailers     | number       | dedup on the per-source retailer identifier (see Retailer identity in `SKILL.md`); identifier-less records excluded                     |
| First seen / Last seen | date         |                                                                                                                                         |
| App versions           | text         | e.g. `26.28.1+6, 26.30.0`                                                                                                               |
| Sources                | multi-select | `retailer_app` · `zendesk` · `salesforce` · `decagon` · `grain`                                                                         |
| Route to               | text         | owning pod, when Scope = `Platform / policy`                                                                                            |
| Linked ticket          | url          | Jira `FD-*` or Linear `APP-*`, once filed                                                                                               |
| Evidence               | text         | append-only: verbatim quotes + record ids                                                                                               |

Rules: two records with the **same retailer identifier** about the same problem count as **one**
occurrence within a run — see Retailer identity in `SKILL.md`. `New → Recurring` at occurrence 2.
**`Escalated` is set by a human — never by you.**
