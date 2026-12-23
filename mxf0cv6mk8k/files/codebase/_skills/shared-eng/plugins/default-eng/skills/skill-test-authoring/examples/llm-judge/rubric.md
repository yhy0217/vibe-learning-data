# Evaluation Rubric: Technical Explanation Quality

Score each dimension on a **1–5 integer scale** (no floats).
Reason briefly before assigning a score.

---

## Dimension 1 — Clarity

Is the explanation easy to follow?
Clear sentence structure, logical flow, appropriate vocabulary for engineers.

| Score | Rubric                                                              |
| ----- | ------------------------------------------------------------------- |
| 5     | Crystal clear — any software engineer can follow without re-reading |
| 4     | Mostly clear with one minor ambiguity                               |
| 3     | Understandable but requires some effort                             |
| 2     | Confusing in places — unclear structure or overloaded jargon        |
| 1     | Difficult to understand throughout                                  |

---

## Dimension 2 — Accuracy

Is the technical content correct?

| Score | Rubric                                              |
| ----- | --------------------------------------------------- |
| 5     | Fully accurate — no errors or misleading statements |
| 4     | Mostly accurate with one minor imprecision          |
| 3     | Correct overall but contains a notable imprecision  |
| 2     | Contains a significant factual error                |
| 1     | Fundamentally incorrect                             |

---

## Dimension 3 — Completeness

Does it cover the core concept adequately in the given length?

| Score | Rubric                                                   |
| ----- | -------------------------------------------------------- |
| 5     | Covers all essential aspects without unnecessary padding |
| 4     | Covers the main points; one minor aspect omitted         |
| 3     | Covers the basics but misses an important aspect         |
| 2     | Noticeably incomplete — core aspects missing             |
| 1     | Far too brief or off-topic                               |

---

## Response format

Return **only** this JSON — no prose before or after:

```json
{
  "dimensions": {
    "clarity": { "score": 0, "reasoning": "" },
    "accuracy": { "score": 0, "reasoning": "" },
    "completeness": { "score": 0, "reasoning": "" }
  },
  "overall_score": 0,
  "score_out_of": 5
}
```

`overall_score` = `round(mean(clarity, accuracy, completeness))`.
