# waivers

A PR-wide exception. A waiver applies after every file's entries are merged, so it reaches approvals and checks set in any folder. It can only waive, never require. `applies_when` reads the whole PR, and a `files` condition means every changed path, both paths of a rename, must match.

A waiver has a `name`, an optional `reason`, `applies_when`, and `waives` (`approvals`, `checks`), or `rubber_stamp: true`.

`waives.approvals` takes:

- `all`: every approval, `any-human` included.
- `{all_except: [keys]}`: every approval but the keys listed.
- a list of keys: only those.

`waives.checks` takes `all`. A waiver can't waive an `overridable: false` approval, and no waiver drops the bot-PR assignee rule; only a rubber stamp does.

A rubber stamp (`rubber_stamp: true`) makes the bot own the PR: it approves, so branch protection's review count is met, and the bot-PR assignee rule no longer applies. It waives nothing itself, so pair it with `waives`. It needs `files.paths`, applies only when every changed file matches, and never applies to a PR that changes a `.fsr.yml`. It comes in two forms:

| Form             | Vouched for by                                              | Also requires                                                                     |
| ---------------- | ----------------------------------------------------------- | --------------------------------------------------------------------------------- |
| By author        | `authors.any_of` naming the bot                             | A bot author, no human commits, every commit signed by a qualified automation key |
| Gated on a check | A `checks` entry with `created_by`, and no `authors.any_of` | Nothing about the author or signing; covers human, agent and bot PRs              |

Pick the level that fits:

| The PR kind                                  | Use                             |
| -------------------------------------------- | ------------------------------- |
| Owner and one reviewer still approve         | PR-wide waiver, two humans left |
| Only the owner approves                      | PR-wide waiver, one human left  |
| A named bot wrote it, no human needed        | Rubber stamp by author          |
| A check from a named reporter vouches for it | Rubber stamp gated on a check   |

## Examples

### PR-wide waiver, one human left

A waiver applies to the whole PR after every file is merged, so it reaches approvals set in any folder. `approvals: all` drops every approval, `any-human` included. Only the owner is left: the author, or on a bot or agent PR its human assignees, who must each approve. This one applies when the PR only changes docs and the AI reviewer approved.

```yaml
version: 2
waivers:
  - name: docs-only
    reason: Docs-only PRs need only their owner when the AI reviewer approved
    applies_when:
      files:
        paths:
          - docs/.*
      ai_reviewer_approved: true
    waives:
      approvals: all
```

### PR-wide waiver, two humans left

To keep the second human (the owner and one reviewer), use `approvals: {all_except: [any-human]}`. It drops every approval but `any-human`:

```yaml
version: 2
waivers:
  - name: docs-only-with-reviewer
    reason: Docs-only PRs need only the baseline reviewer when the AI reviewer approved
    applies_when:
      files:
        paths:
          - docs/.*
      ai_reviewer_approved: true
    waives:
      approvals:
        all_except:
          - any-human
```

`all_except` keeps whichever keys it lists. To waive specific approvals, list their keys under `approvals`. To waive checks too, add `checks: all` under `waives`.

### Rubber stamp by author, no human on a bot PR

With `rubber_stamp: true` the bot owns the PR: it approves, so branch protection's review count is met, and the bot-PR assignee rule no longer applies. It waives no approvals on its own, so pair it with `waives: approvals: all`. It applies only when the PR is bot-authored, every changed file matches `files.paths`, no human committed, every commit is signed by a qualified automation key, and no `.fsr.yml` changed. It needs `authors.any_of` and `files.paths`.

```yaml
version: 2
waivers:
  - name: lockfile-bumps
    reason: Renovate lockfile bumps need no human review
    rubber_stamp: true
    applies_when:
      authors:
        any_of:
          - "@renovate[bot]"
      files:
        paths:
          - yarn[.]lock
          - .*/yarn[.]lock
    waives:
      approvals: all
```

### Rubber stamp gated on a check

Leave out `authors.any_of` and put a `checks` entry with `created_by` instead. The stamp then trusts that check, not the author, so it covers human, agent and bot PRs, including ones a human committed to, and skips the author and signing rules. Only a commit status created by that exact handle counts; a result from anyone else, or a check run, is ignored. It still needs `files.paths`, applies only when every changed file matches, and never applies to a PR that changes a `.fsr.yml`.

```yaml
version: 2
waivers:
  - name: verified-generated-files
    reason: Generated files that the codegen verifier passed need no human review
    rubber_stamp: true
    applies_when:
      files:
        paths:
          - generated/.*
      checks:
        codegen-verified:
          created_by: "@codegen-verifier[bot]"
    waives:
      approvals: all
```
