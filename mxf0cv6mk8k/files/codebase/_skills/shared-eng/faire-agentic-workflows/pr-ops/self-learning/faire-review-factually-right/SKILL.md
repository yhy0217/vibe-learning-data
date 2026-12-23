---
name: faire-review-factually-right
description: "Self-learning question for one Faire Review comment: is each claim in the comment true at the commit that it reviewed? Read only by Fab's Self-Learning Question Agent, by path."
metadata:
  product_area: AI_TOOLS
  id: eacb1067-cccf-46ad-a4da-8d6cc91df328
  version: 1
---

# Is the comment factually right?

## Answers

- `right`: every material claim in the comment is true at the reviewed commit.
- `wrong`: at least one material claim is false.
- `unverifiable`: the evidence cannot settle a material claim. Say which claim, and what is missing.

## How to answer

1. Split the comment into its claims: what the code does, where it is called from, how it is configured, and what would fail. Check a claim that the comment states as a condition, such as "on a mobile project, this would time out", as a condition. Whether the condition occurs is the next question's job.
2. Check each claim at the reviewed commit (the finding's `SHA`) in the reviewed repository's checkout, never in the working tree, with the commands of your procedure's step 3: fetch it with `git -C "$WARP_WORKSPACE_ROOT/<repository>" fetch --depth 1 origin <sha>`, read files with `git -C "$WARP_WORKSPACE_ROOT/<repository>" show <sha>:<path>`, and search with `git -C "$WARP_WORKSPACE_ROOT/<repository>" grep -n <symbol> <sha>`. To find callers or configuration, search for the symbol alone: no cap, and no other patterns in the same search.
3. In `evidence`, list each claim as `true`, `false` or `unverifiable`, with a SHA-pinned link.

## Example

On frontend PR 101372, a `review-logic-correctness` comment said that a test helper could not find a modal on mobile, because the modal's test id was only on its desktop content. Every claim was true at the reviewed commit, the conditional one included: `right`.
