---
name: agentic-testing-build-ios
description: >
  Builds one iOS app's Prerelease (Retailer or Brand) at a pinned pull request
  head SHA for the iOS agentic testing pipeline and uploads its .app.zip for
  later stages. Use when the agentic testing pipeline runs its Build stage.
metadata:
  id: 58e4bb08-25de-43c3-b96a-339ba15acfee
  version: 9
  product_area: AI_TOOLS
user-invocable: false
---

# Agentic Testing Build

Read the Gate and Return sections before you build. They define this stage's
gate and return contract.
Read `<workspace_root>/shared-eng/agentic-testing/references/handoff.md`
for prefixes, uploads, and Linux checkout. `handoff.py` below means
`<workspace_root>/shared-eng/agentic-testing/scripts/handoff.py`.

This skill lives in `shared-eng`, but the build runs from the iOS checkout.
Work from `<workspace_root>/ios`: the checkout below, `hydrate`, and the
`.agents/skills/namespace-macos-devbox/` paths are all relative to it.

## Apps

`<app>` below is the supplied `app`. Each app's values:

| `app`      | Variant               | Bundle id (`app_id`)         |
| ---------- | --------------------- | ---------------------------- |
| `retailer` | `Retailer_Prerelease` | `com.indigofair.prerelease`  |
| `brand`    | `Brand_Prerelease`    | `com.faire.brand.prerelease` |

## Gate

Require `run_id`, `run_context_uri`, and a `retailer` or `brand` app. Follow
handoff.md's Checkout in the iOS repository and read `resources_prefix` from
`run.json`. Any failure blocks before leasing a Mac. Copy this skill's
packaging script to `/tmp`, so the box runs this version:

```bash
cp "<workspace_root>/shared-eng/agentic-testing/skills/agentic-testing-build-ios/scripts/sim-build-prerelease.sh" \
  /tmp/sim-build-prerelease.sh
```

## Build

Build exactly one Prerelease simulator zip, for the supplied `app`, at the
pinned `source_sha`. The agent loop stays on Linux. Follow
`namespace-macos-devbox`: `ensure`, `create`, `hydrate` (copies this Linux
HEAD), then upload and exec the `/tmp/sim-build-prerelease.sh` copy from Gate
on the box with `<app>` as its only argument. Do not boot a simulator or
install the app. Do not move the agent onto `runner: macos`.
Never run `aws` or `handoff.py` on the Mac: its egress proxy breaks SigV4.
Move files with `devbox upload` / `devbox download` and run `handoff.py` on
Linux. It installs the AWS CLI when `aws` is missing; do not install it
yourself.

```bash
.agents/skills/namespace-macos-devbox/scripts/macos-devbox.sh ensure
.agents/skills/namespace-macos-devbox/scripts/macos-devbox.sh create   # record name
.agents/skills/namespace-macos-devbox/scripts/macos-devbox.sh hydrate <name>
(
  eval "$(.agents/skills/namespace-macos-devbox/scripts/macos-devbox.sh env)"
  devbox upload <name> \
    /tmp/sim-build-prerelease.sh \
    /tmp/sim-build-prerelease.sh
)
.agents/skills/namespace-macos-devbox/scripts/macos-devbox.sh exec <name> -- \
  bash /tmp/sim-build-prerelease.sh <app>
```

That exec is one blocking command. Wait until it exits. Bazel often prints
nothing during the last local link and archive steps; a stuck percentage
such as `7200/7283` is not a failure. Do not download, expire, or return
`blocked` while the exec is still running.

After it exits 0, download `/tmp/agentic-testing/<app>.app.zip` onto Linux
only when that file exists and is non-empty. A missing or 0-byte zip is
`blocked`. Do not upload a missing or empty zip. Then expire the box on every
path (success, failure, cancel, SIGTERM, timeout). If the coordinator
stops this child, expire then. Do not invent a wait deadline from a quiet
Bazel percentage. If create, hydrate, or the build script fails, expire the
box and return `status: "blocked"`.

On Linux, `handoff.py check`, then upload the zip to
`<resources_prefix>/build/<app>.app.zip` as handoff.md says:

```bash
H="<workspace_root>/shared-eng/agentic-testing/scripts/handoff.py"
python3 "$H" check
python3 "$H" upload "<resources_prefix>" build/<app>.app.zip <local zip>
```

Return the printed `s3://` URI as `artifact_url`, with its `sha256` and
`size_bytes`. Never post externally. A failed AWS identity or upload is `blocked`.

Return the app's Variant as `variant` and its Bundle id as `app_id`, from
Apps. `fastbuild` only. No `--apple_platform_type` / `--cpu=ios_sim_arm64`.

## Return

Return one JSON object with `stage: "build"`, `status`, `sha`, `app`, `variant`,
`app_id`, `artifact_url`, `sha256`, `size_bytes`, `command`, and
`blocked_reason`. A passed result requires an `s3://` `artifact_url` with the
uploaded file's `sha256` and `size_bytes`.
