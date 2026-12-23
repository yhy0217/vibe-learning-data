# Model Selection for Workflow Operations

The point of executing a plan as a workflow is to **pay for the right model on
each step**: cheap models for mechanical work, capable models for hard reasoning.
This keeps a multi-step run fast and inexpensive without sacrificing quality where
it matters.

Always run `faire-agent models` to see the live list — it changes over time. The
families and effort variants below are the current menu.

---

## Families

| Family   | Character                        | Use for                                        |
| -------- | -------------------------------- | ---------------------------------------------- |
| `haiku`  | Fastest, cheapest                | Mechanical / high-volume / low-ambiguity steps |
| `sonnet` | Balanced — the default workhorse | Most code generation, refactors, tests         |
| `opus`   | Most capable, most expensive     | Architecture, ambiguous design, hard debugging |
| `fable`  | Specialty model (check `models`) | Only when you have a specific reason           |

## Reasoning-effort variants

Each family has effort suffixes that trade latency/cost for deliberation:
`-low`, `-medium`, `-high`, `-xhigh`, and `opus-max`. Examples: `haiku-high`,
`sonnet-high`, `opus-high`, `opus-max`. Bare names (`sonnet`) use the default
effort.

- Step is **easy but you want it reliable** → bump effort one notch
  (`haiku-high`, `sonnet-high`) before jumping a whole family.
- Step is **genuinely hard reasoning** → move up a family (`opus`), then raise
  effort (`opus-high`/`opus-max`) only if needed.

### Validation caveat for effort variants

The runtime (`faire-agent models`) accepts the effort variants, but the published
agent-profile **JSON schema currently enumerates only `sonnet`, `opus`, `haiku`**
(plus `claude-*` / `gpt-*` patterns and Jinja template strings). So a `model:
sonnet-high` may be flagged by `faire-agent validate` even though the run would
accept it. To stay portable:

- Prefer the **base family names** (`sonnet`, `opus`, `haiku`) in the profile —
  they always validate.
- If you need a specific effort level and want clean validation, use the explicit
  **`claude-*` version string** for that step instead.
- If you do use an effort suffix and `faire-agent validate` flags it, that's the
  schema (not the runtime) — drop back to the base family or a `claude-*` id.

---

## Operation → model matrix

| Operation in the plan                                              | Recommended model        |
| ------------------------------------------------------------------ | ------------------------ |
| Discover/list files, grep, read config, parse a manifest           | `haiku`                  |
| Validate inputs, classify, check eligibility / skip conditions     | `haiku` / `haiku-high`   |
| Summarize findings, write a short report                           | `haiku` / `sonnet`       |
| Scaffold boilerplate from a clear template                         | `haiku-high` / `sonnet`  |
| **Standard code generation** (a feature across a few files)        | `sonnet` (default)       |
| Write/extend tests for generated code                              | `sonnet`                 |
| Refactor with non-trivial logic, multi-file edits                  | `sonnet-high`            |
| Design APIs / data models, resolve ambiguity, cross-cutting change | `opus` / `opus-high`     |
| Hard debugging, subtle concurrency/correctness reasoning           | `opus-high` / `opus-max` |
| Final review/verification of the generated code                    | `sonnet-high` / `opus`   |

Rules of thumb:

1. **Set `defaults.model: sonnet`** and override only where a step is clearly
   cheaper or clearly harder.
2. **Don't pay Opus for plumbing.** Discovery, listing, and mechanical edits are
   `haiku` territory.
3. **Reserve Opus for reasoning**, not volume. A 200-file mechanical loop on Opus
   is wasteful; run it on `haiku`/`sonnet`.
4. **Put the hardest thinking up front** (design/discovery) on the strong model so
   the cheaper downstream steps execute a good plan.
5. **Add a one-line rationale comment** above each operation's `model:` so the
   choice is reviewable.

---

## Per-iteration model selection (loops)

`model` accepts a Jinja string, so you can pick a model per loop iteration based
on the item — e.g. big/complex files get `sonnet`, trivial ones get `haiku`:

```yaml
implement_each:
  for: { var: file, items: discover.files }
  model: "{{ 'sonnet' if file.complex else 'haiku' }}"
  prompt: Implement the planned changes in {{ file.path }}.
```

---

## Worked example

Plan: "Add a `/health` endpoint with a unit test."

| Operation    | Model         | Why                                           |
| ------------ | ------------- | --------------------------------------------- |
| `discover`   | `haiku`       | Just locate the router + test dirs.           |
| `design`     | `sonnet`      | Decide response shape + where it lives.       |
| `implement`  | `sonnet`      | Standard endpoint code.                       |
| `write_test` | `sonnet`      | Straightforward unit test.                    |
| `verify`     | `sonnet-high` | Read the diff critically before handing back. |

No Opus needed — the task is routine. Escalate to `opus` only when the plan
involves real design ambiguity or tricky correctness reasoning.
