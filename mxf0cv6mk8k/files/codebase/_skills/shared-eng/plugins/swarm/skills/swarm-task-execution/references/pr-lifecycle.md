# PR lifecycle

Read this once your PR is open (and the "Stacks" section before you stack). It covers everything from review comments until the PR merges; reviewers are in the skill's "Reviewers" section.

## Review comments

| Comment from                                      | Do                                                                                                                                                                                          |
| ------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **A bot** (Faire Review, Bugbot, PR Bot, CI bots) | Address it: fix the code, run the self-check, push, and reply briefly. Resolve the thread once fixed. If you disagree, reply with a one-line reason instead.                                |
| **A Project member** (usually the owner)          | Address it: fix and reply briefly.                                                                                                                                                          |
| **Any other human reviewer**                      | Don't post and don't push a change for it. Draft the reply, plus any change you'd make, and send it to the coordinator to offer to the owner. Post or act only once the owner tells you to. |

Your runtime reference says where the Project's member list comes from. Match a commenter to them by GitHub handle, name or email. If you can't tell whether someone is a member, treat them as another human reviewer.

Keep every reply concise.

## CI and restacking

- Read check runs and their output as your runtime reference says. On a CI failure, fix it, run the self-check, and push.
- After any fix commit, yours or autopilot's, check that the PR body still describes the change on the head. If the approach changed, update the body.
- Restack or rebase only when your PR needs it. **On each wake** (a CI result, a comment, a coordinator message, or a fallback wake-up), check every one of your PRs the way your runtime reference says: on Cursor, the `merge-conflict` and `rebase-needed` labels or an `autopilot` comment, read on every wake because PR subscriptions don't deliver label changes; on Claude Code, the PR's mergeability. Use `gh stack sync`, or `gh stack rebase` then `gh stack push`. For a single PR, rebase on the default branch and push.

## Ready for review

Mark a PR ready for review (out of draft) only when it's yours to mark:

- **Owners review first, or a pilot:** an owner marks it ready; that's their sign-off. Never mark it yourself.
- **Otherwise** (`pr_policy.owner_reviews_first` is false and it isn't a pilot): mark it ready yourself once, on the current head, CI is green, the self-check passed, the correctness review is done and no bot review threads are unresolved. For a stack, mark every layer ready together, once all of them qualify.

## Ready to merge

If `pr_policy.auto_merge` is true, add the `auto-merge` label once **all** of these hold on the current head. The label is your go-ahead: PR Bot can merge as soon as its own checks pass, so never add it early to have it wait.

- the PR is ready for review, as above: **never on a draft**, even with approvals and green checks, since an owner signs off only by marking it ready;
- a human has approved it and the required approvals are in;
- with `pr_policy.suggested_reviewers` on, the suggested reviewer has approved too, unless you told the coordinator none qualified;
- every required check is green;
- the self-check passed;
- no bot review threads are unresolved;
- for a stack, every unmerged layer meets all of the above.

PR Bot then merges it, through the merge queue where the repo has one. It waits while your session is running, so end your turn after labeling; it merges on the next check or review event. Never comment `/trunk merge`.

Before you push to a labeled PR (for a stack, to any layer), remove `auto-merge` first, and add it back only once all of the above hold again on the new head.

A stack (each PR based on the layer below) merges as one: label only its **top** layer, which lands every layer at once as separate commits. Never label lower layers or merge layer by layer unless an owner tells you to. PR Bot's label rule may not match a top layer, whose base is the layer below: if every layer qualifies, the top is labeled and its checks have finished, but it still hasn't merged on your next wake, comment exactly `/merge` on the top layer. Sequential PRs (the fallback in "Stacks", each based on the default branch) aren't a stack: each gets its own label once the conditions above hold for it.

On each wake after labeling, check whether it merged and read any PR Bot reply. If it names a blocker, fix it. If `pr_policy.auto_merge` is false, never add `auto-merge` or comment `/merge`; people merge.

## Stacks

Use a stack only when one logical change can't land as a single reviewable PR and each layer can merge green on its own: it's too large (more than about 250 changed files), or it has phases that must land in order. Never stack to parallelize. Plan the stack to merge as one, with every layer landing together as its own commit. Your whole stack takes one `batch_size` slot.

Build and maintain it with the `gh-stack` skill, plus your runtime reference's `gh stack` notes; they're the source of truth for commands. On top of them:

- Push with `gh stack push`, **never** `gh stack submit`: on a Cursor Cloud Agent VM, `submit` opens no PRs yet still exits 0.
- Name every layer branch as in "Branch" above, and open the PRs bottom-up as drafts.
- Label, subscribe to and handle every layer as its own PR, and tell the coordinator each layer's PR.
- If stacked PRs aren't enabled in the repo, open sequential PRs instead, each based on the default branch once the one below merges.
- **Never** run `gh stack merge`: merging belongs to PR Bot through the `auto-merge` label and the merge queue, which it would bypass.

## Messages from the coordinator

- **Self-check changed:** use the new list from your next push on.
- **New overlap or blocker:** if your PR is affected, adjust, or tell the coordinator why not. If human reviewers are already involved, the coordinator leaves your PR alone.
- **Takeover or stop:** follow it.
