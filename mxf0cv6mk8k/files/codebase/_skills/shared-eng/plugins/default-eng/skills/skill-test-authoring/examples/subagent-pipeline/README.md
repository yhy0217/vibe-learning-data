# Example: Subagent Pipeline Testing

This example shows how to test a **two-stage subagent pipeline** — a skill that
orchestrates two sequential passes instead of a single undirected agent loop.

## Approach: orchestrate with the `subagent` tool

We use the standard `faire_promptfoo_provider` shim with a two-stage pipeline
prompt. The prompt splits two roles and picks one from the user turn:

- **Orchestrator** — gets the pipeline request. It runs no file tool itself.
  It calls `subagent` once per stage, with the fixed prompt `Run Stage 1.`
  then `Run Stage 2.`
- **Worker** — gets `Run Stage 1.` or `Run Stage 2.` It runs that stage with
  the file tools and never calls `subagent`.

The role split is required, not stylistic. The provider gives the same system
prompt to the parent run and to every child run. A prompt that only tells the
agent to delegate would make each child delegate again, down to
`MAX_SUBAGENT_DEPTH`. A prompt that only lists the stage steps lets the parent
do both stages itself and never delegate, which fails the `metadata.subagents`
assertions.

`sandbox: ./fixtures/sample-doc` pre-populates the working directory with
`input.md` before the run.

## Pipeline

```text
fixtures/sample-doc/input.md
         │
         ▼
   Stage 1: Summarizer (child subagent — "Run Stage 1.")
         │  → bullet-point summary (summary.txt)
         ▼
   Stage 2: Formatter  (child subagent — "Run Stage 2.")
         │  → structured markdown report (report.md)
         ▼
  metadata.subagents + promptfoo assertions
```

The parent and both child stages are executed by the same provider runtime, and
each child run is recorded in `metadata.subagents`.

## Running

```bash
cd skills/skill-test-authoring/examples/subagent-pipeline
export ANTHROPIC_API_KEY=...
npx promptfoo eval --config promptfooconfig.yaml
npx promptfoo view        # open results in browser
```

## Verifying subagent usage

The key question for pipeline tests is: _did the two stages actually run in
sequence, or did a single pass happen to produce both files?_

The config now uses two complementary checks:

1. **Delegation checks** via `metadata.subagents`:
   - exactly two child entries, with the prompts `Run Stage 1.` and
     `Run Stage 2.` in that order
   - each child has non-empty prompt/output
   - parent trace includes at least one `subagent` tool call

   The prompt check is what pins the contract. A count-only check such as
   `length >= 1` stays green when the parent delegates Stage 1 and then runs
   Stage 2 itself, and the ordering check below accepts file operations from
   parent or child by design — so no other assertion would catch that drift.

2. **File-op ordering checks** via `check_pipeline_order.py`, which verifies:

```text
write_file(summary.txt)   ← Stage 1 wrote its intermediate output
read_file(summary.txt)    ← Stage 2 read Stage 1's output  (context isolation)
write_file(report.md)     ← Stage 2 wrote the final report
```

All file operations must appear **in this relative order**. If any step is
missing or out of order, the assertion fails with a specific reason.

`metadata.trace` covers the parent run only, so a delegated stage puts its file
operations in `metadata.subagents[n].traces` instead. `check_pipeline_order.py`
rebuilds the full order first: it walks the parent trace and splices each
child's own trace in at that child's `subagent` call, recursively. Write your
own ordering assertions the same way, or they will read an empty file-op list
as soon as the skill starts delegating.

This is more reliable than checking `sandbox_files` alone, because a one-pass
agent could write both files without reading the intermediate artefact — which
satisfies the file-existence checks but violates the context-isolation contract.

Each delegated subagent entry has this shape:

```python
{
    "prompt": "Summarize input.md into summary.txt...",
    "output": "Subagent response text...",
    "traces": [...],
    "tool_calls": [...],
    "skill_calls": [...],
    "subagents": [],
}
```

Parent tool trace entries still use:

```python
{
    "tool_name":  "write_file",          # or "read_file", "list_directory", …
    "arguments":  {"file_path": "summary.txt", "text": "…"},
    "result":     "…",
    "timestamp":  "2026-01-01T00:00:00Z",
}
```

Assertion scripts access provider metadata via:

```python
metadata = context["providerResponse"]["metadata"]
subagents = metadata["subagents"]
trace = metadata["trace"]
```

## Adapting for your skill

1. Replace the `system_prompt` in `promptfooconfig.yaml` with your skill's
   actual stage instructions.
2. Replace `fixtures/sample-doc/input.md` with representative input for your
   skill. Point `sandbox:` at the directory that contains it.
3. Update `assertions/check_structure.py` to check for your skill's expected
   output contract (required sections, required fields, etc.).
4. Update `assertions/check_pipeline_order.py` with the file names and
   operation sequence that prove your skill's stages ran in the correct order.
5. Adjust the model name in `promptfooconfig.yaml` to match what your skill
   uses.

## Metadata returned by the provider

Assertion scripts can access all three artefacts via
`context.providerResponse.metadata.sandbox_files`:

| Key           | Description                          |
| ------------- | ------------------------------------ |
| `input.md`    | Original document (for traceability) |
| `summary.txt` | Intermediate Stage 1 output          |
| `report.md`   | Final Stage 2 output                 |

Use `.endswith("report.md")` when iterating `sandbox_files` so your assertions
are agnostic to key nesting depth — the same convention used in the
[spec-draft CI test harness (PR #146)][pr146].

[pr146]: https://github.com/Faire/shared-eng/pull/146
