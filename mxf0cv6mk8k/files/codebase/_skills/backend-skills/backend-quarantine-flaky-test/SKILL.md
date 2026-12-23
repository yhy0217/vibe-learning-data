---
name: backend-quarantine-flaky-test
description: >
  Disables ("quarantines") a specific flaky backend test and files a Linear ticket to the owning pod, with
  Datadog CI Visibility evidence (fail/pass counts, dominant error signature, link) proving it is actually
  flaky first. Use whenever asked to disable, quarantine, skip, silence, or turn off a named backend test
  because it is flaky or fails intermittently in CI, even without the word "quarantine", e.g. "this test is
  flaky, turn it off and file a ticket" or "disable ProductPageMiniShopMoreFromBrandRecommenderTest's
  shadow-test-job test". Not for root-cause investigation of an existing flaky-test Jira ticket —
  `backend-rca-flaky-test` is a separate, non-user-invocable specialist a dispatcher runs against tickets;
  do not trigger or recommend it from here. Do not use this on a test that is reliably failing (not
  intermittent) or unnamed — verify real flakiness in Datadog first rather than disabling on request alone.
paths:
  - "**/src/test/**/*Test.kt"
  - "**/src/integrationTest/**/*Test.kt"
  - "**/src/componentTest/**/*Test.kt"
user-invocable: true
metadata:
  id: 71825e1e-3e4b-4e1e-a921-c47e598dcbf0
  version: 2
  product_area: CI_CD
---

# Backend Quarantine Flaky Test

Takes one named backend test from "reported flaky" to "quarantined with a paper trail": confirmed with
real Datadog evidence, disabled with a reference to a tracking ticket, and handed to the pod that owns it
so the root cause doesn't get lost. The point of this skill isn't just adding `@Disabled` — it's leaving
behind exactly what a future engineer needs to pick the thread back up: why it was disabled, how bad it
was, and who's on the hook to fix it.

A deeper investigation of _why_ a test is flaky (starting from an existing Jira ticket, classifying
false-positive vs. real, tracing to root cause) is a separate concern owned by `backend-rca-flaky-test` —
a specialist that a dispatcher invokes automatically against tickets, not something to trigger or point the
user at from here. This skill's job stops earlier: confirm flakiness is real enough to act on, then
quarantine and hand off to the owning pod via the ticket.

## Phase 1: Locate the test and confirm real flakiness in Datadog

Don't skip this even if the user is confident the test is flaky — the Datadog numbers are what make the
ticket credible to the owning pod, and occasionally a test reported as "flaky" turns out to be reliably
broken (a real bug) or a one-off blip, neither of which should be quarantined the same way.

1. Grep the repo for the test method name to find the test class, and read enough of the file to
   understand what module it's in and what the test does.
2. Derive the Datadog CI Visibility identifiers:
   - **Bazel pipeline target**: the top-level directory in the file path (e.g. `layout/`, `messenger/`,
     `payments/`) — this is also the Bazel package root (`//layout/...`) and the Buildkite
     `FAIRE_PIPELINE_TARGET` for that module, and it is **not always `backend`**.
   - **Fully qualified class name**: the path after `kotlin/`, dot-separated.
   - **Datadog test service**: the pipeline target with a `-bazel` suffix appended (e.g. `layout-bazel`,
     `messenger-bazel`) — this is exactly what `make_test_service_name()` in
     `.buildkite/scripts/emit_bazel_test_metrics.py` does, so it applies uniformly, not just "sometimes".
     A query using the bare pipeline target (no `-bazel` suffix) will reliably return zero results.
   - **Full Datadog test name**: `<service>.<fully.qualified.ClassName>.<method name>` — Datadog strips
     any trailing `()` from the method name.
   - If you're unsure of the exact pipeline target for a module (or a query still returns zero results
     after appending `-bazel`), run `mcp__Datadog_Internal__aggregate_datadog_ci_test_events` with
     `query: "@test.name:\"<method name>\""` and `groupBy: [{"facet": "@test.full_name"}]` (no status
     filter) — the returned `@test.full_name` values are the actual indexed name, so you don't have to
     guess at the service prefix at all.
