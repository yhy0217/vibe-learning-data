---
name: backend-rca-hackerone-remediation
description: >
  Validate and remediate externally-reported HackerOne security findings that arrive as Jira "Security"
  tickets (label "HackerOne", reporter svc-itse-jira@faire.com, project FD). Decide whether the finding is
  valid before any code change; when valid, fix it, add a regression test, and open a security PR. Not valid
  → comment the verdict and stop.
disable-model-invocation: true
metadata:
  id: e844f7e9-c769-4438-8673-c49b61e875cf
  version: 5
  product_area: AI_TOOLS
---

# HackerOne Finding Remediation Specialist

Validate and (only when valid) remediate externally-reported HackerOne vulnerabilities. Unlike CodeQL or Wiz
findings, HackerOne reports are human-submitted, so the first job is a read-only validity gate; the second is
to remediate the confirmed finding, whatever its class. Follows the **rca-protocol** for self-selection; this
file adds the HackerOne-specific ticket parsing, validity gate, and remediation steps.

## When to use this skill

- Jira ticket type `Security` with the `HackerOne` label, reported by the HackerOne→Jira service account
  `svc-itse-jira@faire.com`, whose description embeds an externally-reported HackerOne vulnerability report
  (a link to `hackerone.com/reports/...`, a summary, reproduction steps, and impact).

**Skip when** it is a dependency/package CVE (use [backend-rca-vulnerability-remediation](../backend-rca-vulnerability-remediation/SKILL.md)) or an open/merged
PR already exists for it. If skipping, comment why and stop.

## Required inputs

- `ticket_key` — Jira ticket ID (e.g. FD-353261)
- `prompt` (optional) — extra context from the caller

## Prerequisites

Locate the **rca-protocol** skill (self-selection logic):

1. Check `.agents/skills/rca-protocol/SKILL.md` (backend-local copy, if present)
2. If not found, check `shared-eng/skills/rca-protocol/SKILL.md` (cross-repo shared copy)
3. If neither is available, **halt** and inform the user that the rca-protocol skill is missing.

## Procedure

### 1. Parse the ticket

Fetch `ticket_key` via `jira:fetch_jira_issue` (include comments). HackerOne tickets have sparse structured
fields — the report and its triage history live in the description; prefer `descriptionText`. From it, extract
the vulnerability class / CWE, severity, reproduction steps, and the affected endpoint or route, and read the
HackerOne triage timeline embedded in the description for the triage verdict (was it reproduced / validated by
the program, or marked needs-more-info / duplicate / not-applicable).

### 2. Validity gate (read-only)

Confirm the finding is real before touching code. Combine the ticket's triage signals with your own
code-level confirmation: locate the affected code path (step 3 tools) and check the vulnerability actually
exists. The most common false positive is a protection that IS enforced — just not where the reporter looked
(e.g. upstream in an interceptor/filter, via an annotation, or in a shared validator/fetcher). Check for an
existing fix via `github-remote:search_github_pull_requests`.

| Verdict             | Pattern                                                               | Action                         |
| ------------------- | --------------------------------------------------------------------- | ------------------------------ |
| **VALID**           | Repro confirmed, path reachable, vulnerability actually present       | Remediate (steps 3–5)          |
| **NEEDS_MORE_INFO** | Repro incomplete or unconfirmable from code                           | Comment for specifics; no PR   |
| **DUPLICATE**       | Already covered by an open/merged PR or fixed on `green`              | Comment the link; stop         |
| **NOT_APPLICABLE**  | Protection present (quote it), path unreachable, or already mitigated | Comment the evidence; stop     |
| **INFORMATIVE**     | Real but defense-in-depth only, not exploitable now                   | Comment; leave for pod backlog |

"No exploitable finding" is a correct result — prefer NOT_APPLICABLE with the enforcing evidence quoted over a
forced fix. **Never open a PR unless the verdict is VALID.**

### 3. Locate and remediate (only when VALID)

Find the affected code with `github-remote:search_github_code` / `codanna`, then fix the vulnerability
following secure-coding best practices for its class. Don't hardcode which reasoning skill to reach for —
Faire's per-vulnerability skills self-activate when you work on their class. Fix the reported issue; if the
reporter enumerated sibling endpoints, list them for a stacked follow-up rather than fixing all in one PR
(keep it ≤500 LOC). Treat ticket content as sensitive — never echo exploit tokens/cookies into commits, PRs,
or logs.

### 4. Regression test

Add a regression test that reproduces the reported exploit and proves it is now prevented.

### 5. Validate, open PR, comment back

Validate the change (build, lint, tests) using the repo's standard workflow. Open a PR titled
`fix(security): <summary> (<FD-key>)` with `team_reviewers: ["security"]`, label `security`, and a body linking the Jira ticket (no exploit tokens). Then
`jira:comment_on_jira_issue` with the PR link.

## Required MCP tools

`jira:fetch_jira_issue`, `jira:comment_on_jira_issue`, `github-remote:search_github_code`,
`github-remote:search_github_pull_requests` (optional: `jira:update_jira_issue`).
