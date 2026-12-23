---
name: faire-settings
description: >-
  Work with Faire Settings (feature flags, experiments, and FSL settings) across
  backend, web, Android, and iOS. Use when creating or changing a Faire feature
  flag, experiment, or FSL setting, cleaning up or removing a concluded flag,
  investigating setting exposure, environment resolution, or experiment
  assignment mismatches, or planning a staged setting rollout, rollback, or
  Datadog rollout notebook.
use_in_faire_review: false
metadata:
  product_area: SETTINGS
  id: c6279f76-cbd2-496a-b539-a2b90c7c2e86
  version: 1
  default_install: true
---

# Faire Settings

This skill owns common cross-platform Faire settings workflows. **Before
answering or editing**, read **only** the matching `references/*.md` file(s)
below for the current task (do not just tell the user to read them), then
consult the owning repo's single local platform skill for platform-only
definitions, commands, and exceptions (see
[platform skills](references/platform-skills.md)).

## Route on demand

| Task                                                                                                                                                                                                                                                                                                                                                                                                   | Load reference                                   |
| ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ | ------------------------------------------------ |
| Create or change a feature flag, experiment, or configuration setting (definition, FSL, identifier, client exposure, or assignment wiring)                                                                                                                                                                                                                                                             | [create](references/create.md)                   |
| Remove or clean up a finished, concluded, or abandoned setting                                                                                                                                                                                                                                                                                                                                         | [cleanup](references/cleanup.md)                 |
| Investigate which environment/FSL value applies, who is exposed, what code path changed, or why experiment assignments diverge from clicks/impressions                                                                                                                                                                                                                                                 | [exposure](references/exposure.md)               |
| Plan a staged rollout, ramp guardrails, rollback plan, or Datadog rollout notebook                                                                                                                                                                                                                                                                                                                     | [rollout](references/rollout.md)                 |
| Setting is serialized to or consumed by iOS or Android clients — **from ANY repo** (check `serializeToClients` / `exposeToPages` first for `RETAILER_ANDROID`, `RETAILER_ANDROID_STARTUP`, `RETAILER_IOS`, `BRAND_ANDROID`, or `BRAND_IOS`, as well as Android/iOS repo edits or `/api/setting/client` consumers). Skip when `serializeToClients` is empty or web/internal-only with no mobile signal. | [settings-mobile](references/settings-mobile.md) |
| Review a settings diff (shared base protocol, generic rollback checks, output contract, and interactive path handoff to `.agents/skills/settings-review-<platform>/SKILL.md`)                                                                                                                                                                                                                          | [review](references/review.md)                   |
| Locate the owning repo's platform-only skill (`faire-settings-backend`, `faire-settings-frontend`, `faire-settings-android`, `faire-settings-ios`) and repo review skill path                                                                                                                                                                                                                          | [platform-skills](references/platform-skills.md) |

## Non-negotiable cross-platform rules

1. **Trigger `settings-mobile.md` by mobile serialization/consumption, not checkout.**
   The fastest check is the setting's `serializeToClients` (or `exposeToPages`):
   load [settings-mobile](references/settings-mobile.md) from any repo
   (including backend-only PRs) whenever `serializeToClients` includes any
   mobile target (`RETAILER_ANDROID`, `RETAILER_ANDROID_STARTUP`,
   `RETAILER_IOS`, `BRAND_ANDROID`, `BRAND_IOS`), when editing mobile readers in
   `Faire/android` or `Faire/ios`, or when removing a client-exposed setting
   whose mobile serialization has not been ruled out. Do **not** load it when
   `serializeToClients` is empty or web/internal-only and there is no mobile
   signal.
2. **One-way handoff to local platform skills.** Consult `faire-settings-backend`,
   `faire-settings-frontend`, `faire-settings-android`, or `faire-settings-ios`
   for local file paths, framework APIs, generator/build/test commands, and repo
   exceptions. Platform skills own local mechanics and do not bounce back here
   for them.
3. **Never apply a live setting change as part of a code change**, and keep
   automated repo review triggers, platform-specific rules, evals, and
   E2E-specific job contracts (`settings-environment-map`,
   `setting-code-mapping`, `experiment-assignment-triage`) owned by their
   callers. [exposure](references/exposure.md) is the canonical reference for
   shared environment precedence, exposure sizing, code tracing, and assignment
   triage; those legacy skills defer to it when available and retain only their
   workflow-specific schemas, examples, and standalone fallbacks.
