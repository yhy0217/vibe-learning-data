# Cursor Cloud agents

Read this before building or restacking from a Cursor Cloud Agent VM. Checked on a Cloud Agent VM
with `gh` 2.103.0 and `gh-stack` `v0.3.0`.

The token can push branches and read PRs, but has no `pull_requests: write`. Anything that creates a
PR or edits a stack on GitHub gets a 403. Everything else is `git` plus reads, so it works.

| Command                                            | On a Cloud Agent VM                                               |
| -------------------------------------------------- | ----------------------------------------------------------------- |
| `init`, `add`, `checkout`, `view`, `up`/`down`/... | Works. `checkout` imports an existing stack.                      |
| `rebase` (every flag), `push`, `sync`              | Works. `rebase` is local; `push` it by hand. `sync` opens no PRs. |
| `link`                                             | Works if every branch has a PR. Exits 4 otherwise.                |
| `unstack --local`, `alias`                         | Works.                                                            |
| `unstack` (remote)                                 | 403, exits 4. Use `--local`.                                      |
| `submit --auto`                                    | Pushes, then 403s on each new PR. Still exits **0**.              |
| `switch`, `modify`                                 | Need a terminal.                                                  |
| `merge`                                            | Not tested. Only run it if the user asks.                         |

`submit` exits 0 even though no PR was created, unlike the exit 4 in the `SKILL.md` table:

```text
⚠ failed to create PR for <branch>: creating PR: GraphQL: Resource not accessible by integration (createPullRequest)
```

Use `gh stack push` instead, and check `gh stack view --json` for a `pr` object on every branch.
Do not fall back to `gh pr create` or the GitHub API.

## Workflow

1. Build the stack locally, always passing a branch name. `gh stack add -Am` without one
   auto-generates a name that the run's branch naming rules will not accept.

   ```bash
   gh stack init <bottom-branch>
   git add ... && git commit -m "..."
   gh stack add <top-branch>
   git add ... && git commit -m "..."
   gh stack push
   ```

2. Open the PRs bottom to top with `ManagePullRequest`, as drafts. The bottom PR uses the trunk as
   `base_branch`. Each layer above uses the branch below as `base_branch` and the PR number below as
   `stack_on`.

3. Confirm with `gh stack view --json`. No local re-init is needed.

## Restacking

GitHub does not rebase a child PR when its parent moves. After changing a lower layer or when trunk
moves, run `gh stack sync`, or `gh stack rebase` then `gh stack push`. Exit 3 is a rebase conflict;
see `SKILL.md`.

`rebase` and `sync` exit 2 with "not part of a stack" when the branch was checked out with plain
`git checkout` or `git switch`. Run `gh stack checkout <pr-number>` once, then retry.

## Environment notes

- Run `gh stack` from inside the repo being stacked. Each repo has one remote, `origin`, so
  `--remote` and `remote.pushDefault` are not needed.
- The `origin` URL embeds an access token. Do not print `git remote -v`.
- Run `gh extension list` and `gh stack <command> --help` before relying on a newer flag.
