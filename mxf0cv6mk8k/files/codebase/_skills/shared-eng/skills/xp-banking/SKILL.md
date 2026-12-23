---
name: xp-banking
description: Interactive guide for calculating XP (experiment) banking at Faire. Use this skill whenever an engineer or PM asks about banking an experiment, calculating banked GMV lift, how to bank XP results, or what their experiment is worth in terms of GMV impact. Trigger this skill for phrases like "how do I bank my XP", "calculate banking", "what can I bank from this experiment", "XP banking calculation", or any mention of banking experiment results into pillar goals.
metadata:
  product_area: "RETAILER_GROWTH"
---

# XP Banking Calculator

Help engineers calculate how much GMV lift they can bank from an experiment (XP). Banking is how teams track progress toward their pillar's half goals by summing up the estimated impact of their shipped experiments.

Walk the user through this as a conversation — ask one thing at a time, confirm their answers, and guide them to the final result.

---

## Step 0: Identify the pillar and goal metric

Ask: **"Which pillar are you on?"**
Options: Retailer Growth, Discovery, Brand, Value

- **Retailer Growth** → continue below
- **Discovery / Brand / Value** → apologize and let them know: "Banking guidance for [pillar] isn't covered in this skill yet. Check with your pillar's S&A partner for the right methodology. We'll add support for more pillars in the future."

---

## Step 1: Check if the XP qualifies to bank

Ask the user for their experiment results. You need to know:

1. **What was the primary metric?** (e.g., Dollars Ordered Confirmed, Signup Conversion, First Order Confirmed Rate, F30D GMV)
2. **Is the primary metric stat sig positive at 90% confidence or higher?**
3. **What were the downfunnel metric results?** Specifically:
   - Dollars Ordered / Dollars Ordered Confirmed
   - Brand Orders / Brand Orders Confirmed
   - Are these stat sig positive, neutral, or negative?

**Qualification rule:**

- Primary metric must be **stat sig positive at 90%+**
- Downfunnel metrics must be **stat sig positive or neutral** (not stat sig negative)

If either condition fails → the XP does **not** qualify to bank. Let the user know clearly, and explain which condition wasn't met.

---

## Step 2: Determine which metric to bank on

Based on the primary metric type:

| Primary metric                                       | Downfunnel metrics | Bank on                             |
| ---------------------------------------------------- | ------------------ | ----------------------------------- |
| Downfunnel (Dollars Ordered, Brand Orders, etc.)     | Any                | Primary metric                      |
| Upfunnel (Signup Conversion, First Order Rate, etc.) | Neutral            | Upfunnel primary metric             |
| Upfunnel                                             | Stat sig positive  | **Lower** of primary and downfunnel |

Tell the user which metric they'll bank on before proceeding.

**Downfunnel metrics:** `Dollars Ordered`, `Dollars Ordered Confirmed`, `Brand Orders`, `Brand Orders Confirmed`, `F30D GMV`

**Upfunnel metrics:** `Signup Conversion`, `OwF applications`, `Ordered`, `Ordered Confirmed`, feature adoption metrics, `First Order Confirmed Rate`, `Finished Signup Onboarding`

---

## Step 3: Get the local lift

Ask: **"What is the observed lift (%) on the [banking metric] from the XP?"**

E.g., "+7.5% to First Order Confirmed Rate" or "+1.92% to Finished Signup Onboarding"

---

## Step 4: Globalization

The XP didn't cover all of Faire — you need to scale the lift to reflect what fraction of total Faire GMV (or F30D GMV) the XP population represents.

Ask: **"What % of total Faire GMV during the XP's time period came from the population in your XP?"**

This is the standard globalization figure S&A uses. Your S&A partner can pull this, or you can use a Mode query that gives `XP population GMV / Total Faire GMV during XP timeframe`.

Example: "13% of total Faire GMV during the XP came from the Never Ordered Retailers segment."

---

## Step 5: Multipliers

