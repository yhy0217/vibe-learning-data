---
name: fsr-configuration
description: "Write and edit FSR v2 .fsr.yml config files: required approvals, AI-approval exceptions, locked approvals, merge blocks and waivers. Use when adding or changing a .fsr.yml file or setting review requirements for a directory."
metadata:
  product_area: AI_TOOLS
  default_install: true
  id: 253a9639-7a0d-4c97-8bc8-bcf3e9e897ee
  version: 6
---

# Configuring FSR v2

FSR rules live in `.fsr.yml` files. Read the file you are changing first; follow its naming and style.

## Where a rule goes

- Put the rule in the deepest folder that holds every file it covers. A rule for one folder lives in that folder and needs no `files` condition.
- Create `.fsr.yml` files as far down the tree as the rule allows, next to the code they apply to. Repeating a team's key and members in several nested files is fine: it keeps each file readable on its own and keeps a change to one area from touching another.
- Move a rule up only when the folders share a sensible common ancestor that is close to them. Don't hoist a rule to a distant ancestor, such as a package or repo root, just to avoid repeating it; far from the code, the rule is hard to find and easy to apply to files nobody meant it for.
- Paths are regexes matched against the whole path, relative to the folder of the `.fsr.yml`. No leading `/` or `./`. `src/` matches nothing; `src/.*` matches everything under `src`. Exclude paths with a `not:` entry in the `paths` list.
- Every file starts with `version: 2`. Every entry should have a `reason` saying what it does.

## Blocks of the file

Read the reference for the block you are changing.

| Block                | What it holds                                               | Reference                          |
| -------------------- | ----------------------------------------------------------- | ---------------------------------- |
| `required_approvals` | Who must approve, including opt-outs, relaxations and locks | `references/required-approvals.md` |
| `optional_reviews`   | Reviews that never block                                    | `references/optional-reviews.md`   |
| `required_checks`    | Checks that must pass                                       | `references/required-checks.md`    |
| `merge_blocks`       | Named blocks, each with a `message`                         | `references/merge-blocks.md`       |
| `waivers`            | PR-wide exceptions and rubber stamps                        | `references/waivers.md`            |

## Members

A key's `members` list takes `"@handle"`, `github-team:<slug>` and `oncall:<schedule>`. Write the `@` on every GitHub username, including `auto_assign.exclude` and `authors`. In `authors`, `agent`, `bot` and `team: <slug>` are also valid.

Define members inline when you create a requirement. If the same long list repeats across files, use a `github-team:` instead of moving the rule up the tree. Once a key is defined for a file, its members are fixed: later entries and nested files can change its settings or waive it, not its members. Name the key after the team and use the same key everywhere.

Settings on a key: `slack_channel`, `slack_reminders`, `author_counts_as_approver`, `auto_assign` (`exclude`, `whole_team`), `overridable`.

## Conditions

`applies_when` limits an entry; its fields are ANDed. Fields: `files` (`paths`, `change_types`, `min_lines_changed`, which counts across the whole PR), `authors.any_of`, `labels` (`all_of` or `any_of`), `checks`, `affected_projects`, `ai_reviewer_approved: true`, `ai_risk_is`, and `not`.

`not` holds a condition and is met when that condition is not. This means "not both": the AI hasn't approved, or the risk isn't low.

```yaml
not:
  ai_reviewer_approved: true
  ai_risk_is: low
```

## Which waiver level fits?

When someone wants fewer human approvals for an area or a kind of PR, read `references/waiver-levels.md`. Its flowchart picks the level and names the example to copy from the block references above.

## Validate

Check the files you changed, and fix every error before pushing:

```bash
faire fsr validate path/to/.fsr.yml
```
