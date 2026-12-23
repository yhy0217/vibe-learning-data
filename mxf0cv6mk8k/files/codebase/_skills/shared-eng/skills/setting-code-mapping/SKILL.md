---
name: setting-code-mapping
description: >
  Trace a Faire frontend or backend setting/FSL value from definition to
  consumer to determine whether its enabled/disabled behavior explains an
  observed E2E failure. Use from `e2e-culprit-finder-code-context` and
  `e2e-culprit-finder-evidence-scoring` whenever a changed setting is a candidate for the
  observed failure mechanism.
metadata:
  product_area: e2e_infrastructure
  id: bb7a3cd8-b1bd-4fa7-8a6c-9dca29f98d09
  version: 8
---

# Setting Code Mapping

Trace a changed setting from its definition through to the code it controls so
a culprit-finder delegate can state whether the setting's enabled/disabled
behavior actually explains the observed failure, rather than relying on
route/name/timing correlation alone.

## Steps

1. **Find definitions/config**: locate the setting's declaration (Kotlin
   `SettingConfigurationModule`, FSL config, or the frontend flag/config
   equivalent) and the specific environment value (staging, production, etc.)
   that changed. Use `settings-environment-map` to confirm that segment is
   the one e2e/sandbox actually reads. A production-only percentage ramp is
   not observed by main E2E or sandbox (they use staging/prerelease); if an
   earlier in-window commit already set the staging/prerelease default,
   that earlier commit is the candidate, not the production-only change.
2. **Find consumers**: search for
   production code that reads or is generated from the setting, in both
   the frontend and backend repos when both are reachable. Do not stop at
   the first hit; a setting frequently has more than one consumer.
3. **Trace beyond wrappers**: settings are often read through a settings
   client, generated config object, or feature-flag SDK wrapper before
   reaching the real behavior branch. Follow the value through each layer of
   indirection to the concrete `if`/`when` branch, template, or SDUI response
   shape it controls, rather than stopping at the wrapper call site.
4. **Compare enabled vs disabled behavior**: describe concretely what the
   traced code path does when the setting evaluates to its old value versus
   its new value, and whether that difference can plausibly produce the
   observed failure (missing element, wrong route, wrong response shape,
   etc.).
5. **Confirm the setting is still read on current main** before calling a
   settings flip revert-eligible. If a later commit in the suspect range
   deletes the flag or the code that reads it, that later commit is the
   revert target: reverting the earlier flip changes nothing once nothing
   consults the setting. Record the result as `still_read_on_main`.
6. Record the traced path(s) as `setting_behavior_paths` for
   `e2e-culprit-finder-code-context`'s `code-map.json` output, and
   report the traced enabled/disabled behavior back to the caller for
   confidence scoring.

## The triggering-repo diff is the culprit evidence; the other repo just checks it

A same-repo (triggering-repo) settings/FSL diff is itself the culprit
evidence — under `e2e-culprit-finder-evidence-scoring`'s settings-flag rule, it does not need
a confirmed downstream mechanism to be revert-eligible. Searching the other
repo is a hypothesis check (does the consumer's behavior confirm or contradict
the story), not a precondition for the revert decision.

Use each resolved local path when it contains the required ref; otherwise read
the consumer at that ref with `gh api`. Record unavailable evidence as
unchecked, and reserve contradicted for code that disproves the proposed
mechanism.

## When a consumer genuinely can't be found

If a full search of both resolved repo paths still turns up no consumer that
explains the mechanism, say so explicitly and report the strongest available
circumstantial signal (shared session/response path, timing, domain match)
instead of inventing a mechanism.

An inconclusive trace after a real search is a statement about the setting's
consumer being harder to localize, not evidence against the culprit. Per
`e2e-culprit-finder-evidence-scoring`'s settings-flag rule, a same-repo (triggering-repo)
setting-flip that cross-test-correlates across multiple scorable tests stays
revert-eligible on that basis alone; do not let an unlocalized consumer path
downgrade it to follow-up.

## Output

Return `setting_behavior_paths` entries of `{ setting, old_value, new_value,
consumer_path, enabled_behavior, disabled_behavior, traced: true|false,
still_read_on_main: true|false|unknown }` for
the caller to fold into `e2e-culprit-finder-code-context` output and ranked evidence.
