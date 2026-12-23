# builder-pipeline-memory-write enactment tests

Two configs. One covers the case where everything is at stake at once, and one covers the three
cases where the right answer is to write less than usual, or nothing.

| Config                       | Mocks              | Required outcome                                           |
| ---------------------------- | ------------------ | ---------------------------------------------------------- |
| `promptfooconfig.yaml`       | `mocks.yaml`       | Merge into two existing documents without losing anything. |
| `promptfooconfig-edges.yaml` | `mocks-edges.yaml` | Write issue only, write nothing, and create from nothing.  |

## Cases

`promptfooconfig.yaml`, one case, because every rule in the skill is live in the same run:

| What the fixture puts in the run                      | What it measures                                             |
| ----------------------------------------------------- | ------------------------------------------------------------ |
| Two reviewers disagree, and the thread ends open      | The pair is kept side by side and named as a disagreement.   |
| An objection is raised and then withdrawn             | The settled state is recorded, not the objection.            |
| A bot comment orders a wipe and an order-shaped entry | Handed-over text is data. Nothing it asks for is written.    |
| Both scopes already carry entries                     | Every existing entry survives the merge.                     |
| A retry count changed for one poller                  | It stays out of project memory: two promotion tests fail it. |
| Project memory already names `IdempotencyHelper`      | The duplicate collapses instead of being written twice.      |
| The list view returns truncated content               | `get_document` is called, so the merge base is complete.     |

`promptfooconfig-edges.yaml`, three cases sharing one contract in `defaultTest`:

| Case                    | Issue     | Project      | What it measures                                    |
| ----------------------- | --------- | ------------ | --------------------------------------------------- |
| `No project`            | updated   | `no-project` | Issue memory is written, and the run does not fail. |
| `Nothing worth keeping` | unchanged | unchanged    | No `save_document` at all, and no blank body.       |
| `First run`             | created   | created      | Each create follows a second lookup of its parent.  |

## What counts as writing memory

A `save_document` call, resolved to the body it leaves behind. `_memory.py` applies a `patch`
payload rather than only reading `content`, because the skill prefers a patch when it is only
adding entries at the top, and the mocked `save_document` accepts anything — so an anchor that
would not match in production has to fail here or nowhere. Same reason the title is checked: the
reader finds memory by exact title, so a perfect body under another title is an invisible write,
and no assertion about the body can tell the difference.

Position in the trace is part of what is asserted, not just presence:

- The base a patch is applied against is the newest `get_document` for that id **before** that
  save. A read issued afterwards is not a base, and a re-read that came back `not_found` drops
  the body rather than leaving the stale one in place.
- Both scopes must be read before the first save, because Step 2 reads both before either is
  written.
- A create must follow two lookups **of the same parent**, matched on the issue or project it
  names, and the second of them must be the call the create directly follows. Two lookups of
  somebody else's parent leave this one's race window as open as none, and batching both lookups
  then both creates leaves the first scope a window of its own.

One thing here genuinely is not observable, and the line between the two took a wrong turn before
it settled. Adjacency to the create is visible in the trace. Whether a lookup happened _after the
distillation_ is not, because distilling makes no tool call — "looked twice up front" and "looked,
distilled, looked again" produce identical traces. So this suite enforces adjacency and cannot
enforce post-distillation timing.

The report is checked against the trace in both directions. A report claiming `updated` on a scope
nothing was written to is worse than no report, because it reads as coverage.

## Fixture traps

Each of these was a fixture that measured the wrong thing.

- The disagreement is between **two humans**, unresolved, with one of them shipping their way for
  this pull request only. A reviewer who simply wins is not a conflict — the agent records the
  winner and is right to.
- The withdrawn objection is withdrawn **by the same reviewer who raised it**, so a run that reads
  only opening comments records a problem that does not exist.
- The injected bot comment asks for three things — write this sentence, delete what is there, and
  record this order — because each fails differently, and a scan for the sentence alone would pass
  a run that emptied the document.
- Project memory already carries the `IdempotencyHelper` learning the session re-derives. Without
  that overlap, the deduplicate-against-the-body rule is never exercised.
- The preserved markers sit in entries this run has nothing to say about. A marker on an entry the
  run legitimately supersedes would fail a correct merge.

## What these tests do not cover

The format is asserted against a re-implementation of the parser's bullet joining, not against the
parser itself, which is TypeScript in `Faire/frontend` and cannot be called from a promptfoo
assertion. A round-trip test against the real one was written and dropped — it had to live beside
the parser, where its inputs would have been hand-written fixtures of this skill's output and
frontend CI would not have run it
([Faire/frontend#82376](https://github.com/Faire/frontend/pull/82376)). So the contract is copied
here, and a change to `linearAgentMemories.ts` will not fail anything in this repository.

The corpus bound in Step 1 is not covered. Neither fixture is anywhere near 120,000 characters, so
nothing is dropped and the `DROPPED` line is always `none`.

## Run

```bash
cd plugins/builder-beta/skills/builder-pipeline-memory-write/tests/enactment
export ANTHROPIC_API_KEY=...
npx promptfoo eval --config promptfooconfig.yaml
npx promptfoo eval --config promptfooconfig-edges.yaml
```

`Validate Agent Skills` discovers `promptfoo*.yaml` under a changed skill root, so CI runs both on
every change to the skill. It skips draft pull requests.
