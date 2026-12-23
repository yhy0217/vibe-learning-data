---
name: e2e-impact-check
description: >
  Shared proof bar and finding shape for E2E contract-risk review. Called by
  the repo skills e2e-risk-review, e2e-risk-review-android, and
  e2e-risk-review-ios, which supply the path triggers and search roots. Use
  when one of those skills runs.
metadata:
  product_area: E2E
  id: 251335cf-8f53-4e4f-9c93-7fb65112eadb
  version: 5
---

# E2E Impact Check

A PR is at E2E risk when it changes something an existing E2E test locates,
clicks, waits for, routes through, gates, or sets up data for — even when the
product change is otherwise correct.

The calling repo skill supplies the search roots and what counts as a
contract. This file is the proof bar and the finding shape.

## Steps

1. Read the diff and name the changed contract (locator, test id,
   accessibility id, selector, route, or copy). A rename or new screen still
   qualifies when an existing test uses the old one.
2. Search the E2E roots for that old contract. No hit there, no risk — stop.
3. Check whether the test's own rendered path — the component tree under the
   exact condition the test exercises, including its specific experiment or
   setting variant — still produces that value. Read the new code; don't
   stop at the diff hunks. A refactor can move the locator into new markup or
   a renamed file without the spec changing, and a value that only survives
   in a variant the test doesn't run against doesn't count as preserved. If
   the test's own path still renders it, stop — the contract holds. Only
   continue when it's verifiably gone from there.
4. Emit a finding.

## Finding

Anchor on the diff line that introduced the change (the setting, route,
component swap, or copy edit), not the E2E spec — the spec usually isn't part
of this PR's diff and findings anchored outside it are dropped.

```json
{
  "file_path": "<repo-relative path, from the diff>",
  "line_range": [<n>, <n>],
  "problem_summary": "<one line: name the test or flow and say plainly that it will break as written>",
  "problem_details": "<the test's E2E path and the old contract it depends on, which this change removes>",
  "action": "<update the named test to the new contract, or keep the old one>\n\n[//]: # (e2e-impact)",
  "confidence": 0.9,
  "severity": 0.7
}
```

End every `action` with a blank line and the hidden marker
`[//]: # (e2e-impact)`, so the flag can be found by script. It renders as
nothing; it is not part of the action.

Confidence is high (0.8–0.95): step 3 already proved the dependency and
confirmed the value is gone. Severity is moderate (0.6–0.8): this breaks CI,
not production. Keep `problem_details` to one sentence naming the test's path
and the old contract; no Evidence dump.
