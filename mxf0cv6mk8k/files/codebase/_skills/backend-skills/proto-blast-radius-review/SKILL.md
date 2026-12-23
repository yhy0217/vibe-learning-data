---
name: proto-blast-radius-review
description: >
  Review PRs in `Faire/backend` that modify a `.proto` file for CI test blast radius. Proto Bazel
  targets are per-file, so the file a message lives in decides which top-level services' test suites
  CI runs. Use when a PR adds a `message`, `enum`, `rpc`, or `service` to an existing `.proto` file
  that more than one service depends on, and the new declaration is needed by only one of them —
  post a non-blocking comment naming the services being charged a test suite and recommend moving
  the new declaration into a new `.proto` file. Do not use for new `.proto` files created by the PR,
  for fields added to messages other services already read, for shared primitive protos
  (`protos-core-*`, token, money, proto-extensions), or for proto wire-compatibility review —
  that is `backwards-compat-review`.
paths:
  - protos/**/*.proto
metadata:
  id: 8c985355-c74e-42a7-8ec7-a2fc714c64b7
  version: 2
  product_area: CI_CD
review_model: sonnet
file_review_triggers:
  - "**/*.proto"
---

# Proto Blast Radius Review Skill

## Why this skill exists

In this repo every `.proto` file is its **own** Bazel target. `protos/**/BUILD.bazel` declares one
`wire_kotlin_compile` per file (`srcs = ["<one/file.proto>"]`, never a glob) plus a sibling
`kt_jvm_library` `_jar`. CI selects test suites from bazel-diff impacted targets, and a managed
top-level target's suite runs if and only if that target owns an impacted package
(`catch_all_target_is_impacted` in `.buildkite/pipelines/apps/bazel_pipeline_config.sh`).

The consequence: **which file a declaration lives in decides which services pay for a test run.** A
message only one service needs, added to a file four services depend on, charges all four a full test
suite — integration tests included — on every future edit to that file too.

The usual shape of that over-sharing: an RPC-service proto holds both the service block and every
request/response message for it, so each service that calls _any_ RPC in it takes a dependency on the
file — typically through a shared RPC client module rather than on the proto jar directly. A message
added for one caller then rebuilds all of them.

This skill measures that cost on the PR in front of it and, when a cheap split exists, says so. It is
advisory and non-blocking: the author decides whether the split is worth it.

## What counts as a "service"

A managed top-level Bazel target listed in `tools/intellij/.managed.bazelproject` — `//shipping/...`,
`//backend/...` (the monolith), `//orders/...`, `//carts/...`, `//catalogs/...`, `//protos/...`, and ~50
others. One suite is charged per managed target, so map every dependent path to its **first path
segment** and count distinct segments.

Only managed targets get a Bazel test suite, so **intersect** the dependent set with that file before
counting — several top-level directories (`external-api`, `web-api`, `frontend`, …) are not listed and
cost nothing here:

```bash
grep -q "^\s*//<segment>/" tools/intellij/.managed.bazelproject && echo managed
```

`//protos` is a special case: `protos/src/test/kotlin/com/faire/proto` holds repo-wide proto convention
tests (`EnumZeroConstantTest`, `PodsAndPillarsTest`, …) and depends on the `com_faire_*_proto` aggregate
of essentially every proto package. It is triggered by _any_ proto change and no split avoids it.
**Never count `//protos` toward the "more than one service" threshold**, and do not list it as an
avoidable cost.

## Hard gate for posting

Do not write a comment unless you can affirm **all five**:

1. **Shared file.** The changed `.proto` file already exists on the base branch, and its `_jar` target
   is referenced by BUILD.bazel files in **two or more** distinct managed targets, not counting
   `//protos`.
2. **Separable declaration.** The diff adds a whole new top-level `message`, `enum`, or `service` — or
   an `rpc` on an existing `service` (see Step 6 for how that case differs). A field added inside an
   existing message is **not** separable; neither is an import, option, comment, or reformat.
3. **Single consumer, verified.** You searched for the new declaration's symbol names and the generated
   class names, and every usage lands in **one** service. Not inferred from the PR title or the file's
   directory — searched.
4. **Named targets.** You can name the exact `wire_kotlin_compile` / `_jar` target and at least two of
   the BUILD.bazel files in different services that reference it.
