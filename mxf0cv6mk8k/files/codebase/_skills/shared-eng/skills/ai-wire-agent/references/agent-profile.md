# Agent Profile Notes (Supplementary to ai-create-agent)

**Use `ai-create-agent` for the full field-by-field reference** — its
template, DAG features (`depends_on`, `when`, loops, `on_error`),
templating, model/permission-mode tables, candidacy checklist, and review
checklist are more complete than anything below. This file only adds the
things that skill doesn't cover, grounded in the live reference
implementation at
`faire-agentic-workflows/it-support/it_service_desk_quality_analysis.yaml`
and its real trigger.

One thing _not_ to carry over from that reference file: its
`system_prompt`/operation `prompt` text is written in a deliberately broken
"caveman voice" (an intentional choice by its author, not a house style).
Copy the YAML _structure_, not that voice — write prompts in plain,
professional language.

## Scale caution to how reversible the write action actually is

`ai-create-agent` covers implementing `dry_run` as a flag; it doesn't cover
how much scrutiny to apply based on what the write action actually does.
The reference agent posts a comment — cheap to undo, low stakes if the
model's judgment call is slightly wrong. Not every agent's write action is
that forgiving: closing an issue/PR, deleting something, merging a PR, or
removing a label are all meaningfully harder to walk back than a comment,
and deserve more scrutiny before you trust the model to decide on its own.

A useful pattern when the write action is significant: don't let the LLM
decide _whether_ to act — have a deterministic, already-trusted signal (an
existing threshold, a rule, another system's verdict) make that call, and
give the model only the narrower job of deciding _what to say_ or _how_ to
act once already told to. This is a real design choice to make
deliberately, not an edge case to handle later.

## Writing to GitHub instead of Jira

`ai-create-agent`'s MCP server list mentions `github-remote` for reads
(`search_github_code`, `fetch_github_pull_request`) but has no write
example. The GitHub equivalent of `jira:comment_on_jira_issue` is
`github-remote:submit_pull_request_review` — shaped differently enough
(nested, more options) that it's worth showing explicitly rather than
assuming it mirrors Jira's call:

```yaml
enabled_mcps:
  - github-remote:submit_pull_request_review
# in the prompt:
#   Call `submit_pull_request_review` with:
#     pull_number: {{ pull_number }}
#     repo: "backend"
#     review:
#       reviewSource: "migration-rollback-reviewer"
#       comment: "<your finding>"
#       comment_id: "some-stable-key"   # updates the same comment on rerun,
#                                       # instead of posting a duplicate
#       # omit `outcome` entirely for a plain, non-blocking comment —
#       # only set it to APPROVED / CHANGES_REQUESTED for an agent that's
#       # deliberately acting as a first-class reviewer (see
#       # references/event-triggers.md's note on the deprecated review
#       # pipeline before building one of those)
```

`comment_id` is GitHub's equivalent of a dedup key for the comment itself —
set it to something stable so a second run updates the existing comment
instead of piling up duplicates. Leaving `outcome` unset is what keeps an
agent from ever blocking or approving a PR.

## `operations:` is a dict, not a list — even if you see otherwise

`ai-create-agent`'s own template already shows the correct dict-keyed form
(`operations: { operation_id: {...} }`). Worth restating because a
list-style variant (`operations: [{...}, {...}]`) does exist in at least
one non-production/demo file elsewhere in the org — that's not an
alternative valid format, use the dict form every real production agent
(including the reference implementation here) actually uses.

## Large payloads: extract before you reason over them

For large payloads that risk overflowing context — a big Jira ticket, a
large PR diff, a long session transcript — have the prompt run a Python
one-liner that extracts plain text from the saved JSON rather than reading
the raw file multiple times. See the reference implementation's
`assess_and_report` operation prompt for the exact extraction pattern; the
technique applies to any large fetched payload, not just Jira tickets.
