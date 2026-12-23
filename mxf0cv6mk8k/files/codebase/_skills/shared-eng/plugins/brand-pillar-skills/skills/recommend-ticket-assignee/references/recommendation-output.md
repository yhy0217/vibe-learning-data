# Fit ranking and recommendation report

## Selection order (fit only)

1. Same bug class, service, root cause, code file, or endpoint named in the
   issue, comments, or similar-issue `triageIntel`.
2. Domain match: labelled or inferred product area, labels, discipline,
   platform, pod/pillar ownership. If a Critical User Journey was already
   matched on the ticket and names a pod, prefer that pod when it agrees with
   the product-area mapping — do not load the CUJ catalog solely for this skill.
3. Mobile issues (`ios` / `Android` labels or mobile wording): prefer that
   pillar's mobile engineers; Android → Android ICs, iOS → iOS ICs.
4. Skip anyone on vacation now or within 7 days.
5. When recommending several tickets in one run, spread owners across qualified
   engineers so one person does not receive every ticket.
6. If the mapping or inference looks wrong, name the pod that appears to own it
   and treat it as a **routing** recommendation instead of assigning an owner on
   the wrong team.

Do **not** use current ticket load, capacity, or sprint commitments.

## When not to name an engineer

Mark **Needs Routing** (no engineer) when the product area is `UNKNOWN`,
low-confidence inferred, excluded, deprecated, or `team_match` is not `matched`.
Still report the top candidate and rationale when inference produced one.

If the mapped owning team is not the issue's current team, record a recommended
team move in report text only. If `triageIntel` also suggests a team, say
whether it agrees with the mapping.

## Report template

Use markdown links for issues (`[BRAND-123](url)`), never a bare Linear URL.
Label inferred product areas as `(inferred, <confidence>)`.

```markdown
# Assignee recommendation

**Issue:** [BRAND-123](url) — <title>
**Type:** Bug | Customer Assistance | other
**Current team / assignee:** <team> / <name or Unassigned>

| Field                | Value                                                                            |
| -------------------- | -------------------------------------------------------------------------------- |
| Product area         | <label> (enum) — source: label \| triageIntel \| token \| inferred               |
| Owning team          | <Linear team> (<pod enum>, <pillar>)                                             |
| Recommended engineer | <Name> (<email>)                                                                 |
| Backup               | <Name> (<email>) or —                                                            |
| Availability         | verified in-office \| unverified \| substituted (top candidate OOO until <date>) |
| Confidence           | high \| medium \| low                                                            |

**Why:** <one line — which fit rule fired>

**Routing:** stay on <team> | recommend move <current> → <mapped> (triageIntel agrees/disagrees/n/a)
**Needs Routing / Needs Information / No Available Owner:** <or none>
```

One-line form when the user wants a compact answer:

```markdown
- [BRAND-123](url) — would assign: <Name> (<email>) — <Product Area>[ (inferred, <confidence>)] — why: <rule>
```
