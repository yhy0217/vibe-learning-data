---
name: agentic-testing-build-android
description: Builds one Android app APK at a pinned pull request head SHA for the agentic testing pipeline and uploads it for the later stages. Use when the agentic testing pipeline runs its Build stage.
metadata:
  id: b25d6e77-f1ac-4bf1-a2a6-f9da895763f8
  version: 7
  product_area: AI_TOOLS
user-invocable: false
---

# Agentic Testing Build

Read the Gate and Return sections before you build. They define this stage's
gate and return contract.

This skill lives in `shared-eng`, but the build runs in the Android checkout.
Work from `<workspace_root>/android`: the Gradle build, the checkout below,
and the repo paths this skill names are all relative to it.
`maestro-e2e-install-app-android` is the Android repo's skill, at
`<workspace_root>/android/.agents/skills/maestro-e2e-install-app-android/SKILL.md`.

## Gate

Require `run_id`, `run_context_uri`, and a `retailer` or `brand` app. Follow
handoff.md's Checkout in the Android repository and read `resources_prefix`
from `run.json`. Any failure blocks before building.

## Build

Build exactly one supplied app for the run's pinned `source_sha`. Follow
`maestro-e2e-install-app-android` with `required_fresh`, but stop after building
the `prereleaseDebug` APK. Do not boot a device or install the app. If the
skill's AWS check fails, return `status: "blocked"`; never ask the user.

Upload the APK to `<resources_prefix>/build/<app>.apk` as
`<workspace_root>/shared-eng/agentic-testing/references/handoff.md` says. Return the printed `s3://`
URI as `artifact_url`, with its `sha256` and `size_bytes`, and the result
defined in Return. Never post externally.

## Return

Return one JSON object with `stage: "build"`, `status`, `sha`, `app`, `variant`,
`app_id`, `artifact_url`, `sha256`, `size_bytes`, `command`, and
`blocked_reason`. A passed result requires an `s3://` `artifact_url` with the
uploaded file's `sha256` and `size_bytes`. A failed AWS identity or upload
returns `status: "blocked"`.
