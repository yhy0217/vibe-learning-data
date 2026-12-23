---
name: cuj-impact-check
description: >
  Grades whether a PR adds a brand-new Critical User Journey (CUJ) surface
  that ships with no matching test coverage, by dispatching to the repo's own
  cuj-impact-check-<repo> skill. Use when a caller such as
  agentic-testing-check needs a CUJ coverage verdict.
metadata:
  product_area: SAMURAI
  id: 495369b3-81d7-4771-b2d7-08f57b3a58c7
  version: 1
---

# CUJ Impact Check

Catch a new Critical User Journey surface that ships with zero matching test
coverage. Detection lives in the repo skill; this file is the dispatch and the
verdict.

## Steps

1. Load `cuj-definition` for what counts as a CUJ.
2. Run `cuj-impact-check-<repo>` for this repo's new-surface detection and
   coverage search.
3. Grade the result.

## Grading

`yes` — the repo skill found a new reachable surface on a CUJ path and no spec
covers it.

`unknown` — `cuj-definition` was unreachable, or the surface is ambiguous.
Carry the uncertainty into the evidence.

`no` — a spec already covers the surface, the surface sits off every CUJ path,
or the same PR adds the spec.

## Output

Return the verdict to the caller.

```json
{
  "cuj_impact": "yes|no|unknown",
  "evidence": "<the new surface, and where coverage was searched>"
}
```
