# Interacting with GitHub

The agent makes every GitHub call in agentic testing, with `gh` or with the
GitHub MCP tools. The scripts make none: they check and write what the agent
passes them.

## Which one

Setup chooses once: `gh` when `gh auth status` passes, otherwise the GitHub MCP.
Setup passes the choice to `setup_run.py init` as
`--github-access "$GITHUB_ACCESS"`, and every later step reads `github_access`
from `run.json`. With the GitHub MCP, use the tools its server offers, as their
descriptions say, and read every page of a list. `<repository>` and `<PR>` below
are the trigger's, and `run.json`'s after Setup.

## Read a pull request

Save the PR to `$RUN_DIR/pull.json` before Setup's init and again before the
PR context command (Research runs it), in the shell that runs them;
`eval "$(python3 "<workspace_root>/shared-eng/agentic-testing/scripts/setup_run.py" env)"`
exports `RUN_DIR`; `mkdir -p "$RUN_DIR"` first. Its head SHA is `head.sha`.

- `gh`: `GH_PAGER=cat gh api "repos/<repository>/pulls/<PR>" > "$RUN_DIR/pull.json"`
- MCP: read the pull request and save the result.

`pull.json` holds the pull request under GitHub's REST field names, not a tool's
wrapper: `number`, `head.ref` and `head.sha`; the PR context command also reads
`html_url`, `title`, `body`, `user.login` and `base.ref`, and the iOS one
`state`, `merged`, `changed_files` and `merge_commit_sha`. When the result lacks
data a step needs, get the real value from
another GitHub call, the trigger, or the repository; never invent it.

## Read a branch head

Use the pinned SHA, or else the head of the branch (`main` when the trigger
names none), as `--source-sha`. Stop when the exact branch or the pinned commit
does not exist.

- `gh`: `GH_PAGER=cat gh api "repos/<repository>/branches/<branch, / as %2F>" --jq .commit.sha`;
  for a pinned SHA, `gh api "repos/<repository>/commits/<SHA>" --jq .sha` must print it.
- MCP: resolve the head SHA of the branch with exactly that name; for a pinned
  SHA, read that commit.

## Read a PR diff

- `gh`: `gh pr diff <PR>`, or `gh pr diff <PR> --name-only` for file names.
- MCP: read the pull request's diff or its changed files.

## Post a PR comment

A comment ends with the code-forge attribution footer after a blank line; add
it when the body does not have it yet. Record each comment you post in the
coordination file.

When the comment's first line is a run marker, look for that line in the PR's
comments first and post only when no comment has it, so a retry never posts
twice. When such a post fails or its result is unclear, look again before you
post again.

- `gh`: read with `GH_PAGER=cat gh api "repos/<repository>/issues/<PR>/comments" --paginate`,
  and post with `jq -n --rawfile body <body file> '{body: $body}' | GH_PAGER=cat gh api "repos/<repository>/issues/<PR>/comments" --method POST --input -`.
- MCP: read all of the PR's comments, look for the marker, then add the comment.