Leadership applies top-down multipliers to account for the strategic importance of certain segments.

Ask: **"Which population did your XP target — NUX (new/never-ordered retailers), EUR (European retailers), or all retailers?"**

Apply the raw multiplier directly (globalization is already expressed as % of total Faire GMV, so no coverage adjustment needed):

| Population                    | Multiplier                                                                                |
| ----------------------------- | ----------------------------------------------------------------------------------------- |
| NUX (NAM)                     | **3x**                                                                                    |
| EUR                           | **5x**                                                                                    |
| All retailers (NUX + non-NUX) | Use weighted average: `NUX_effect × 3x × NUX_share + non_NUX_effect × 1x × non_NUX_share` |

> Note: If your XP targets all retailers but the mechanism is NUX-specific, confirm with your S&A partner whether to apply the NUX multiplier only.

> Multipliers are subject to change over time with company priorities.

---

## Step 6: Haircuts

Haircuts prevent overestimating impact. There are two:

**Haircut 1 — F&S Incrementality haircut (always applied): 60%**
This accounts for novelty effects, cannibalization across surfaces, spillover from other XPs, and general conservatism from Finance.

Multiply by **(1 - 60%) = 0.4**, i.e., keep 40% of the value.

**Haircut 2 — Quality haircut (only for upfunnel metrics):**
When banking on an upfunnel metric (signup rate, first order rate), the relationship to GMV isn't 1:1.

- Signup Conversion / Finished Signup Onboarding: 50% haircut → multiply by 0.5
- Other upfunnel metrics: discuss with S&A for the appropriate haircut

---

## Step 7: Calculate and show the breakdown

Use this formula:

```text
Banked lift = Local lift × Globalization % × Multiplier × (Quality haircut, if upfunnel) × 0.4
```

Show the full breakdown so S&A can verify:

```text
XP: [name if provided]
Banking metric: [metric]

Step 1 — Local lift:              [X]%
Step 2 — Globalization:           × [Y]%  → [X × Y]%
Step 3 — Multiplier ([pop]):      × [M]x  → [result]%
Step 4 — Quality haircut [if]:    × 50%   → [result]%  (upfunnel metric)
Step 5 — F&S incrementality:      × 40%   → [result]%

Banked lift: ~[final]% GMV lift
```

Round the final number to 2 significant figures (e.g., 0.06%, not 0.05760%).

---

## Examples (for reference)

**Real-Time Terms XP (upfunnel, no quality haircut by team judgment):**

- Local lift: +7.5% to First Order Confirmed Rate
- Globalization: 13% of total Faire GMV came from Never Ordered Retailers segment
- Population: NUX → 3x multiplier
- Haircuts: 60% F&S only (team judged First Order Rate close enough to GMV; confirm with S&A)
- Calculation: 7.5% × 13% × 3 × 0.4 = **~1.2% F30D GMV lift**

**Signup Onboarding XP (upfunnel, with quality haircut):**

- Local lift: +1.92% to Finished Signup Onboarding
- Globalization: 5% of total Faire GMV
- Population: NUX → 3x multiplier
- Haircuts: 50% quality haircut (upfunnel metric) + 60% F&S
- Calculation: 1.92% × 5% × 3 × 0.5 × 0.4 = **~0.06% GMV lift**

---

## Tips for common edge cases

- **EUR XP:** Use the % of total Faire GMV that came from your EUR XP population, then apply 5x multiplier.
- **Targeting both NUX and non-NUX:** Separate the effects: `(NUX_lift × NUX_globalization% × 3) + (non_NUX_lift × non_NUX_globalization% × 1)`, then apply haircuts.
- **F30 GMV as primary metric and targeting Never Ordered Retailers:** Using Dollars/Brand Orders segmented to Never Ordered Retailers is equivalent and avoids the 30-day cure wait.
- **Unsure about quality haircut for an upfunnel metric other than Signup Conversion:** Default to consulting S&A. Don't skip the haircut without their sign-off.
