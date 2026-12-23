# Bucket Result Contract

Write one result per failure bucket as compact JSON at `<artifacts_path>/result-<bucket_slug>.json`.
It is the only per-bucket file `resolve_action_plan` reads, and it must match
`contracts/bucket-result.schema.json`, which owns the field list. Verdict names and meanings
(action, confidence, follow-up reason, critique) are in `contracts/verdicts.md`. This file adds
only the rules below.

`culprit_pr_or_commit_url` is one clean URL, or null for a `follow-up` or `re-jail` with no culprit.
Keep optional fields compact. Scratch files go in `<artifacts_path>/debug/<bucket_slug>/`
(`failure-analysis.json`, `code-map.json`, `datadog-log-evidence.json`, `ranked.json`).
`resolve_action_plan` never reads them, and one worker never writes another bucket's directory.

## Fields

- `failure_class`: `test` or `infra` (`contracts/verdicts.md`, "Intake decision"); always set,
  top level, beside `action`.
- `scope` (optional): `test` (the default) or `project` (`contracts/verdicts.md`, "Scope"); top
  level, beside `failure_class`. A project bucket's `tests` hold every failing test across the window.
- `action.reason`: a follow-up reason from `contracts/verdicts.md`, follow-up only; no other
  strings.
- `action.commit_sha`: set whenever a concrete culprit SHA is localized, under exactly that key.
  `resolve_action_plan` reads no other key, and counts a result without `action.type` as invalid.
  Null only for `re-jail` or no localized SHA; a `follow-up` carries a SHA only for Low-confidence
  suspects and gate blocks.
- `action.reasoning` for a High/Med result: what the commit changed, which failing
  tests exercise that path, why it is the best candidate in the suspect range, when the
  failure first appeared, and the confidence rationale. No boilerplate. When a gate
  blocks it, also `e2e-culprit-finder-revert` "Reporting a block". The revert PR body
  is built from `reasoning`, `confidence_reasoning`, `touched_files` and
  `culprit_pr_or_commit_url`.
- `action.reasoning` for a follow-up with no High/Med culprit, except `infra` and
  `systemic-wave`: the primary test's last pre-failure passing SHA, first failing SHA,
  and how many suspect commits were inspected of the total (or the uninspected tail and
  why). With no pass, give the lookback searched; a later recovery pass is not an
  anchor. Name each unknown and why, including when no backward search ran.
- `action.failure_nature` (`revert` only, optional): `intended_change` when the failure is
  the change doing what it was meant to (a setting turned on before a dependency or the
  test is ready); `side_effect` when it is an unintended consequence, so the change likely
  has a bug; `unclear` when the evidence doesn't say. It renders as a "Bug or intended
  change?" note in the revert PR body.
- `action.test_update_needed` (`revert` only, optional): set when the culprit's intentional change
  left an E2E test stale. Give `<repo>:<path>:<line>` of the stale page object or spec, the stale
  locator or assertion, and a fix that passes with the behavior both on and off, with
  `failure_nature: intended_change`. The revert PR body turns it into a recovery plan
  (`e2e-culprit-finder-revert`, "PR body"). Never use it to turn a revert into a `follow-up`
  (`e2e-culprit-finder-evidence-scoring`, "test-needs-update").
- `action.ruled_out_earlier_candidates`: required when the revert SHA is later than the bucket's
  first failing commit. Give the earlier SHA and the concrete failure or diff evidence that it
  cannot explain the bucket. Without it, make the result a `follow-up`.
  Compare SHAs only within the same repo. For an infrastructure culprit in another repo,
  record its rollout time against the first failing app run in `action.reasoning` instead.
- `action.critique`: copy the output of "Critique" in `e2e-culprit-finder-evidence-scoring` verbatim; the verdict mapping
  is in `contracts/verdicts.md` ("Critique verdict").
- Prior rejection is enforced in `resolve_action_plan`
  (`e2e-culprit-finder-revert` "Prior rejection"); there is no field for it and no
  result key can bypass it.

If `ranked.json` is missing or incomplete, use the commit investigation you have. A concrete SHA
you judged the culprit or likely stays in `action.commit_sha` at its strongest supported confidence,
unless the ranked evidence contradicts it. If that confidence is High or Med, emit `revert` unless a
revert gate forces `follow-up`. Use `follow-up` for Low-confidence suspects and findings that can't
be safely localized. Shadow mode or an unexecuted action never removes a localized culprit from the
result.

## Open related reverts

The `notify` report lists every verified open revert for a scoped culprit SHA or signature for
any action including `follow-up` (`[]` if none), each with `relation: same-sha | same-signature`.
`same-signature` is related work, not the fix. This does not come from
`result-<bucket_slug>.json`: it comes from the live open-revert lookup in
`e2e-culprit-finder-revert` or the dispatch plan's `skipped_reverts`.
