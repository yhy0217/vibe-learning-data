# Triage: is it real, is a ticket worth it, and how urgent

Every candidate gets an engineering judgment before it becomes a ticket, and the reasoning is written
into the ticket. When in doubt, the candidate goes to "observed, not filed" with the reason; a missed ticket returns next week, a wrong one
costs a team's trust in every future ticket.

## 1. Is it real?

Answer each question from evidence, not from the metric name. Record the answers in the ticket's
"Triage" section.

- **Is the signal what it looks like?** Read the code that emits it. Common artifacts: a hit rate skewed by
  how cache tiers are counted, a warning that fires once per already-bounded batch, a full scan on a tiny
  table, "rejections" that are retried backpressure.
- **Is it caused by this service?** A failing dependency, a deploy of another service, or an incident
  that has recovered is not a finding for this service.
- **Is it chronic?** Look at the daily series for the window. A one-day spike that is gone is an incident
  (out of scope); a steady or rising signal is a finding.
- **Is it already tracked?** An open ticket the check filed (same fingerprint) gets the weekly comment.
  An existing monitor means do not file. A human-filed Linear ticket, or an Error Tracking issue that is
  `REVIEWED` with a linked ticket, does not stop filing: file the check's own ticket in the project and
  relate it to the human ticket (SKILL.md "Human-filed ticket exists").
- **Is it still happening?** Query up to the run time, not only to the end of the window, and state the
  last-seen time in the ticket (SKILL.md "Scope rules").

If the signal is an artifact, record why, so the next run skips it; if the artifact is a check bug,
propose a fix to [checks.md](checks.md) in the run report.

## 2. Is a ticket worth it?

File only when all of these hold:

- **Material:** the impact, in concrete units, clears the check's materiality gate.
- **Actionable:** you can name the code or config that produces the signal and at least one direction
  for a fix. "Something is slow" is not actionable; "this query runs once per child row in
  `<file>:<line>`" is.
- **Owned:** [ownership.md](ownership.md) resolves to a team, or to the `default_owner` with candidate
  teams.
- **Worth the fix:** the value is plausibly larger than the cost of the change and its risk. A cost-only
  finding saving a few dollars a week in a hard-to-change shared library is not worth a ticket.

## 3. Confidence

State a confidence in every ticket:

- **High:** root cause verified in code and the signal is unambiguous.
- **Medium:** signal verified, root cause inferred (say what would confirm it).
- **Low:** plausible but unverified. Do not file; list under "observed, not filed" with what to check.

### Raising confidence

Medium is not where a candidate stops. Before settling on it, do the confirming work the Triage section
names, and record what you did:

- **Root cause:** open every frame between the signal and the code you blame; read the git history of
  that code (`gh api "repos/faire/backend/commits?path=<file>"`) for a change that matches the start of
  the signal.
- **Signal attribution:** split the metric by the finest tag available (resource, caller, table, key
  prefix, pod); sample 5 or more events or traces and read them in full, including attributes.
- **Mechanism:** pull a trace, profile, or finer metric that shows the cause at work.
- **Impact:** recompute the number from a second source when one exists (metric vs. logs vs. spans).

Upgrade to High when the evidence confirms the cause. If it contradicts the cause, rewrite the finding
or move it to "observed, not filed". Keep Medium only when the confirming data does not exist, and say in
the ticket what was tried and what is missing.

## 4. Priority

Pick the priority from the impact, not from the check. Write one sentence of rationale in the ticket.
Linear priority values: Urgent 1, High 2, Medium 3 (the Jira P2 equivalent), Low 4.

| Priority            | When                                                                                                                     | Examples                                                                                                                                           |
| ------------------- | ------------------------------------------------------------------------------------------------------------------------ | -------------------------------------------------------------------------------------------------------------------------------------------------- |
| Urgent (1)          | Never. Anything urgent is an incident and goes through on-call.                                                          |                                                                                                                                                    |
| High (2)            | Ongoing user-visible failure or wrong data, a reliability risk that is growing week over week, or work silently dropped. | A fallback served for every request because of a bug; throttling rising daily on a table the product page reads; Full GCs pausing request threads. |
| Medium (3), default | Measurable performance or reliability cost that users do not see directly, or a large cost item.                         | Near-zero cache hit rates, N+1 queries, executor saturation, top log-volume sources.                                                               |
| Low (4)             | Cost or noise only, small impact, or cleanup with no user effect.                                                        | A warning that should be a metric, an unused metric tag, a small-table full scan worth an index someday.                                           |

Raise one level, never above High, when the trend is clearly worsening (more than 2x week over week) or
the blast radius is broad (many callers or endpoints). Lower one level when the owner already has a fix in flight (a
related human-filed ticket that is in progress).
