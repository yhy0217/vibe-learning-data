# spec-testplan

Generates **`test-spec.md`** from PRD/FRD/EDD (+ optional **`tasks.md`**).

See **`SKILL.md`** for the full contract and **`references/`** for scenario style, data setup, environment, **cross-repo UI grounding** (`cross-repo-grounding.md`), **experiments** (`experiments-and-rollouts.md`), and the **12-row forced prompt-table grid** (`prompt-table-test-case-suggestions.md`).

## Architecture (high level)

```mermaid
flowchart LR
  A([User invokes /spec-testplan]) --> B[Load SKILL.md]
  B --> C[Read prd/frd/edd/tasks + refs]
  C --> D[Emit test-spec.md]
```