3. Query Datadog CI Visibility for both fail and pass counts, over at least two windows (e.g. `now-30d`
   and `now-7d`) — a wider window shows whether this is chronic, and a narrower one shows whether it's
   currently spiking:
   - Use `mcp__Datadog_Internal__aggregate_datadog_ci_test_events` with the full test name and
     `groupBy: [{"facet": "@test.status"}]`, or `mcp__Datadog_Internal__get_datadog_tests_by_name`.
   - If either returns zero results, re-run the aggregate query grouped by `@test.full_name` (no status
     filter) to discover the real indexed name, per the note above.
4. Group failures by `@error.message` (`groupBy: [{"facet": "@error.message"}]`) to find the dominant
   failure signature. This tells you whether the flakiness is test-specific or infrastructure noise:
   - **Infrastructure noise** (low-signal unless it dominates the failures): DB-unavailable errors, Guice
     injector startup/wiring failures (`Unable to create injector`, `MissingConstructor`,
     `MissingImplementation`), Hibernate mapping/constraint errors, OOM kills, service-startup failures.
   - **Test-specific** (the real signal): assertion errors referencing the test's own expected values,
     NullPointerExceptions in the test's own code path, timeouts inside the test method itself.
   - If both this repo and `backend-rca-flaky-test`'s SKILL.md are checked out (same repo, same
     `.agents/skills/` root, so normally true), its maintained table has more known patterns than the
     summary above — read it for the fuller list rather than re-deriving the classification from scratch.
5. Decide whether to proceed:
   - A real, recurring failure rate (present across multiple distinct days/commits, not a single isolated
     run) with a test-specific or persistent-infra dominant signature → proceed to quarantine.
   - A single failure in isolation, or a signature that's pure one-off infra noise with a vanishingly low
     rate → tell the user what you found and suggest not quarantining; treat it as noise to close out
     rather than filing a ticket or disabling anything.

## Phase 2: Identify the owning pod

1. Find the test class's `@TagProductArea(ProductArea.XXX)` annotation (or the annotation on its nearest
   enclosing class/file if the test itself doesn't carry one).
2. Look up that `ProductArea` entry in
   `protos/src/main/proto/faire/logging/core/product_area.proto` to read its `(pod)`
   option (e.g. `PRODUCT_PAGE` → `(pod) = FAIRE_POD_EVALUATE`).
3. Look up that pod in `protos/src/main/proto/faire/logging/core/pod.proto`. The Linear
   team name is the pod's `linearNameOverride` if one is set; otherwise it's the enum value with the
   `FAIRE_POD_` prefix stripped and sentence-cased (`FAIRE_POD_EVALUATE` → `Evaluate`).
4. Confirm the team exists with `mcp__Linear__list_teams`, and pull its labels with
   `mcp__Linear__list_issue_labels` (team-scoped). Most teams have a `Bug` label plus a stack label
   (`Backend`, `Frontend`, etc.) — use those; don't invent new labels for this.

## Phase 3: File the Linear ticket — before touching any code

Create the ticket first with `mcp__Linear__save_issue` so its ID is available for the skip-annotation
message in Phase 4. Team is the one from Phase 2; labels are `Bug` plus the stack label.

Include in the description:

- The Datadog CI Visibility link (see query format below), and the fail/pass counts and time windows you
  actually queried — don't round up or guess, use the numbers Datadog returned.
- The dominant error message/signature from Phase 1, and a suspected root cause if the stack trace makes
  one apparent (e.g. "this assertion races with an async publish that isn't drained before the check").
- An explicit closing ask: fix the root cause and remove the `@Disabled` annotation once resolved. The
  ticket should be actionable, not just a flakiness log entry.

