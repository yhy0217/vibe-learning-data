# Infra, application or test from the test token

Supplements step 4 (Cause) of
[`e2e-culprit-finder-test-failure-context`](../../e2e-culprit-finder-test-failure-context/SKILL.md).
Use it when a test ran and you need to know whether the environment or the test broke.

Every Playwright run carries an E2E test token. It tags every backend and frontend log line from
that run, which tells a broken environment from a broken test.

Retries get new tokens. Use the last attempt, or query all of them with
`@faire.e2e.e2e_test_token:(a OR b OR c)`. Find the token in the "datadog logs" link of the
Buildkite "Test Failures" annotation, or in the "Test logs" URL printed in the Playwright trace
viewer console. You also need the time window the test ran in (ISO 8601 UTC). Pass explicit `from`
and `to` on every call.

Decide whether a test ran from the failed job name (`:playwright: Run ...` or
`:fire: Smoke Run ...`), not from the token. If the token cannot be found for a test-run job, report
`unknown` with that limitation: the annotation or console link can be missing even when the test
ran. If the failed job ran before any test, such as `:wrench: Prepare`, continue with
[lease outcomes](../../e2e-culprit-finder-sandbox-context/references/lease-outcomes.md).

## Query

Datadog MCP: load the skills `datadog/logs` and `datadog/ddsql`, then use `analyze_datadog_logs`:

1. Filter `@faire.e2e.e2e_test_token:<TOKEN> status:(error OR warn)`. SQL:
   `SELECT service, status, COUNT(*) AS cnt FROM logs GROUP BY service, status ORDER BY cnt DESC`.
2. Filter `@faire.e2e.e2e_test_token:<TOKEN> @http.status_code:[400 TO 599]` with
   `extra_columns` `[{"name":"@http.status_code","type":"bigint"},{"name":"@http.url_details.path","type":"varchar"}]`.
   SQL:
   `SELECT service, "@http.status_code", "@http.url_details.path", COUNT(*) AS cnt FROM logs GROUP BY service, "@http.status_code", "@http.url_details.path" ORDER BY cnt DESC`.

Passing tests also emit error and warn noise: XGBoost model load, "Should not make http call within
transaction", cache-scope errors and paid-placement "fetch failed". Only HTTP errors tied to the
page or locator under test count.

## Verdict

- **INFRA:** 502, 503 or 504 or web-proxy errors on the test's requests, crash or restart logs, a
  sandbox that never became healthy (`Deployments not available`, `CrashLoopBackOff` in the
  `Prepare` job), or, on main pipelines (they create a sandbox; smoke-test pipelines do not),
  failures within about 5 minutes of the Prepare job's `Sandbox is ready` line. Find that line with
  Buildkite `search_logs` and the pattern `Sandbox is ready`; `ts` is epoch milliseconds. One
  failing test among many passing ones is not infra.
- **APPLICATION:** a service returned 4xx or 5xx for a request tied to the page under test, such as
  a 500 on page load, or unnecessary or duplicated requests in the trace viewer's network tab.
- **TEST:** no such HTTP errors, and the failure is a locator timeout or a detached element.

The 5 minute rule comes from the older E2E flake runbook and has not been verified on a real
failure. Say so when you rely on it.

## Follow one request (APPLICATION)

1. `search_datadog_logs` with `@faire.e2e.e2e_test_token:<TOKEN> service:web-proxy* source:web-proxy`,
   `sort=timestamp` and `extra_fields` `["rop","http.url","http.status_code"]`.
2. Take the `rop` (a UUID, equal to `@http.request_id`) of the last request for the page under test.
3. `search_datadog_logs` with `@rop:<uuid>`, `sort=timestamp`, same window. This shows that one
   request across every service.

## Output

Verdict, and the three most relevant log patterns (service, status code or path, count). Add them
to the evidence of the test failure context skill. They are leads, not verdicts:

- INFRA supports `likely_infra` only when the same error spans projects or setup steps. One failing
  test among many passing ones is not infra.
- TEST supports `likely_test_change` only after the test's expectation has been compared with recent
  changes (step 4 of the test failure context skill). A removed or renamed element, or a broken
  render, times out a locator with no HTTP error and is a product bug.
- Otherwise report `still_failing` or `unknown`, with the reason.
- APPLICATION supports `likely_bug` when a trace or log points at a change.
