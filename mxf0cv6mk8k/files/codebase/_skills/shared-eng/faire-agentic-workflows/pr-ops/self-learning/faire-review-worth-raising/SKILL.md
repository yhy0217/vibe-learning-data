---
name: faire-review-worth-raising
description: "Self-learning question for one Faire Review comment: does the problem it names affect anything real, in the conditions that actually occur, enough to raise it on this PR? Read only by Fab's Self-Learning Question Agent, by path."
metadata:
  product_area: AI_TOOLS
  id: 55745d5c-a78b-4b67-a444-6b2abe006e77
  version: 1
---

# Was the comment worth raising?

## Answers

- `yes`: the problem can happen in a condition that actually occurs, and it matters to this PR.
- `no`: the code never reaches the condition that the problem needs, or the problem does not matter to this PR.
- `unclear`: only a person can decide, for example a product call. Say what they must decide.

## How to answer

1. Read the answer to `faire-review-factually-right`. A `wrong` comment can still be worth raising for the part of it that is true. Answer for that part.
2. Name the conditions that the problem needs: a platform, a viewport, a locale, an environment, a flag state, an input, or a caller.
3. Find whether the code reaches them: every caller of the cited code, from an uncapped search for the symbol alone at the reviewed commit (`git -C "$WARP_WORKSPACE_ROOT/<repository>" grep -n <symbol> <sha>`), and the configuration that selects what runs, such as test projects and tags, flags, and routes. When CI results for the reviewed commit show which configurations ran, check them with the GitHub tool.
4. Check what the PR says. A trade-off or a limit that the PR description already states is not news to its author. A problem that the PR did not introduce matters less on this PR.
5. Read the person's reply or reaction to the comment, when there is one, as evidence of what they knew. It does not decide the answer.

## Example

On frontend PR 101372, the helper's only caller was in a spec tagged `@Desktop`, the mobile Playwright projects skip such specs, and CI ran the test on desktop only: `no`. On frontend PR 101370, the comment was true, and whether the behavior it named is a defect was a product decision: `unclear`.
