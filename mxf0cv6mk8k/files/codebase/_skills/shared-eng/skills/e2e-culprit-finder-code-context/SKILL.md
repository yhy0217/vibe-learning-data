---
name: e2e-culprit-finder-code-context
description: >
  Explains an E2E bucket's failure mechanism and maps it to frontend and backend code.
  Use when a main or smoke investigation needs code mapping before commit scoring;
  not for ranking commits or executing reverts.
user-invocable: false
metadata:
  product_area: e2e_infrastructure
  id: f16210fd-3c57-4bdb-af85-b58153c3488e
  version: 4
---

# E2E Code Context

Explain what failed, then map it to code that could have produced it, before any commit is
scored. Don't rank commits or recommend reverts here.

|          |                                                                                                                                             |
| -------- | ------------------------------------------------------------------------------------------------------------------------------------------- |
| Input    | The bucket from `<artifacts_path>/failure-buckets.json`, `real_failures`, and the e2e MCP results for the bucket's tests                    |
| Output   | `failure-analysis.json` (error analysis), `code-map.json` (code mapping), `datadog-log-evidence.json` when the request-level step finds one |
| Where    | The bucket's scratch directory, `<artifacts_path>/debug/<bucket_slug>/`, so parallel workers never overwrite each other                     |
| Consumer | `e2e-culprit-finder-evidence-scoring` reads the map; scoring's "Cross-repo sanity" reads `failure-analysis.json`                            |

## Error analysis

**Inputs.** The e2e MCP results (`fetch_e2e_results` / `analyze_e2e_failure`: `primaryError`,
`errorLocation`, `failureClass`, evidence links), per-attempt errors, screenshots, Playwright
traces and videos, Datadog logs when present, and the test, page-object, helper, component or
backend code needed to understand the assertion.

**Primary test.** With `real_failures`, the primary failure is the bucket test matching one of
those ids or titles, never `bucket.tests[0]` when that is a different test. Use the other bucket
tests for quick correlation only. Fall back to `tests[0]` only when none of the `real_failures` are
in the bucket, and say so.

**Environment consistency.** Before writing a line-number or behavior-based mechanism, apply
`e2e-culprit-finder-environment-context` ("Environment consistency"): on a SHA mismatch, record
both SHAs and links instead of inferring an app-regression mechanism from mismatched code.
The mismatch alone proves no culprit; an evidence-backed tooling commit follows the normal scoring
and revert gates in that environment-consistency section.

**Per failing test, capture:** expected state, actual state, the action just before failure, the
rendered route, endpoint or service layer when visible, and the evidence links. Stay descriptive: a
deterministic rendered state that differs from expected is product-behavior evidence, not a culprit
by itself.

### Request-level evidence

For a request that stalls, never returns, 5xxs, aborts, or returns not-found for data the test
expects (e.g. "GET /x never fires after click", a 404 for an entity the test just created):

1. **Endpoints:** from `primaryError`, the trace's Network tab and the test code.
2. **Playwright trace** (`trace*.zip`): classify the request in Network (issued, pending, non-2xx,
   aborted) with timing, and capture JS errors or unhandled rejections from Console.
3. **Datadog:**
   1. Open the failing attempt's logs URL: `datadogLogsUrl` from `fetch_e2e_results` or
      `analyze_e2e_failure`, or `evidence.datadogLogs` from `fetch_test_bisect_context`.
   2. If there is no URL, query CI test runs with `get_datadog_tests` or
      `aggregate_datadog_ci_test_events`. Filter on `@ci.validation_token:<validation_token>`,
      or `@ci.pipeline.id:<BUILDKITE_BUILD_ID>` when there is no token. Use `test_level:test` and
      exclude `@test.service:*-flaky-jail`.
   3. For server-side logs, query `get_datadog_logs` with
      `env:crafting kube_namespace:faire-sandbox-<sandbox_id>` plus the api path.
   4. Record `token_unavailable` in `evidence` only if there is no token and the pipeline-id query
      returns nothing, or a Datadog call errors. Quote that result. Never use it for a check you
      skipped.
