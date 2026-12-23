# required_approvals

Entries that name who must approve. Each entry has `approvers`, a map of named keys. Any one member of a key approves it, and each key is separately required. Members, conditions and the `overridable` lock are in `SKILL.md` and below.

Pick the branch that fits the area, then copy its example.

| The area                                                                           | Use                                         |
| ---------------------------------------------------------------------------------- | ------------------------------------------- |
| Needs a team's approval                                                            | A new required approval (the default)       |
| Needs it even with AI approval and low risk                                        | The same approval, always required          |
| SOX-scoped, or must never be loosened                                              | An approval nothing beneath it can override |
| Could ship a bad change that goes undetected, uncontained or unfixable by a revert | Opt a folder out of relaxation              |
| Anyone in the repo review group may merge low-risk PRs alone                       | Low risk, everyone                          |
| Only my team merges alone, and we review the rest                                  | Low risk, my team, we review the rest       |
| Only my team merges alone, anyone else gets one human                              | Low risk, my team, anyone reviews the rest  |
| Never reaches production                                                           | Any risk                                    |

## Default for area rules

The recommended setup for an area is that its approval only applies when the AI reviewer has not approved or the risk is not low. Unless someone asks for something else, write area rules this way: add the `not` condition from the Conditions section of `SKILL.md` to the entry (first example below). If a rule should apply even with AI approval and low risk, the person asking has to say so (second example below).

## Loosening and locking

- `some-key: false` waives that key for the files the entry matches. A later entry can require it again.
- To waive several approvals at once, set each key to `false` in one entry, `any-human: false` plus each team key to drop. Name each key; there is no waive-all shorthand.
- `any-human` is the baseline human approval set by the global config. A nested file waives it with `any-human: false`, or requires it again with `any-human: {members: humans}`. `any-human: true` is not valid.
- `overridable: false` locks a key: no later entry, nested file or waiver can change or waive it. It can't be used with `oncall:` members.
- An entry that has conditions beyond `files.paths` can't both require and waive keys. Split it into two.

## Examples

### A new required approval for a directory (the default)

Apply the approval only when the AI reviewer has not approved or the risk is not low.

```yaml
version: 2
required_approvals:
  - reason: payments reviewers must approve checkout changes, unless the AI reviewer approved and the risk is low
    applies_when:
      not:
        ai_reviewer_approved: true
        ai_risk_is: low
    approvers:
      payments-reviewers:
        members:
          - "@jane-doe"
          - "@sam-lee"
```

### The same approval, always required

Only write it this way when someone asks for the approval to apply even with AI approval and low risk.

```yaml
version: 2
required_approvals:
  - reason: payments reviewers must always approve changes to checkout
    approvers:
      payments-reviewers:
        members:
          - "@jane-doe"
          - "@sam-lee"
```

### An approval nothing beneath it can override

```yaml
version: 2
required_approvals:
  - reason: sox-reviewers must approve ledger changes, and no nested file or waiver can drop it
    approvers:
      sox-reviewers:
        members:
          - github-team:sox-reviewers
        overridable: false
```

### Opt a folder out of relaxation

A parent folder or the repo default relaxes this area, and its owners want a second human on every PR. `any-human` is the baseline human approval set by the global config, so a nested file switches it back on with `members: humans`. Write it in the deepest folder it covers.

```yaml
version: 2
required_approvals:
  - reason: Changes here always need a second human
    approvers:
      any-human:
        members: humans
```

To keep test-only PRs relaxed, add an entry after it that waives only the baseline `any-human` for those files, so any team approval set earlier still applies. Later entries win.

```yaml
version: 2
required_approvals:
  - reason: Changes here always need a second human
    approvers:
      any-human:
        members: humans
  - reason: typescript-reviews authors need no second human for test changes when the AI reviewer approves and the risk is low
    applies_when:
      files:
        paths:
          - .*[.]test[.]tsx?
      authors:
        any_of:
          - team: typescript-reviews
      ai_reviewer_approved: true
      ai_risk_is: low
    approvers:
      any-human: false
```

### Low risk, everyone in the repo review group needs no second human

This waives only the baseline `any-human`; any team key set earlier still applies. To also drop a team's approval, set that team's key to `false` in the same entry, and add the entry after the team's own entry.

```yaml
version: 2
required_approvals:
  - reason: typescript-reviews authors need no second human here when the AI reviewer approves and the risk is low
    applies_when:
      authors:
        any_of:
          - team: typescript-reviews
      ai_reviewer_approved: true
      ai_risk_is: low
    approvers:
      any-human: false
```

### Low risk, my team merges alone, and reviews everyone else

The team key stays required for every author. A member's own PR counts, so team PRs only lose the second human, and outside authors need the team. Use a GitHub team, since the team is named again in `authors`.

```yaml
version: 2
required_approvals:
  - reason: payments-fe must approve changes here
    approvers:
      payments-fe:
        members:
          - github-team:payments-fe
  - reason: payments-fe authors need no second human when the AI reviewer approves and the risk is low
    applies_when:
      authors:
        any_of:
          - team: payments-fe
      ai_reviewer_approved: true
      ai_risk_is: low
    approvers:
      any-human: false
```

### Low risk, my team merges alone, anyone else gets any one human

Same as "my team merges alone, and reviews everyone else" without the team key, so outside authors need only the baseline `any-human` approval and the team is not asked.

```yaml
version: 2
required_approvals:
  - reason: payments-fe authors need no second human when the AI reviewer approves and the risk is low
    applies_when:
      authors:
        any_of:
          - team: payments-fe
      ai_reviewer_approved: true
      ai_risk_is: low
    approvers:
      any-human: false
```

### Any risk, for code that never reaches production

The "everyone in the repo review group" example without `ai_risk_is`. Use it only for prototypes and personal folders, and ask in #f-pr-review-relaxation first.

```yaml
version: 2
required_approvals:
  - reason: typescript-reviews authors need no second human here when the AI reviewer approves, at any risk level
    applies_when:
      authors:
        any_of:
          - team: typescript-reviews
      ai_reviewer_approved: true
    approvers:
      any-human: false
```