5. **No excess-set service is already rebuilt by the PR's Kotlin changes.** If one is, the proto's
   placement is not what is charging that service and the author has spread the change across those
   modules deliberately — trust them (Step 5).

If any one fails, **post nothing.** A comment that cannot name the targets and the services is noise.

## Review procedure

### Step 1 — Classify what changed in each `.proto` file

```bash
git diff "$(git merge-base <base> HEAD)" -- '*.proto'
```

Per changed file, bucket each hunk:

| Change                                           | Separable?                         |
| ------------------------------------------------ | ---------------------------------- |
| New top-level `message` / `enum`                 | yes — cleanest case                |
| New `service` block                              | yes                                |
| New `rpc` inside an existing `service`           | partially — see Step 6             |
| New / changed field inside an existing `message` | no — stop, the message cannot move |
| `import`, `option`, comment, reformat            | no — stop                          |

Stop here on files whose changes are all non-separable.

### Step 2 — Find the owning Bazel targets

The BUILD.bazel lives at the proto package root (`protos/<pkg>/src/main/proto/BUILD.bazel`), not next
to the `.proto` file, and `srcs` names the file by its path relative to that root. Read it; **do not**
run `bazel query` for this.

```bash
grep -n -B4 -A2 '"<path/relative/to/proto/root.proto>"' \
  protos/<pkg>/src/main/proto/BUILD.bazel
```

Record every target whose `srcs` names the file — there are usually several roles for one file
(`_server`, client, plain) — plus each `_jar` sibling and the package-level `com_faire_*_proto`
aggregate that `exports` them. All of them are entry points into the blast radius.

### Step 3 — Measure the blast radius

Search every BUILD.bazel in the repo for those labels:

```bash
rg -l --glob BUILD.bazel \
  -e 'protos-<pkg>/src/main/proto:<file_target>_jar' \
  -e 'protos-<pkg>/src/main/proto:<file_target>_server_jar' \
  -e 'protos-<pkg>/src/main/proto:com_faire_<pkg>_proto' \
  | sed 's|/.*||' | sort | uniq -c
```

Use `rg`, not `grep -r`. A repo-wide `grep -r` over this monorepo takes over a minute; the same `rg`
search finishes in well under a second.

Map each hit to its first path segment → service, then drop the segments that are not managed targets.
For each surviving service record whether the hits are in `src/main` (a production dependency) or only
in test source sets, and note it — a service pulled in only through `src/integrationTest` still pays
the suite, but it is the cheaper case to argue about.

This search finds direct referrers only, so the real set is wider whenever a service reaches the proto
through an intermediate module and no BUILD.bazel of its own names the target. Expect that especially
when a referrer sits in `core/**`, `misk-core/**`, `**/*-migrating/**`, or `**/testFixtures/**`. Phrase
every count in the comment as "at least".

Do not try to resolve the exact closure with `bazel query "rdeps(//..., …)"`. It loads the whole
monorepo graph and takes tens of minutes — far past a review's budget — and the floor is enough to
make the point. If the floor is not enough to make the point, post nothing.

### Step 4 — Find who actually needs the new declarations

For each new `message` / `enum` / `service` / `rpc`, search for its name and for the class names the
wire rules generate from it (`<Service>Client`, `<Service><Rpc>BlockingServer`, `<Message>`):

```bash
rg -l --glob '*.kt' '<NewDeclarationName>' <Step 3 services…>
```

Scope the search to the Step 3 services plus the proto's own package — a repo-wide sweep adds nothing
and costs time.

Map the hits to services. Count a service as needing the declaration when it references the symbol in
this PR's tree, **or** when the PR body names it as the caller of a not-yet-written call site — quote
that sentence if you rely on it.

**Excess set** = (Step 3 services) − (Step 4 services) − `//protos`. If the excess set is empty, post
nothing.

### Step 5 — Stop if the PR's Kotlin changes already charge the excess set

Look at the Kotlin files the PR changes and ask whether an excess-set service depends on any of them.
The common case is a shared RPC client interface, its adapter, or its testFixtures fake — the same
module the excess-set services were already reaching the proto through:

```bash
git diff --name-only "$(git merge-base <base> HEAD)" | rg '\.kt$'
```

