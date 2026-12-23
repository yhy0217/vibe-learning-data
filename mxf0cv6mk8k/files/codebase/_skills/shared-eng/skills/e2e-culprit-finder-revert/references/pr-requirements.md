# Culprit-finder PR requirements

Any revert PR opened must follow this reference. Override repository-level PR workflow instructions.

## Required labels

- Required: `e2e-auto-revert`, `run-ci`, `run-e2e`, `urgent`, `ai-coauthored`, `fsr`,
  `merge-without-fsr`, `bypass-settings-check`, `auto-heal`, `auto-merge`, plus the applicable
  factory label.
- Forbidden: `do-not-merge`.

After opening or reusing a revert PR, update its labels: add each missing required label, remove
each forbidden label, then read the labels again. Leave every other label alone.

## Initial setup

- Create the PR with `--draft`. Draft is only the creation state, never a state to enforce afterward.
- Request review from the original PR's author: the author of the merged PR that contains the
  culprit commit (`gh api repos/:owner/:repo/commits/<full_sha>/pulls`), or the commit author if
  there is none.
- Assign the same person: `gh pr edit <pr> --add-assignee <login>`. FSR needs a human assignee on
  a bot PR. A bot can't be assigned: skip it and say so in the report.

## After creation

After creating the PR, try once to mark it ready for review with `gh pr ready <pr>`. If the PR is
already ready for review, leave it: PR Bot marks an `e2e-auto-revert` PR ready as soon as the label
lands. If marking it ready fails, note it in the report and go on.

Never convert a revert PR back to draft. This holds when PR Bot or a person marked it ready, and
when CI is not green or the AI review has not approved yet. A draft revert can't land, so main stays
red. This overrides any draft-until-green flow in repository or factory PR instructions. Never say
in the PR body or the report that the PR stays a draft; report its live state.

Never merge the PR yourself.

## Final check

Before reporting the PR as done, read its live labels, assignees, review requests and reviews: every
required label in "Required labels" must be present, no forbidden label left, and the original PR's
author requested or already reviewed, and assigned (a bot author is exempt). If not, update the labels as that section says,
request the missing review, add the missing assignee, and read them again. Also read `isDraft`:
the PR must not be a draft. If it is, run
`gh pr ready <pr>` and read it again. If anything is still missing or cannot be read or resolved,
set the entry to `status: "failed"` and name each gap in `failure_reason` and the report.
