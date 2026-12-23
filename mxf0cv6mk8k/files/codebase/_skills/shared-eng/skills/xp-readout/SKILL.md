---
name: xp-readout
description: >
  Write a stakeholder-ready experiment readout from experiment results and a PRD.
  Use this skill whenever an engineer or PM says anything like "write my XP readout", "generate
  a readout for my experiment", "my experiment finished, help me write the readout", "readout for XP",
  or shares an Eppo link and asks for a summary or writeup. Even if the user doesn't say "readout"
  explicitly — if they share an Eppo link or experiment results and want a doc or summary written,
  trigger this skill.
metadata:
  id: 0e96d0bb-9429-42f9-9415-f7b5ad0339e9
  version: 1
  product_area: RETAILER_GROWTH
---

# XP Readout Writer

Produce a clean, stakeholder-ready experiment readout. Work autonomously — gather the data from whatever the user provides, interpret it, and output the readout without asking clarifying questions mid-way.

**Important:** AI writes the first pass. The readout should be good enough that the owner can defend it in a strategy review — no fluff, no blind spots, concise but complete. Everything critical is covered, nothing unnecessary is there.

---

## Inputs

The user can provide data in any format or combination:

- **Eppo link** — e.g. `https://eppo.cloud/experiments/152354/metrics` → fetch via `mcp__eppo__get_eppo_experiment_results`
- **Notion PRD link** — a Notion page URL → fetch via `mcp__notion__notion-fetch`
- **Screenshots** — of the Eppo metrics view, PRD, or any relevant doc → read visually
- **Pasted text** — hypothesis, metric results table, anything typed directly

Use whatever is provided. If links are present, fetch them. If screenshots are attached, read them. If text is pasted, extract from it. Combine all sources.

The only time to ask for more is if you genuinely cannot determine the primary metric result or the hypothesis/goal — ask for both at once in a single message, not piecemeal.

**Fetching from links:**

_Eppo:_ Extract the numeric ID from the URL (number between `/experiments/` and `/metrics`). Call `mcp__eppo__get_eppo_experiment_results` with `experiment_id`.

_Notion:_ Call `mcp__notion__notion-fetch` with the URL.

---

## What to extract

From all sources combined, identify:

**From the PRD / hypothesis:**

- What change was made and what it was expected to improve
- Primary metric the experiment was designed to move
- Surface, audience, and target segments (e.g. FD only, all new retailers, App only)
- Guardrail metrics called out explicitly
- XP type (see below)

**From experiment results:**

- Primary metric: delta %, CI, significance
- Secondary / guardrail metrics: same
- Speed / latency metrics (note separately)
- Number of treatment arms and their labels

**XP type classification — always determine which type this is:**

| Type                | Definition                                                                                                                                       |
| ------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------ |
| **DNH / Eng infra** | Backend changes, migrations, logging, minor UX cleanup. Confirm nothing broke. Roll out if neutral.                                              |
| **Low-lift test**   | Incremental improvement, smaller-scale hypothesis. Unlikely to move the goal meaningfully in isolation.                                          |
| **Full feature**    | Goal is to launch and drive material impact. Tests 1–3 explicit hypotheses, often with iterations planned.                                       |
| **Big bet**         | A meaningful share of goals depend on this. Often needs a standalone decomp doc to understand mechanism.                                         |
| **Learning XP**     | Testing a high-value hypothesis where the design bar isn't yet justified. Rollback planned upfront regardless. The goal is signal, not shipping. |

If the user doesn't specify the type, infer it from what's available (scope, hypothesis complexity, PRD depth). If genuinely ambiguous, default to "Full feature."

---

## Depth calibration

Calibrate rigor and depth to the XP type. A low-lift test that landed as expected needs brief bullets. Full features and big bets have a higher bar for clarity of path forward and roadmap implications.

|                | DNH / Eng infra  | Low-lift   | Learning XP                                                        | Full feature               | Big bet                            |
| -------------- | ---------------- | ---------- | ------------------------------------------------------------------ | -------------------------- | ---------------------------------- |
| **Format**     | Light Slack post | Slack post | Slack post                                                         | Slack post                 | Often standalone doc               |
| **Banking**    | None expected    | Sometimes  | None expected                                                      | Explicit w/ NS translation | Explicit w/ NS translation         |
| **Mechanism**  | Brief or skip    | Brief      | Important                                                          | Explicit                   | Explicit                           |
| **Next Steps** | Brief or skip    | Brief      | Critical — what does this tell us about whether to invest further? | Explicit                   | Explicit — often harder trade-offs |

---

## Writing the readout

Output the following sections in order, with no extra sections and no horizontal rules between them. Calibrate depth per the table above.

### Context

Include all of the following as crisp bullets or a short paragraph:

- **XP type:** DNH / Low-lift / Full feature / Big bet / Learning XP
- **Core hypothesis:** If we do X, we expect Y because Z — a crisp 1-liner tied to the output metric
- **What launched:** 1–2 sentence summary of what changed + note that screenshots are in the thread (remind the user to attach them)
- **Who we launched to:** What segments (e.g. FD only, all new retailers, all retailers, Upmarket only, App only)

Pull from PRD/hypothesis — don't invent it.

### Recommendation

