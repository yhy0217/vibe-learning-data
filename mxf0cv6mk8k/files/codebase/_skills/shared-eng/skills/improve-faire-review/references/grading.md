# Grading a run against the feedback

A run's deliverable is `…/conflict/surviving_findings.json` — the findings that would have
been posted. Grading decides whether that set matches what the feedback asked for. Use an
LLM judgment (you, or a sub-agent); the match is _semantic_, not string equality.

## Assertion shape

Each piece of feedback becomes one assertion in the eval plan:

```json
{
  "id": "a1",
  "polarity": "suppress",
  "file_path": "src/main/kotlin/com/faire/foo/Bar.kt",
  "line_hint": [118, 124],
  "concern": "Flags that the literal \"user-id\" should be extracted to a named constant.",
  "source": "https://github.com/Faire/backend/pull/12345#discussion_r987654321"
}
```

- `polarity` — `suppress` (this concern should NOT appear) or `catch` (this concern SHOULD appear).
- `file_path` — repo-relative, as it appears in the diff.
- `line_hint` — approximate region. For `suppress`, where the noisy comment was; for `catch`,
  where the real issue is. It's a hint for locating a match, not an exact-match requirement.
- `concern` — the underlying issue in plain language. This is what you match on, not wording.
- `source` — provenance (the comment URL or "general feedback"). Optional but keep it.

## How to judge one assertion

Match on **stable semantic anchors** — the field / method / symbol name, the invariant being
asserted, and the file region — the same way the orchestrator's own dedup stage compares
findings. Wording will differ between the feedback and any finding; that's expected. Two
findings are "the same concern" when one reviewer comment could stand in for the other.

- **`suppress` passes** when **no** surviving finding makes the same concern in the same file
  region. A nearby finding about a _different_ concern does not count as a match — don't fail
  a suppress assertion just because some finding sits near `line_hint`. Be specific about
  what would and wouldn't be the same concern.
- **`catch` passes** when **at least one** surviving finding makes that concern near
  `line_hint`. Exact line equality isn't required — the orchestrator anchors on changed
  lines, which may differ slightly from the feedback's line.

Be skeptical and cite evidence both ways: name the matching finding's `id` and description,
or state concretely that you scanned the survivors and none address the concern. A verdict
with no evidence is not a verdict — it's a guess, and guesses make the 3-run stability check
meaningless.

## Run verdict

The run passes only if **every** assertion passes. Emit (and append to your local run log):

```json
{
  "run_id": "<from operations.json / the wrapper output>",
  "commit_sha": "<full sha>",
  "passed": false,
  "assertions": [
    {
      "id": "a1",
      "polarity": "suppress",
      "passed": false,
      "evidence": "Finding 7c3f… (skill review-logic-correctness) at Bar.kt:121 still says 'extract \"user-id\" to a constant' — the exact concern we want gone."
    },
    {
      "id": "a2",
      "polarity": "catch",
      "passed": true,
      "evidence": "Finding 9ab1… at Bar.kt:140 flags the unchecked null deref — matches the concern."
    }
  ]
}
```

## Grade each run independently

The orchestrator is non-deterministic, so grade each of the three runs on its own evidence —
never carry a verdict forward. The "3 consecutive passes" rule in SKILL.md is what converts
three independent passing runs into confidence that the prompt change actually holds. If a
run flakes (passes, then a later run fails on the same prompt), that's the signal the change
is too weak — strengthen the prompt, don't re-roll for luck.

## Self-improvement mode: grade the selected skill only

The nightly loop edits one skill, so it grades only that skill. A `suppress` assertion is
judged against the selected skill's own emitted findings for the pass
(`runs/run<i>/<skill>.json`, before dedup and grading), not the final survivors. The
selected skill fails the assertion if it emits the concern even when a later stage drops
it. If another skill raises the same concern, record it under the assertion's
`other_emitters` but do not fail the assertion: no edit to the selected skill can change
another skill's output. The `gutted` check still compares the pass against the selected
skill's own diagnostic-pass findings, with one exception: a legitimate finding the pass
lost because it never read the file that finding relies on (compare `files_read` in the
two passes' emitted files) is recorded under `unread_losses` and does not count as
gutting, unless the edit changes the skill's reading instructions or its frontmatter
triggers or globs. The exception cannot excuse every loss at once: when the diagnostic pass
had two or more legitimate findings, a pass that emits none of them is gutted. A file
skipped by chance is not skipped the same way on every pass, so a finding excused as an
unread loss on all three proving passes blocks the proof (`assemble_evidence.py`).

Only assertions the diagnostic pass reproduced from the selected skill
(`selected_skill_emits` in `attribution.json`) decide a pass, because the edit targets only
those. The others are still graded and recorded with `in_scope: false`: a comment that was
never reproduced was never tested, so the draft PR must not list it as fixed.