4. **Dependency chain.** If the failing service's logs show no error, check what it depends on
   (a consumer, queue or job):
   1. List the dependencies from the code.
   2. Query `get_datadog_logs` for `status:error` on each, in the same time window.
      Scope by the affected sandbox namespace, not the failing service's host: dependencies can
      run on different hosts. For missing seeded configuration, include the seeder's startup window.
      Inspect storage errors and rejected batches, then compare the changed configuration's serialized
      size with the storage limit. A rejected batch can explain missing sibling settings whose own
      values did not change.
   3. If one shows an error, add it to `datadog-log-evidence.json` under
      `dependency_log_evidence[]`, with its service, error class, handler hint and first-seen time.
5. **Record per failing request:** endpoint, trace status, console errors, the Datadog correlation
   and whether the backend served it.

The main/PR sandbox uses one fixed backend build per run, so a backend-side suspect is an in-window
commit. If the evidence stays inconclusive, mark the layer `unknown` and route to human follow-up
with the Datadog and trace links.

### Visual evidence for visibility / not-found assertions

A generated `likelyRootCause` is a hint. If the same generic signal (a background console error, an
analytics beacon 404, websocket noise) shows on other unrelated failing tests, it is ambient noise.

For a visibility or existence assertion (`toBeVisible`, `toBeAttached`, `toHaveCount`, "element(s)
not found"), open the failing screenshot image (not just its path) before writing
`failure-analysis.json`:

1. Is the expected UI absent, or is equivalent content visibly present? A populated page points to
   changed `data-testid` or DOM structure (frontend markup drift), not a data or settings cause.
2. Compare with the passing-run screenshot (`screenshotComparison`).
3. Read the DOM snapshot too, since a screenshot can miss an overlay or a renamed `data-testid`.
   Prefer `error-context.md` (a small ARIA snapshot at failure); open the trace's DOM snapshot only
   if it is missing or insufficient.
4. Record what you actually saw, not the heuristic string.

If the screenshot can't be opened, say so and mark the mechanism `unknown`.

### Error-analysis output

Write compact JSON to `failure-analysis.json` in the scratch directory: bucket identity, per-test analysis,
evidence links, code references and a short bucket summary. Use `unknown` rather than guessing a
layer. If evidence is missing or malformed, record that on the affected test and keep going.

## Code mapping

Map what failed to the code that could have produced it. Start from the error analysis and
extract concrete signals from the raw error and artifacts (api paths, failure-reason enums, page
objects, selectors), not from generic error labels.

**Frontend, per selected test:** extract the page object, selectors/test IDs, expected and actual
state and the action before failure. Read the page object and candidate components. Use
`setting-code-mapping` for any FE/BE setting that could change the behavior.

**Backend, per selected test:**

1. From the error analysis and the frontend context, extract endpoints, status codes, failure
   reasons, setting constants and request/response hints.
2. Map endpoints to handlers, actions and contracts, and settings to validators/config.
3. When `datadog-log-evidence.json` names a service and error class, check the handler files
   already read for that exception before searching further; add matches to `suspects`.
4. Record `dependencies`: code the mapped handler relies on (called services, shared modules, DB
   tables or queries) that could independently cause the failure. When `dependency_log_evidence`
   names an upstream service instead of the failing one, locate that dependency's handler or
   consumer files and include them in this same list; they are tier2 evidence even if the diff
   looks unrelated by name.

Process every selected test.

### Code map

Write (or merge into) `code-map.json` in the scratch directory, one entry per selected test, covering
frontend and backend together. Only these keys are required, because scoring reads them:

```json
{
  "tests": [
    {
      "test_id": "...",
      "layer": "frontend|backend|both|unknown",
      "observed_failure": "expected vs actual behavior",
      "suspects": [],
      "dependencies": []
    }
  ]
}
```

`suspects` are the direct page-object, component, handler, contract and setting paths (tier 1);
`dependencies` are the paths that could independently cause the failure (tier 2). Record
`setting_behavior_paths` from `setting-code-mapping` when there are any. Use `unknown` rather than
guessing a layer.
