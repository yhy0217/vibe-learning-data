---
name: fixer-accessibility
description: >
  Use when creating a Samurai task to fix a WCAG accessibility violation in the Faire codebase.
  Trigger whenever: (1) the issue type is accessibility, (2) WCAG criteria are mentioned
  (e.g. 1.1.1, 2.1.1, 4.1.2), (3) keywords like a11y, Level Access, screen reader, keyboard
  navigation, aria, focus, or contrast appear in the investigation summary, or (4) the
  difficulty is easy or medium and the issue is an accessibility bug.
  Contains Faire-specific fix patterns for keyboard navigation, decorative images, form labels,
  color contrast, focus indicators, and ARIA attributes — always consult before creating an
  accessibility fix task.
metadata:
  product_area: QUALITY_TOOLING
  id: 9a9ea052-0288-4454-8c40-f4f12ab5e5c9
  version: 1
---

# Accessibility Fixer Skill

## Self-Selection Criteria

Use this skill when the investigation summary contains any of these accessibility indicators:

**Keywords**: WCAG, accessibility, a11y, Level Access, screen reader, keyboard navigation, alt text,
aria-, focus indicator, color contrast, semantic HTML, decorative image, form label, tab index,
keyboard accessible, aria-label, aria-hidden, aria-describedby, outline, tabindex, role attribute

**Issue sources**: Level Access Platform findings, accessibility audit results, WCAG compliance
reports, screen reader testing reports

**Skip this skill** when:

- Difficulty is `hard` (explain the accessibility complexity instead, do not create a Samurai task)
- The issue has no accessibility indicators (run the fixer-generic skill from `<available_skills>` instead)

---

## Common Accessibility Fix Patterns

### 1. Keyboard Navigation (WCAG 2.1.1, 2.1.3)

**Problem**: Interactive elements not reachable via Tab key; missing keyboard event handlers.

**Fix**: Use native `<button>` elements OR add `tabindex="0"` + keyboard event handlers (`onKeyDown`
with Enter/Space support).

**Check**: Element should be focusable and operable with Enter/Space keys.

**Example ticket**: FD-309805 — Remove button not keyboard accessible.

---

### 2. Decorative Images (WCAG 1.1.1)

**Problem**: Decorative images have non-empty alt text that clutters screen readers; icons not
hidden from assistive technology.

**Fix**: Set `alt=""` for decorative images; add `aria-hidden="true"` for decorative SVGs/icons.

**Check**: Screen readers should skip purely decorative elements.

**Example ticket**: FD-308174 — Avatar image has `alt="Avatar"` instead of `alt=""`.

---

### 3. Form Labels (WCAG 1.3.1, 4.1.2, 2.5.3)

**Problem**: Form inputs missing programmatic label association; placeholder used instead of a label.

**Fix**: Use `<label for="inputId">` association OR `aria-label`/`aria-labelledby` attributes.

**Check**: Input should announce its purpose clearly to screen readers.

**Example ticket**: FD-308170 — Checkbox missing programmatically associated label.

---

### 4. Color Contrast (WCAG 1.4.3)

**Problem**: Text does not meet minimum contrast ratio requirements (4.5:1 for normal text, 3:1
for large text).

**Fix**: Adjust text or background color to meet the required ratio. Use a contrast checking tool
(e.g. WebAIM Contrast Checker) to validate.

**Check**: Verify the updated color pair passes the contrast ratio requirement.

---

### 5. Focus Indicators (WCAG 2.4.7)

**Problem**: No visible focus indicator on interactive elements; focus styles removed with
`outline: none`.

**Fix**: Add `:focus-visible` styles with a clear outline (at least 2px solid with sufficient
contrast against both the element and the page background).

**Check**: Tab through the interface to verify all interactive elements show a visible focus ring.

---

### 6. ARIA Attributes

**Problem**: Missing or incorrect ARIA roles; redundant ARIA on semantic HTML; invalid attribute
combinations.

**Fix**:

- Prefer semantic HTML (`<button>`, `<label>`, `<nav>`) over ARIA wherever possible.
- Common patterns: `aria-label`, `aria-labelledby`, `aria-describedby`, `aria-hidden`.
- Avoid adding ARIA roles that duplicate what the native element already provides.

**Check**: Validate with a screen reader or axe DevTools that no redundant or invalid ARIA remains.

---

## Fix Philosophy

- **Minimal diff only** — fix the specific WCAG violation and nothing else.
- Do NOT refactor, restructure, rename, or "improve" surrounding code.
- Do NOT add extra logging, style fixes, comments, or cleanup beyond the accessibility fix.
- Target the smallest possible change that cleanly resolves the WCAG violation.
- Prefer semantic HTML solutions over ARIA whenever possible.

---

## Samurai Task Creation Procedure

Follow these steps in order:

### Step 1 — Check difficulty

Read the `difficulty` field from the investigation context.

- If `hard`: Return a message explaining why this accessibility issue is too complex for automated
  fixing (e.g. multiple components affected, complex ARIA state machine, behavioral patterns
  requiring deep interaction testing). Include the plan and key challenges. **Do NOT create a
  Samurai task. Stop here.**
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

