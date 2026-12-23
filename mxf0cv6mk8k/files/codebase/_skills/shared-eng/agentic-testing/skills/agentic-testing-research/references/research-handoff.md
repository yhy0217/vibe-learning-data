# Research handoff

What the Research stage hands to Plan. The Research skill writes it, `write_research.py check`
enforces it, and the Plan stage reads it. Prefixes, uploads, and the Checkout are in
`agentic-testing/references/handoff.md`.

Research is a child subagent with its own disk, so what it hands to Plan goes through
S3 only, under `<resources_prefix>/research/`. Research writes each object once, and
`research.json` last. The Plan stage downloads them with `handoff.py` and never opens
the source Research read.

- `research.md`: what Research found, for a person and for the generator to read.
- `research.json`: the fields the generator reads without opening code. The shared
  `write_research.py check` enforces this shape for every run type:

```json
{
  "schema_version": 1,
  "run_type": "PR|feature",
  "subject": "<run.json subject>",
  "source_sha": "<run.json source_sha>",
  "testable": true,
  "reason": "<at most 100 characters; required unless testable is true>",
  "summary": "<what is under test, in a few sentences>",
  "apps": [
    { "name": "<one of the platform's Apps>", "entry_route": "<optional path>" }
  ],
  "settings": [{ "key": "<setting key>", "value": true, "gate": false }],
  "clients": [{ "client": "web|ios|android", "researched": true }],
  "sources": [{ "kind": "<pr|doc|notion|...>", "ref": "<URL or path>" }],
  "open_questions": ["<one self-contained line each>"],
  "discrepancies": [
    {
      "claim": "<what the source says>",
      "code_does": "<what the code does>",
      "consequence": null
    }
  ],
  "artifacts": { "<name>": "<path relative to research/>" }
}
```

`testable` is `false` when nothing can be verified through the app UI, and `null` when
that could not be settled; both carry a `reason`, and Plan then returns `skipped`.
`apps`, `settings`, and `discrepancies` are `[]` when `testable` is not `true`. The
object may carry more fields for its run type, and `artifacts` names files that sit
next to it, which the check requires to exist.

- A `PR` run also hands on `pr_context.json`, the file Plan, Report, and the platforms'
  PR tooling already use: the PR's facts and the full `pr_analysis`. Research uploads it
  as `research/pr_context.json`; Plan downloads it into its plan folder, and uploads
  `plan/pr_context.json` as before, which is the copy Report reads. `research.json` is
  a projection of `pr_analysis` and points at it through `artifacts.pr_context`.

- A `feature` run's `research.json` also carries the fields the feature research
  reference defines (`owners`, `projects`, `entity_state_gates`, `backend_investigation`,
  `test_specs`, `localization`, `commits`, `skipped_repos`, and `slack` when the run gave a
  Slack input: `{read, channel, threads, skipped_reason, findings[{kind, summary, ref}]}`), and
  `artifacts` may name `acceptance-criteria.md`, `loom/<video_id>-transcript.md`, and
  `native-research/<client>.md`. `write_research.py check` requires them, and the
  headings of `research.md`, for a testable feature. Report reads `owners` to tag the
  author or DRI. Every file is uploaded under `research/` at its relative path.

A Research that is blocked, errored, or timed out uploads nothing Plan may use: the run
stops there. A missing `research/research.json` is the blocked result.
