# Application-bug ticket

Write for the owning team, who has not seen the E2E run. Say what users hit, where the code is, what
you checked, and what you did not.

## Title

The symptom and when it happens, not "flaky". Use the form
`<action> fails with "<error the user sees>" when <condition>`.

## Description

Use these sections in this order. Omit a section only where noted.

1. **What happens.** The user-facing symptom and when it happens. Add one concrete example from a
   failing run: when it ran, what the user did, and what came back.
2. **Where it appears to come from.** The mechanism in plain words, with `file:line` for the code
   involved. Say "appears" for anything inferred.
3. **Test impact.** Test title, project, and spec. Link the source ticket, one failing run, and the
   passing runs around it. Say who else may be affected outside E2E, or that it is unknown.
4. **Verified and not verified.** What you confirmed (trace, runs, response), and what you only
   inferred or did not check, for example a cause inferred from code or no local reproduction.
5. **Open questions.** The decisions the owning team has to make, such as which side should change.
6. **Separate observations.** Anything unrelated you saw and did not investigate. Omit if none.
7. **Agent notes**, in a collapsible `+++ Agent notes` block:
   - commits and run IDs that show the same failure;
   - request and response bodies, with secrets and customer data removed;
   - jail history: when it was jailed and released, and the pass rate;
   - the exact test-tracker suite, bare method, and project.

## Following a failing request

To follow a rejected request across services, use "Follow one request" in
[`e2e-failure-triage`](../../e2e-failure-triage/references/test-token-logs.md).