### Step 2 — Match the accessibility pattern

Analyze the investigation summary to identify the issue type:

- Keyboard navigation (WCAG 2.1.1 / 2.1.3)
- Decorative images (WCAG 1.1.1)
- Form labels (WCAG 1.3.1 / 4.1.2 / 2.5.3)
- Color contrast (WCAG 1.4.3)
- Focus indicators (WCAG 2.4.7)
- ARIA attributes (various)

Note the WCAG criteria and the recommended fix approach from the patterns above.

Optionally use `github-remote:search_github_code` to locate the exact component file(s) if
the investigation summary does not already identify them.

Note the `page_url` if present in the investigation summary — include it in the Samurai prompt
as `- Page URL: <url>` for additional context.

If the investigation summary references a Level Access finding or links to WCAG documentation,
include that link in the Samurai prompt and JIRA comment.

### Step 3 — Create the Samurai task

Read `assigneeEmail` from `.stored_answers/faire-fixer/<ticket_key>/difficulty.yaml` (fall back to the
investigation context). Because Step 1b has confirmed a human is assigned, this is that human assignee —
they become the assignee of the PR. Do NOT substitute `pr-bot@faire.com` or any bot here.

Call `samurai:assign_work_to_samurai` with:

```yaml
repo: <repository>
assigneeEmail: <human assigneeEmail from difficulty.yaml>
prompt: |
  Fix accessibility issue for <ticket_key>.

  **WCAG Compliance**: This is a WCAG <wcag_criteria> accessibility violation.

  **Issue Summary**:
  <investigation_summary (truncated to 500 chars if needed)>

  **Fix Approach**:
  <plan if available, otherwise pattern-based guidance:>
  - For keyboard issues: Use semantic elements or add tabindex="0" + keyboard handlers
  - For decorative images: Set alt="" or aria-hidden="true"
  - For form labels: Use <label for="id"> or aria-label/aria-labelledby
  - For contrast: Adjust colors to meet 4.5:1 or 3:1 ratio
  - For focus: Add :focus-visible styles with clear outline

  **Accessibility Guidelines**:
  - Prefer semantic HTML over ARIA attributes when possible
  - Test with keyboard navigation (Tab, Enter, Space)
  - Verify screen reader announcements if possible
  - Follow WCAG Level A requirements at minimum
  - Link to the Level Access ticket or relevant WCAG documentation if available

  **Constraints**:
  - Keep the change minimal — fix only the specific accessibility violation, nothing else
  - Do NOT refactor, restructure, or "improve" surrounding code
  - Do NOT add extra style fixes, comments, or cleanup beyond what the a11y fix requires
  - Target the smallest possible diff that cleanly resolves the WCAG violation
  - Add or update tests to verify the fix (keyboard, ARIA, etc.)
  - PR title: "<ticket_key>: Fix WCAG <wcag_criteria> accessibility issue - [brief description]"
  - PR body: Link ticket (https://fairewholesale.atlassian.net/browse/<ticket_key>),
             explain accessibility violation and fix, reference WCAG criteria
  - IMPORTANT: Use only "faire-fixer" and "autopilot" as PR creation/planning labels.
  - IMPORTANT: Do not add the test-trigger label "agentic-testing" during planning or scaffold PR creation. Add "agentic-testing" only after the Write PR implementation changes are committed and pushed.
```

### Step 4 — Add JIRA comment

If the Samurai task was created successfully, call `jira:comment_on_jira_issue`:

```yaml
issueKey: <ticket_key>
comment: |
  ## Automated Accessibility Fix Task Created

  - **Type**: WCAG Accessibility Issue (<wcag_criteria>)
  - **Difficulty**: <difficulty>
  - **Fix Approach**: <plan or pattern description>
  - **Samurai Task**: <task_url>

  The automated accessibility fix will be created shortly. The fix will focus on WCAG compliance
  and prefer semantic HTML solutions over ARIA attributes where possible.
```

### Step 5 — Return structured output

Return the output contract fields listed below.

---

## Output Contract

| Field          | Type           | Description                                                         |
| -------------- | -------------- | ------------------------------------------------------------------- |
| `fixCreated`   | boolean        | Whether a Samurai task was created                                  |
| `issueType`    | string         | Always `"accessibility"`                                            |
| `difficulty`   | string         | `easy`, `medium`, or `hard`                                         |
| `wcagCriteria` | string         | WCAG criteria (e.g. `"1.1.1"`, `"2.1.1, 4.1.2"`) or `"unspecified"` |
| `taskUrl`      | string or null | Samurai task URL if created, else null                              |
| `reason`       | string         | Explanation if not created (e.g. hard difficulty)                   |

---

## Required MCP Tools

- `samurai:assign_work_to_samurai` — create the Samurai fix task
- `jira:comment_on_jira_issue` — add WCAG context comment to the JIRA ticket
- `github-remote:search_github_code` — (optional) locate component files in the codebase