Datadog CI Visibility links follow this repo's existing convention (see
`.buildkite/scripts/run_auto_revert_bisect.py`) — reuse the same query facets that script uses
rather than inventing a new shape:

```text
https://faire.datadoghq.com/ci/test-runs?query=<url-encoded query>
```

where the query is:

```text
test_level:test env:ci @test.service:"<Datadog test service from Phase 1>" @test.name:"<bare method name from Phase 1>"
```

Use `@test.service` and `@test.name` — the fields those scripts actually filter on — not `@test.full_name`;
a link built on the wrong field can point the ticket at a different or empty run set in the Datadog UI even
though `@test.full_name` works fine as an API filter for the queries in Phase 1. Reuse the exact service
value (with the `-bazel` suffix) that returned real results in Phase 1, so the link and the evidence you
quoted agree. Omit `@git.commit.sha`: unlike the bisect scripts, this link should show the test's full
history, not one commit's run.

## Phase 4: Disable the test

1. Check which `@Test` the file already imports — this repo still has plenty of JUnit 4 Vintage suites
   (`import org.junit.Test`) alongside JUnit 5 Jupiter ones (`import org.junit.jupiter.api.Test`), and the
   skip annotation isn't interchangeable between them:
   - **JUnit 5 / Jupiter** (`org.junit.jupiter.api.Test`): add `import org.junit.jupiter.api.Disabled` if
     missing, then `@Disabled("<TICKET-ID>: Flaky test; disabled to protect CI stability pending root-cause
fix")` directly above `@Test`.
   - **JUnit 4 / Vintage** (`org.junit.Test`): add `import org.junit.Ignore` if missing, then
     `@Ignore("<TICKET-ID>: Flaky test; disabled to protect CI stability pending root-cause fix")` directly
     above `@Test` instead. `@Disabled` is a Jupiter-only annotation — the Vintage runner doesn't honor it,
     so applying it to a JUnit 4 test compiles cleanly but the test keeps running in CI, and the quarantine
     silently does nothing.
     Either way, the reason-string convention is already used elsewhere in the repo — grep
     `@Disabled(.*[Ff]laky` / `@Ignore(.*[Ff]laky` for live examples (e.g.
     `catalogs/src/componentTest/kotlin/com/faire/catalogs/CatalogsServiceBindingTest.kt`,
     `search/src/test/kotlin/com/faire/search/searcher/RecommendedProductsAdsSideEffectRegistrationTest.kt`)
     — matching it means the next person who greps for flaky-test disables finds this one too.
2. Don't touch any other test in the file, and don't "fix" the underlying flakiness yourself — that's the
   ticket's job, not this skill's.

## Phase 5: Validate narrowly

A one-annotation change never justifies full-repo validation, but it does need more than a build — per
AGENTS.md, a proposed code change always gets its targeted test run, not just a compile check. Use the
`run-bazel` skill, scoped to just the changed file's package, to:

1. Build (and run detekt on) the package — e.g. `bazel build
//layout/src/integrationTest/kotlin/com/faire/layout/product_page:layout_product_page_integration_test
--config=remote_cache`, using the real target path for the package you edited, not a wildcard.
2. Run the actual test target (with a `--test_filter` for the class, or the owning shard if the package is
   auto-expanded) and confirm the flaky method now shows as **skipped**, not passed or absent from the
   output. A build succeeding only proves the annotation compiles — running the test is what proves the
   skip annotation actually took effect for this test framework (see Phase 4's JUnit 4 vs. 5 distinction).

## Phase 6: Commit and push

Follow this repo's normal branch and push workflow from `AGENTS.md` — nothing about that changes here.
Reference the ticket ID in the commit message so `git log` and the ticket cross-link naturally, e.g.:

```text
Disable flaky <test name> test in <ClassName>

<one or two sentences on the failure mode from Phase 1>. Disabling to protect CI
stability; root-cause fix tracked in <TICKET-ID>.
```
