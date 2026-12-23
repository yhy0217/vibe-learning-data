# Retrieval hints

Shared across platforms; the platform's **Code search guide** adds hints for its own code.

**These are search prompts, not verdicts.** A match tells you what to go verify. It never settles a
classification, and a PR matching three hints is not more non-testable than one matching a single
hint.

## Hints for gate 1 — what to search for

- New setting, route, component, proto field, or loaded-state UI → see the guide's hints.
- Deletion-only PR → search for the removed type names; rule out same-named types elsewhere.
- A shared component with several entry points → determine which variant the change hits.
- `[1/11]`, `[3/4]` in the title → **a search hint only.** It tells you to run the grep. It is never
  itself a reason, and must not appear in the `reason` field.

## Hints for gate 2 — what to look at

- Analytics or logging call added (PETE, PostHog, Datadog, Embrace, OpenTelemetry, a logger) → does
  anything else in the diff render?
- Only accessibility text changed (alt text, accessibility labels) → no visual delta.
- Dimension, spacing, or ratio change → compute it at real device widths before assuming it is
  visible; a 5:2 ratio at 411dp reproduces a 160dp fixed height. We cannot assume which devices QA
  has, and "looks about the same" is not a result.
- Type or constant swapped for another → resolve both values; `SlateSpacing.GROUP_SMALL` and
  `SlateDimens.D2.dp` are the same number.
- A sealed type or enum with one case, matched by a one-branch `when` or `switch` → rendered output
  unchanged.
- New optional parameter → does its default reproduce the existing internal default?
- Typed-variant → generic-payload move → diff the strings, imagery, and navigation target across the
  move. Do not assume a refactor label covers every file in it.
- Debug menus, settings-override screens, design-system sample apps → not a product screen; needs
  a product screen to also change. An admin screen is a product screen: admin is an audience, and
  the run signs in with the shared admin account.
- Verification would need device logs, a dashboard, network traffic, or DB rows → gate 2 fails,
  unless a flow a person sees runs through the changed code: then check that flow on kept behavior.
- Test-only or tooling files (unit tests, screenshot or snapshot scaffolding, CI, build files, lint,
  skills, docs, `.buildkite/` mapping scripts) → nothing renders.
- A refactor touched many call sites → a sweep of every surface is not this change. When the refactor
  changes what runs, check the changed code's own flow on kept behavior; when it changes nothing
  that runs (values resolve the same), gate 2 fails.
- Nothing on screen is meant to change → that alone never fails gate 2. Ask what flow runs through
  the changed code and what a person sees it do; that is the kept behavior to check.
