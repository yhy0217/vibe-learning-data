# Discovery XP Review Template

Use this reference in Phase 13. It implements Section 8 of the canonical
[Discovery Experimentation Principles & Step-by-Step Playbook](https://app.notion.com/p/3822efb5c25a815f888fd20c19b3803c),
which the Discovery team requires for `#discovery-xp-review`.

This template overrides the generic `xp-readout` layout for Discovery posts.

## Rendering rules

- Render Slack `mrkdwn`, not Markdown headings or tables.
- Keep every required top-level section and use crisp bullets.
- Put the recommendation in the title and repeat it with the one-sentence
  decision rationale under `*Recommendation*`.
- Group metrics as `Primary`, `Secondary`, and `Guardrails`.
- For every reported metric, include the point estimate and Eppo CI bounds:
  - 🟢 statistically significant positive after applying polarity.
  - ⚪ not statistically significant.
  - 🔴 statistically significant negative after applying polarity.
- Always include `Brand Orders Marketplace Confirmed` and
  `Gross USD Marketplace Confirmed` under Guardrails. If unavailable, render
  `Missing — owner must add/retrieve before the call`; do not omit them.
- Do not add a competing `Details`, `Why`, `Key metrics`, or `Scope` section.
  Put evidence, caveats, and owner actions in `Mechanism` or `Other Insights`
  under `Learnings & Next Steps`.
- Do not omit required fields to save space. Use `Unknown — owner to fill` for
  XP-doc-only values that could not be retrieved.
- Do not claim that screenshots are attached. If
  `analysis_scope.user_visible_treatment` is `true` or `unknown`, add the
  screenshot owner action described below.
- Set `review_requirements.ready_to_post: false` while any required template
  input or applicable control/treatment screenshot still needs human
  completion.

## Required Slack body

```text
*[XP name] — [human-readable action] + [Bank X% global OV / No banking / Banking pending]* (<eppo-url|Eppo> | <xp-doc-url|XP Doc>)

*Context*
- *Pod:* [pod] | *Track:* [Standard / DNH / Controlled Rollout / Unknown] | *XP Tier:* [1 / 2 / 3 / Unknown]
- *What Changed:* [1–2 sentences from the customer's perspective: hypothesis + treatment, even when no pixels changed]
- *Audience:* *Geo:* [value] | *Platform:* [value] | *Surface:* [value]

*Setup*
- *Planned runtime + MDE:* [duration, MDE, or Unknown — owner to fill]
- *Actual runtime + what runtime was based on:* [duration] — [sequential early call / target precision reached / scheduled end date / controlled-rollout ramp check / not ready / unknown]

*Metrics*
- *Primary*
  - [🟢/⚪/🔴] [metric]: [signed point estimate]% [[lower]%, [upper]%]
- *Secondary*
  - [🟢/⚪/🔴] [metric]: [signed point estimate]% [[lower]%, [upper]%]
- *Guardrails*
  - [🟢/⚪/🔴] Brand Orders Marketplace Confirmed: [signed point estimate]% [[lower]%, [upper]%]
  - [🟢/⚪/🔴] Gross USD Marketplace Confirmed: [signed point estimate]% [[lower]%, [upper]%]
  - [other decision-relevant guardrails]

*Recommendation:* *[human-readable action]* — [one sentence tying track, readiness, primary, and guardrails to the call].
- *Banking Calculation:* [formula and result, or "No banking — <track/result reason>."]

*Learnings & Next Steps*
- *Mechanism:* [whether the predicted chain played out; cite real evidence ids/URLs when asserting a root cause]
- *Other Insights:* [segment findings, roadmap implication, fast follow, concise caveats, and owner actions. If screenshots are required but unavailable, say to attach separate control and treatment images as individual thread replies.]

*Review Requested:* @discovery-pillar-leads
*cc:* [PM / Eng / S&A / Design partners, or "Owner to add review partners"]
```

When the XP-doc URL is unavailable, render plain text `XP Doc: Unknown — owner
to fill`; do not create a fake link.

## Action rendering

Map `recommended_action` to a concise title/recommendation label:

| Action                                    | Slack label                  |
| ----------------------------------------- | ---------------------------- |
| `SHIP`                                    | Ship                         |
| `SHIP_NO_BANK`, `SHIP_ON_NON_INFERIORITY` | Ship, no bank                |
| `ROLLBACK`                                | Rollback                     |
| `DO_NOT_SHIP`, `KILL`                     | Do not ship                  |
| `RAMP`                                    | Ramp                         |
| `PAUSE_RAMP`                              | Pause ramp                   |
| `EXTEND`                                  | Extend                       |
| `HOLD_AND_FIX`                            | Hold and fix                 |
| `RESTART`, `RE_RUN`                       | Rerun                        |
| `ESCALATE`, `NEEDS_HUMAN_RCA`             | Needs review / investigation |
| `PARTIAL_SHIP`                            | Partial ship                 |
| `REWORK`                                  | Rework                       |
| `ANALYSIS_BLOCKED`                        | Analysis blocked             |

Do not expose enum names in the human post.

## Evidence placement

Preserve the skill's cite-or-downgrade safeguards without creating a second
readout format:

- Put the top hypothesis and its strongest cited evidence in `Mechanism`.
- Put tracking gaps, metric deep-dive evidence ids, property-analysis caveats,
  and strong code pointers in `Other Insights`.
- Put a known/unknown FLAT power statement in the second `Setup` bullet and
  repeat the concrete owner action under `Other Insights`.
- Put important excluded metrics in one compact `Other Insights` sentence.
- When an approved alternate proxy/segment drives a Standard call, name it in
  `Recommendation` and cite its live approval, power, and mechanism in
  `Mechanism` or `Other Insights`.
- When property analysis drives the recommendation, say its lifts are
  unadjusted (no CUPED), even when the top-line result is CUPED-adjusted.

## Banking line

When banking:

```text
- *Banking Calculation:* +0.88% global OV = +5.0% local lift × 44% globalization × 40% retained after the 60% haircut.
```

Include any approved strategic multiplier or additional proxy haircut as a
separate factor. If an input is missing, do not print a final estimate:

```text
- *Banking Calculation:* Pending — globalization factor is unavailable; owner must run the Discovery Globalization Calculator.
```

## Failure exception

For `SANITY_FAIL`, the evidence is not valid for the standard result template.
Return a short, explicit blocked draft instead of filling metric sections. Set
`recommended_action: ANALYSIS_BLOCKED` and
`review_requirements.ready_to_post: false`; do not present it as a completed
`#discovery-xp-review` post:

```text
*[XP name] — Analysis blocked* (<eppo-url|Eppo> | <xp-doc-url|XP Doc>)

*Context*
- *Pod:* [pod] | *Track:* [track] | *XP Tier:* [tier]
- *What Changed:* [one sentence]

*Recommendation:* *Do not call the XP* — [failed gating check].

*Learnings & Next Steps*
- *Evidence:* [real check result / query id].
- *Next step:* [fix, refresh, or rerun action and owner].

*Review Requested:* @discovery-pillar-leads
*cc:* [known partners or owner to add]
```

An underpowered sample alone is not `SANITY_FAIL`; render it through the
standard template as a readiness / power limitation.
