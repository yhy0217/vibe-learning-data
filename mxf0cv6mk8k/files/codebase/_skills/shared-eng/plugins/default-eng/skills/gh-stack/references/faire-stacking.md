# Faire stack design

Read this alongside `references/stack-design.md` before running `gh stack init` or splitting multi-part work into stacked pull requests.

## Separate cross-module moves from substantive edits

When moving or renaming files across modules, packages, or directories while also substantially trimming, splitting, or rewriting them, put the move in its own stack layer separate from the substantive edits:

- Keep the move layer limited to `git mv` plus the mechanical updates needed for the codebase to build and pass checks at the new path (package or module declarations, import paths, visibility modifiers, and build target wiring).
- Put substantive logic changes, dead-code trimming, or API rewrites in a separate layer below or above the move, choosing whichever order keeps each layer building and passing tests on its own.
- Keeping the move layer close to 100% file similarity lets Git and GitHub preserve rename detection and `git log --follow` history instead of rendering deleted old files alongside brand-new files in review diffs.

## Separate dead build and baseline cleanups from behavioral changes

Keep pure dead-dependency, build-target, and lint or ban baseline removals in their own pull request or stack layer separate from code changes that can affect runtime behavior:

- Reviewers can verify mechanical build and baseline drops quickly without searching through behavioral diffs in the same layer.
- Shared baseline lists are common merge-queue conflict hotspots, so isolating baseline drops avoids rebasing behavioral changes just to resolve list conflicts.
