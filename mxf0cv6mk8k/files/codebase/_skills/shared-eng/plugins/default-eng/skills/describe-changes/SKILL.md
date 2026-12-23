---
name: describe-changes
description: "Use when writing a PR description, commit message or change summary: lead with why, use Summary / Why This Change Is Needed / Related sections, and keep it clear and concise."
metadata:
  product_area: AI_TOOLS
  default_install: true
---

# Describe Changes

A guide for writing high-quality descriptions of code changes — PR descriptions, commit
messages, and change summaries.

## Core Principles

- **Focus on "why" over "what"**: Developers can read the code to understand what changed.
  What they need is context — why this change was made, what problem it solves, what
  business need it addresses.
- **Be succinct**: 2–4 sentences for the summary section. Longer is rarely better.
- **Prioritize business context**: Surface the motivation, the problem being solved, and
  the broader impact. Technical details belong in the code, not the description.
- **Link to external resources**: Jira tickets, Slack threads, Notion docs, and Google
  Docs should be referenced so reviewers can find original context.
- **Use clear, professional language**: Write for a technical audience doing a code review.
  Avoid jargon unless necessary; avoid filler phrases ("this PR adds…", "in this change…").

---

## Description Structure

### Default template (use when no repo template exists)

```markdown
## Summary

[2–4 sentences describing WHAT this PR changes — brief and clear]

## Why This Change Is Needed

[Explain the motivation, problem being solved, and business context]
[This is the most important section — focus on context and reasoning]
[Reference specific tickets, discussions, or issues if applicable]
[Derive from context sources. Do NOT invent an explanation]
[Keep it short: 2–4 sentences is enough]

## Related

- [Link to Jira ticket if found]
- [Link to Slack discussion if found]
- [Link to Notion doc if found]
- [Link to Google Doc if found]
```

### When a PR template exists

Many repos define a pull request template at one of these locations (checked in order):

1. `.github/pull_request_template.md`
2. `.github/PULL_REQUEST_TEMPLATE.md`
3. `pull_request_template.md` (repo root)
4. `PULL_REQUEST_TEMPLATE.md` (repo root)
5. `docs/pull_request_template.md`
6. `docs/PULL_REQUEST_TEMPLATE.md`
7. `.github/pull_request_template.txt`
8. `.github/PULL_REQUEST_TEMPLATE.txt`

If a template is found: use its structure and section headings. Fill in each section
with the gathered context. Preserve any required sections or formatting from the
template.

---

## Writing Guidelines

### Summary section

- Describe **what** changed — the concrete code-level change
- Keep it to 2–4 sentences
- Avoid starting with "This PR…" — just state the change directly

### Why This Change Is Needed section

- Explain **why** the change was needed — the problem, motivation, or business driver
- Derive explanations from actual context sources (Jira, Slack, Notion, human input)
- **Do not invent a "why"** if no context is available — say context was not found instead
- 2–4 sentences is sufficient; more context is better than none, but be concise

### Related section

- List links to supporting context: Jira tickets, Slack threads, Notion pages, Google Docs
- Omit this section if no external sources were found
- Format each item as a markdown link with a short label

---

## Expected Inputs

When using this skill, the following context should be gathered before writing:

| Input                             | Source                                        | Required     |
| --------------------------------- | --------------------------------------------- | ------------ |
| Code diff / changed files summary | GitHub PR API                                 | Yes          |
| Jira ticket(s)                    | Extracted from PR title/body                  | If available |
| Slack thread(s)                   | Extracted from PR title/body                  | If available |
| Notion page(s)                    | Extracted from PR title/body                  | If available |
| Google Doc(s)                     | Extracted from PR title/body                  | If available |
| Human-provided context            | Asked directly when no external context found | Fallback     |
| Repo PR template                  | Checked at standard GitHub locations          | If available |
