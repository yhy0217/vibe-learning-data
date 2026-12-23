# Example: Weighted Assertions (Tiered Test Pyramid)

This example shows how to build a **tiered test pyramid** using Promptfoo's
`weight` and `threshold` fields — a pattern that lets structural format checks
dominate the overall score while still capturing semantic content quality.

## Approach: three tiers of assertions

Instead of treating all assertions equally, each assertion is assigned a weight
that reflects how critical it is to the overall correctness of the output:

| Tier           | `weight` | Purpose                                                                                                                                                                         |
| -------------- | -------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Structural** | 3        | Verifies the output format contract (file written, required sections present). A malformed output cannot be meaningfully evaluated for quality, so these carry the most weight. |
| **Semantic**   | 1        | Verifies content quality (bullet points present, prose non-empty). A single content failure should not block CI if the structure is correct.                                    |
| **Efficiency** | _(none)_ | Latency guardrail — always a hard failure if breached, but contributes no weight to the weighted score.                                                                         |

The test case sets `threshold: 0.8`, meaning the weighted fraction of passing
assertions must reach 80 %. With two structural checks at weight 3 each and two
semantic checks at weight 1 each (total weight = 8), a single semantic failure
(−1/8 = 12.5 %) still leaves the score at 87.5 % — above the threshold. But a
single structural failure (−3/8 = 37.5 %) drops the score to 62.5 % — below
the threshold, causing a hard failure.

## Tier weights and the threshold

```text
Assertion                          weight   tier
─────────────────────────────────────────────────────────────────
README.md written to sandbox          3     structural
README.md has ## Overview/## Features 3     structural
## Features has ≥ 3 bullet points      1     semantic
Agent mentions README.md               1     semantic
Latency < 60 s                       n/a    efficiency (hard cap)
─────────────────────────────────────────────────────────────────
threshold: 0.8  →  weighted pass rate must reach 80 %

Example outcomes
  All pass                      → score 1.0  ✓
  1 semantic failure (−1/8)     → score 0.875 ✓  (above threshold)
  1 structural failure (−3/8)   → score 0.625 ✗  (below threshold)
  Both structural fail (−6/8)   → score 0.25  ✗
```

## Running

```bash
cd skills/skill-test-authoring/examples/weighted-assertions
export ANTHROPIC_API_KEY=...
npx promptfoo eval --config promptfooconfig.yaml
npx promptfoo view        # open results in browser
```

## Triaging failures with the `metric` field

Every assertion is tagged with a `metric` value (`structural`, `semantic`, or
`efficiency`). The Promptfoo dashboard lets you filter by metric so you can
quickly see which tier is failing without reading through every assertion:

- **`structural`** failures mean the agent did not follow the output contract —
  the prompt or model needs to be fixed before quality can be assessed.
- **`semantic`** failures mean the format is correct but content quality is
  lacking — tweak the prompt or lower the threshold for acceptable quality.
- **`efficiency`** failures mean the agent is too slow — investigate model
  selection or prompt verbosity.

## Assertion scripts

### `assertions/check_format.py` (structural, weight 3)

Reads `README.md` from `metadata.sandbox_files` and checks that both
`## Overview` and `## Features` headings are present. Returns a partial score
(0–1) proportional to the number of required sections found, so Promptfoo can
surface which heading is missing.

### `assertions/check_content.py` (semantic, weight 1)

Reads `README.md` from `metadata.sandbox_files` and performs two checks:

1. `## Features` contains at least 3 bullet-point lines (`-`, `*`, or `+`).
2. `## Overview` contains non-trivial prose (≥ 20 characters after the heading).

Both checks must pass for the assertion to pass. The partial score (0, 0.5, or
1.0) is proportional to how many checks passed, helping triage which content
issue occurred.

Assertion scripts access the output file via:

```python
metadata = context["providerResponse"]["metadata"]
sandbox_files = metadata["sandbox_files"]           # dict[filename, content]
readme = next(v for k, v in sandbox_files.items() if k.endswith("README.md"))
```

## Adapting for your skill

1. Replace the `vars.prompt` in `promptfooconfig.yaml` with the task your skill
   performs.
2. Replace `fixtures/features.txt` with representative input for your skill.
   Point `sandbox:` at the directory that contains it.
3. Update `assertions/check_format.py` with the section headings or fields your
   skill's output contract requires.
4. Update `assertions/check_content.py` with the content-quality rules that
   matter for your use case (word count, required keywords, schema shape, etc.).
5. Adjust weights to reflect how critical each tier is: raise structural weights
   if a bad format is always a hard failure; lower semantic weights if you want
   the suite to be lenient about content quality.
6. Adjust the `threshold` on the test case to set the minimum acceptable pass
   rate (0.0–1.0).
