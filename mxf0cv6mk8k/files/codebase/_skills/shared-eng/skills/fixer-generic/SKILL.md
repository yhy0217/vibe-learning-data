---
name: fixer-generic
description: >
  Catch-all skill for any bug fix that does not match a more specialized skill.
  Use for general UI issues, logic errors, performance problems, and any issue without
  specific domain indicators (accessibility, i18n, etc.).
  ONLY trigger this skill if no other skill's self-selection criteria are met.
metadata:
  product_area: QUALITY_TOOLING
  id: 64cd8047-3db0-4471-83b5-0a6352484782
  version: 1
---

# Generic Fixer Skill

## Self-Selection Criteria

Use this skill ONLY when no specialist skill matches the investigation summary.

**Always prefer a specialist skill when available.** Check all other skills first.

**Skip this skill** when:

- Any specialist skill (e.g. fixer-accessibility) matches — run that skill instead.
- Difficulty is `hard` — explain why it's too complex, do not create a Samurai task.

---

## Fix Philosophy

- Always fix bugs with the minimal and most simple implementation
- Fix prompts must describe only the minimal change needed to resolve the bug
- Never include refactoring, code restructuring, style improvements, or unrelated changes
- The fix should have the smallest possible diff
- Do not add extra logging, comments, or cleanup beyond what the fix requires

---

## Samurai Task Creation Procedure

### Step 1 — Check difficulty

Read `difficulty` from the investigation context. If a stored file exists at
`.stored_answers/faire-fixer/<ticket_key>/difficulty.yaml`, read from there instead.

- If `hard`: Return a message explaining why this issue is too complex for automated fixing.
  Include the plan and key challenges. **Do NOT create a Samurai task. Stop here.**
- If `easy` or `medium`: Proceed to Step 1b.

### Step 1b — Check human assignee (auto-fix gate)

Read `humanAssigned` from `.stored_answers/faire-fixer/<ticket_key>/difficulty.yaml`. If that file or the
`humanAssigned` field is absent (e.g. the skill was invoked directly rather than through the faire_fixer
agent), infer it from the assignee in the investigation context / intent prompt: treat it as `true` when a
real-person assignee is present (a non-empty `Assignee` / `assigneeEmail` that is not `pr-bot@faire.com` and
does not contain `bot` or `noreply`), and `false` otherwise. Only create an auto-fix PR when a human is
assigned to the ticket.

- If `humanAssigned` is `false` (the ticket is unassigned, or the assignee is a bot/automation account
  such as a blank/unknown email, `pr-bot@faire.com`, or an email/login containing `bot` or `noreply`):
  **Do NOT create a Samurai task.** Return `fixCreated: false` with a `reason` explaining the ticket has
  no human assignee. Stop here.
- If `humanAssigned` is `true`: Proceed to Step 2.

### Step 2 — Create Samurai task

Read `assigneeEmail` from `.stored_answers/faire-fixer/<ticket_key>/difficulty.yaml` (fall back to the
investigation context). Because Step 1b has confirmed a human is assigned, this is that human assignee —
they become the assignee of the PR. Do NOT substitute `pr-bot@faire.com` or any bot here; if no human were
assigned, Step 1b would already have stopped without creating a task.

Call `samurai:assign_work_to_samurai` with:

```yaml
repo: <repository>
assigneeEmail: <assigneeEmail from difficulty.yaml>
prompt: |
  Create a fix for <ticket_key>.

  <plan>

  Constraints:
  - Keep the change minimal — fix only the bug, nothing else
  - Do NOT refactor, restructure, or "improve" surrounding code
  - Do NOT add extra logging, style fixes, comments, or cleanup
  - Target the smallest possible diff that cleanly resolves the issue
  - Add simple tests to validate the fix
  - Include a clear PR title and body:
    - Title: "<ticket_key>: [brief fix description]"
    - Body: Link the ticket (https://fairewholesale.atlassian.net/browse/<ticket_key>),
            summarize root cause and fix, keep it short and concise
  - IMPORTANT: Use only "faire-fixer" and "autopilot" as PR creation/planning labels.
  - IMPORTANT: Do not add the test-trigger label "agentic-testing" during planning or scaffold PR creation. Add "agentic-testing" only after the Write PR implementation changes are committed and pushed.
```

### Step 3 — Add JIRA comment

If the Samurai task was created successfully, call `jira:comment_on_jira_issue`:

```yaml
issueKey: <ticket_key>
comment: |
  ## Automated Fix Task Created

  - **Difficulty**: <difficulty>
  - **Plan**: <plan>
  - **Samurai Task**: <task_url>

  The automated fix will be created shortly. You will be assigned to the PR when it's ready.
```

### Step 4 — Return structured output

Return the output contract fields listed below.

---

## Output Contract

| Field        | Type           | Description                            |
| ------------ | -------------- | -------------------------------------- |
| `fixCreated` | boolean        | Whether a Samurai task was created     |
| `taskUrl`    | string or null | Samurai task URL if created, else null |
| `difficulty` | string         | `easy`, `medium`, or `hard`            |
| `reason`     | string         | Explanation if not created             |

---

## Required MCP Tools

- `samurai:assign_work_to_samurai` — create the Samurai fix task
- `jira:comment_on_jira_issue` — notify assignee on the JIRA ticket
- `github-remote:search_github_code` — (optional) locate component files
