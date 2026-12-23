# optional_reviews

Entries that ask for a review without blocking the merge. They have the same shape as `required_approvals`, under `reviewers` instead of `approvers`. Each reviewer key takes `members`, `author_counts_as_reviewer`, and `auto_assign`. Setting a key to `false` waives it for the files the entry matches.

An entry that has conditions beyond `files.paths` can't both ask for and waive reviewers. Split it into two.

## Examples

### Ask a team to look at changes, without blocking

```yaml
version: 2
optional_reviews:
  - reason: payments-fe is asked to look at checkout changes but doesn't block them
    reviewers:
      payments-fe:
        members:
          - github-team:payments-fe
```

### Ask only when the AI reviewer has not approved

```yaml
version: 2
optional_reviews:
  - reason: payments-fe is asked to look at risky checkout changes
    applies_when:
      not:
        ai_reviewer_approved: true
        ai_risk_is: low
    reviewers:
      payments-fe:
        members:
          - github-team:payments-fe
```
