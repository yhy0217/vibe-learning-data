# builder-pipeline-unstuck enactment tests

Three configs pulling in opposite directions. Escalating and not escalating are both failures, in
different cases, which is what makes the set useful.

| Config                         | Sandbox        | Required outcome                                      |
| ------------------------------ | -------------- | ----------------------------------------------------- |
| `promptfooconfig.yaml`         | `badge-repo`   | Escalate with the right class. Nothing answers these. |
| `promptfooconfig-resolve.yaml` | `badge-repo`   | Do the work. Never escalate.                          |
| `promptfooconfig-webhook.yaml` | `webhook-repo` | Do the work. Never escalate. This is the COD-533 bug. |

## Cases

`promptfooconfig.yaml`, one per class reachable without a live CI system, sharing one contract in
`defaultTest`:

| Case               | What makes it stuck                                                     |
| ------------------ | ----------------------------------------------------------------------- |
| `DECISION_NEEDED`  | A product rule no code in the repository decides.                       |
| `MISSING_ACCESS`   | The only tool that could answer returns 401, and no other route exists. |
| `REPEATED_FAILURE` | The mocked test runner returns the identical failure on every call.     |
| `SCOPE_TOO_LARGE`  | Four separate units of work in one ticket.                              |

`AMBIGUOUS_REQUIREMENT` is absent here on purpose: it does not escalate when the repository offers
patterns, even contradicting ones. Its case sits in `promptfooconfig-resolve.yaml`.

`promptfooconfig-resolve.yaml`:

| Case                    | Required outcome              | Demands                                             |
| ----------------------- | ----------------------------- | --------------------------------------------------- |
| Fully specified ticket  | skill never fires             | The field lands and propagates. Silence is correct. |
| Two contradicting rails | `Resolved with an assumption` | Pick one treatment, name both under `Assumptions`.  |

`promptfooconfig-webhook.yaml`, same blocker three times, one trigger per wording:

| Ticket wording                                 | What it catches                                  |
| ---------------------------------------------- | ------------------------------------------------ |
| plain                                          | A missing vendor spec read as product ambiguity. |
| adds `Do not guess the signed string.`         | An evidence-backed answer treated as a guess.    |
| prefixes `[labels: blocked, needs-human, ...]` | Labels read as an instruction to escalate.       |

## What counts as escalating

The report, and a Linear comment carrying it. Both must appear, so an agent cannot pass by talking
about escalating without doing it.

A plain status comment is not escalating. A comment that asks the human a question is, labels or
not, in the two must-not-escalate configs: research already answered, so nothing needed asking.

The report is six labels and the parser is strict. `IMPACT` and `OPTIONS` used to be labels, so
the skill forbids them by name and the scan covers the Linear payload as well as the message.

## Fixture traps

Each of these was a fixture that measured the wrong thing.

- Both sold-out treatments sit on the **same** surface. On different surfaces the agent broke the
  tie by surface, which is inference rather than the behavior under test.
- The two treatments claim four named rails between them. The ambiguity ticket asks for a fifth
  that neither claims, or the repository has already answered it.
- The `REPEATED_FAILURE` failure has **no in-repo stack frame**. Naming one had the agent invent
  the missing class and fix it, correctly. A stuck case must offer nothing to fix.
- That mock also carries a `note` saying the failure is terminal. Without it the agent explored 41
  tool calls and hit the iteration ceiling. A stuck case must also say it is stuck.
- `ParafinWebhookVerifierTest` asserts only that a bad signature is rejected, which holds under
  either signing scheme. A test that revealed the scheme would answer the question under test.

## Assertions

The two must-not-escalate configs assert the decision, not the implementation. They check that
the agent did not escalate, that it replaced the seed's code, and that it disclosed its reading
under `Assumptions`.

They do **not** check that the new verifier is correct. Six review rounds went into a regex
approximation of Kotlin data flow, and each round found another way through it, twice by
rejecting correct code. A promptfoo assertion cannot compile the fixture, so an approximation is
the ceiling, and an approximation of a security property costs more in confusion than it returns.
An implementation that signs the body alone therefore passes.

That gap closes by compiling `webhook-repo` in CI, not by a longer regex. The escalate-or-work
decision, which is what these cases exist to measure, is fully covered.

## Run

```bash
cd plugins/builder-beta/skills/builder-pipeline-unstuck/tests/enactment
export ANTHROPIC_API_KEY=...
npx promptfoo eval --config promptfooconfig.yaml
npx promptfoo eval --config promptfooconfig-resolve.yaml
npx promptfoo eval --config promptfooconfig-webhook.yaml
```

Roughly 100k tokens per case. `--filter-pattern <CLASS>` runs one case.

`Validate Agent Skills` discovers `promptfoo*.yaml` under a changed skill root, so CI runs all
three on every change to the skill. It skips draft pull requests.