One decisive statement — **Ship / Rollback / Partial rollout / Iterate / Run follow-up** — followed by 1–3 sentences tying it to the evidence.

**Mechanism** _(for full features & big bets):_ Go back to the hypothesis — did the mechanism we predicted actually play out? Do the input metrics support the story, or is something else driving the result? Call out any risks or known uncertainty in rollout.

If there isn't enough information to make a confident call, state exactly what's missing.

### Key metrics

```text
Key metrics:
- Primary metric (one only)
     - [emoji] metric name +X.X%  [L.L%, U.U%]
- Secondary metrics
     - [emoji] metric name +X.X%  [L.L%, U.U%]
     - [emoji] speed metric +X.X%  [L.L%, U.U%]   ← speed metrics go last
```

**Emoji rules:**

- 🟢 stat sig positive (CI fully > 0) — for speed metrics: stat sig decrease (less latency = good)
- 🔴 stat sig negative (CI fully < 0) — for speed metrics: stat sig increase (more latency = bad)
- ⚪ not stat sig, CI crosses zero, or data missing

**Multi-variant experiments:** include all treatment arms by default. Label each arm clearly (e.g., "Variant B", "Variant C").

**Formatting rules:**

- One decimal place for all deltas and CI bounds
- Always include a leading sign: `+1.3%  [0.2%, 2.4%]`
- Strip audience segment labels from metric names (drop "(visitor)", "(retailer)", etc.)
- Speed/latency metrics always go at the bottom of Secondary metrics

### Banking _(if relevant — primarily full features & big bets)_

Include when the XP has a meaningful impact worth banking. Show the full formula:

`local lift × coverage × multipliers × haircut = % NS impact`

- **Results vs. expectations:** Expected / Above / Surprising — one sentence on what was predicted vs. what actually happened, and relative magnitude.
- If the effect materially changes pacing to goal (moves much closer or leaves a big gap), call that out.

Skip this section for DNH, learning XPs, and low-lift tests unless the user explicitly asks.

### Learnings & Next Steps

A few crisp bullets. Calibrate depth based on XP type and importance of learnings on roadmap.

**For all XP types:**

- 1–3 bullets on what the experiment taught us
- Concrete next steps: rollout plan, follow-up experiment, instrumentation fix, UX iteration
- If results are mixed: suggest the smallest follow-up that resolves the uncertainty

**Additional depth for full features & big bets** — ask yourself these questions and address what's relevant:

- Did I clearly lay out what this means for what we do next? Are there obvious near-term fast-follows?
- **If this was a win, how might we double down?**
- Does this change our longer-term direction or build confidence in where we're already headed?
- Did certain segments see meaningfully different impact — and should that change who sees the feature or how we target?
- Do these findings compound with or contradict past XP learnings?
- Did I size the headroom or show breakeven math for what comes next?
- Does any uncertainty create enough risk that it's worth re-testing?

---

## Guardrails

- Never fabricate metrics, CIs, dates, or conclusions. Only use what was provided or fetched.
- If a CI is missing, mark the metric ⚪ and note what's absent.
- If metric definitions are ambiguous, use the name as-is rather than interpreting.
- Output only the sections above — no preamble, no meta-commentary, no wrapper text.
- Tone: neutral, concise, suitable for Slack or Confluence.
- Concision & synthesis: a great write-up is a few crisp bullets per section, not blocks of text.

---

## Example output

Context

- **XP type:** Full feature
- **Core hypothesis:** If we show a clearer order breakdown on the confirmation page, retailers will feel more confident in their purchase, improving Confirmed Order Rate.
- **What launched:** Redesigned checkout summary card on the retailer order confirmation surface. _(Screenshots in thread)_
- **Who we launched to:** All retailers

Recommendation

Ship with iteration. Primary metric improved significantly, but refund rate and page load time both regressed materially. The UX change appears to drive completions — the mechanism (reducing uncertainty via clearer breakdown) is supported by the COR lift. However, the refund signal suggests the redesign may be creating expectation mismatches post-purchase, and the latency regression points to render-blocking work in the new component. Fix both before full rollout.

Key metrics:

- Primary metric
  - 🟢 Confirmed Order Rate +1.3% [0.2%, 2.4%]
- Secondary metrics
  - ⚪ Revenue per visitor +0.6% [-0.4%, 1.6%]
  - 🔴 Refund rate +2.1% [0.5%, 3.7%]
  - 🔴 Page load time +1.8% [0.9%, 2.7%]

Banking

1.3% local COR lift × 100% coverage × 1.0 multiplier × 0.7 haircut = ~0.9% NS impact. Result was above expectations (initial sizing estimated +0.5–1.0% COR). Meaningful contribution to Q2 KR pacing.

Learnings & Next Steps

- The redesigned card validates the hypothesis that clearer breakdowns improve purchase confidence — COR lift is real and stat sig.
- Refund regression needs investigation: may be buyer remorse or expectation mismatch from the new layout. Add post-purchase eventing or a short survey to identify refund drivers.
- Latency regression: profile the new component and defer non-critical content below the fold.
- **Fast-follow:** Relaunch as a follow-up A/B with the optimized experience. If refund signal resolves, double down with richer order detail (line-item savings, delivery estimates).