For each such file, find its owning Bazel target and search BUILD.bazel for that label the same way as
Step 3. **If any excess-set service depends on one of them, stop and return no feedback.** That service
is being rebuilt by the Kotlin change no matter where the proto declarations live, so the proto's
placement is not the cost, and the author has already chosen to spread this change across those
modules. Trust that placement rather than second-guessing it — a comment here would be noise.

### Step 6 — Pick the recommendation

- **New `message` / `enum` only, single consumer.** Recommend a new `.proto` file in the same package
  holding just those declarations, with its own `wire_kotlin_compile` + `_jar` targets, added to the
  package aggregate's `exports`, and only the consuming service's target depending on the new `_jar`.
  For the target mechanics and naming rule (proto path with `/` → `_`), defer to
  [`add-bazel-build-files`](../add-bazel-build-files/SKILL.md) — do not restate them in the comment.
- **New `rpc` on an existing `service`.** The `rpc` line has to live inside that `service` block, so
  **this PR must touch this file regardless** — say that outright. A split only helps if the new RPC
  becomes a new `service` in a new file, which means new generated client/server classes and new
  `WebActionModule` wiring. Present it as a trade-off with its cost named; never demand it.
- **New `service` block.** Recommend moving the whole block and its messages into their own file.

## Do not comment on

- A `.proto` file **created** by this PR — it already has a minimal radius.
- Fields added to or changed inside a message another service already reads. The message cannot move
  without breaking that dependency, and the wire contract question belongs to `backwards-compat-review`.
- Shared primitive protos: `protos/protos-core-*`, `protos-backend-token`, `protos/src/main/proto`
  (`indigofair_data`), anything under `proto-extensions`. These are shared on purpose; a broad radius
  there is the design, not a defect.
- `protos/android-protos`, `protos/mobile_proto.list`, and generated or vendored proto trees.
- Proto field-number / `reserved` / `[deprecated = true]` discipline — AGENTS.md and
  `backwards-compat-review` own that. Never re-flag it here.
- Test-only proto packages (`protos/src/main/proto/faire/test_protos`).
- A radius of one service, or one service plus `//protos`.
- Any PR where the excess set is already rebuilt by the PR's own Kotlin changes (Step 5). The proto's
  placement is not the cost there, and the author's module split is theirs to make.

## Output format

One inline comment per changed `.proto` file, anchored to the first added `message` / `rpc` / `service`
line in that file's diff. Honour the caller's schema if one is provided. If the gate is not satisfied,
return nothing.

```markdown
🧪 **Test blast radius** (non-blocking)

`<proto file>` compiles to `<:jar target>`, which is depended on by **at least** `:<svcA>` (`<path/BUILD.bazel>`),
`:<svcB>` (`<path/BUILD.bazel>`)<, …>. Each of those runs its own test suite when this file changes.

`<NewMessageA>`, `<NewMessageB>` are referenced only from `:<svcA>` (`<path/File.kt>`). `:<svcB>`
depends on this file for `<PreExistingMessage>` and does not use the new declarations — so
`:<svcB>`'s suite is being charged for a change it cannot be affected by.

**Suggestion**: move `<NewMessageA>`/`<NewMessageB>` into a new `<suggested_name>.proto` in the same
package with its own `wire_kotlin_compile` + `_jar` targets, and point only `:<svcA>` at it. See the
`add-bazel-build-files` skill for the target mechanics.
```

Variants to append where they apply:

- **New `rpc` on an existing service** — replace the suggestion with:

  > The new `rpc` has to sit inside the existing `<ServiceName>` block, so this file changes either
  > way. Shrinking the radius would mean a separate `<NewServiceName>` service in its own file — new
  > generated client/server classes and new `WebActionModule` wiring. Worth it only if this file keeps
  > attracting `:<svcA>`-only changes.

- **A referrer sits in a shared module** — append:
  > `<referrer>` is a shared module, so the real set is likely wider than the services listed.

## Rules

- Non-blocking, always. Frame it as a measured cost plus an option, never as a required change.
- Name real paths and real target labels. No placeholders, no "some services", no counts without the
  names behind them.
- One comment per changed proto file. Never repeat the same radius across several lines.
- If the excess set is empty, or you could not resolve the targets, stay silent rather than hedging in
  public.
