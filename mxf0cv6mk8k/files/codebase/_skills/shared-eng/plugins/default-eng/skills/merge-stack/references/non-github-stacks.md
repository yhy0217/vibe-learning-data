# Stacks that aren't GitHub stacks

Samurai still sends Graphite stacks and plain chains of PRs (each based on the
branch below it) to the `merge-stack` skill with
`Use the merge-stack skill to merge <PR URL>`. Merging one of those PRs lands
only that PR, so land the requested PR, then move the PRs above it onto trunk.

1. Before landing anything, record the stack while every branch still exists.
   Note the requested PR's base and head commit with
   `gh pr view <pr-number> --json baseRefName,headRefName,headRefOid`. If the
   base is not trunk, the PR is a middle layer and merging it would land it on
   the branch below, not trunk. Stop and ask the user to land the PRs below it
   first. Otherwise find the PRs
   above it, bottom to top, by following base branches with
   `gh pr list --base <branch> --json number,headRefName,headRefOid`, starting
   from the requested PR's branch and repeating until nothing comes back.
   Keep every PR's number, branch and `headRefOid`; these old tips are the cut
   points and push leases below.
2. Land the requested PR. In a Trunk repo, submit it as described in
   [trunk-merge-queue.md](trunk-merge-queue.md) and wait for `MERGED`.
   Elsewhere, run `gh pr merge <pr-number>` with the repo's default method.
   Stop if it doesn't merge. Once it has merged, go on to step 3.
3. Rebase each PR above onto the one below it, starting with trunk. Recreate
   the local branch from the remote first, so a stale local copy can't drop
   newer commits, and lease the push on the tip you recorded:

   ```bash
   git fetch origin <trunk> <next-branch>
   git checkout -B <next-branch> origin/<next-branch>
   git rebase --onto origin/<trunk> <recorded-tip-of-merged-pr>
   git push --force-with-lease=<next-branch>:<recorded-tip-of-next-branch> origin <next-branch>
   gh pr edit <next-pr-number> --base <trunk>
   ```

   For each PR above that, use the branch you just rebased as the new base and
   the recorded tip of that branch as the cut point. If a push is rejected,
   someone pushed after you recorded the stack; stop and tell the user.

4. Check each PR with `gh pr diff <pr-number>`. It should show only that PR's
   own commits. Stop and show the user any conflict that needs a product
   decision. Follow "Rebasing and approvals" in SKILL.md for dismissed
   approvals.
