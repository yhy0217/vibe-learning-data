# Gathering context

Optional, but it is the difference between a workbook that reports numbers and one that
explains them. Timebox it. Run these searches in parallel with the SQL, not after.

## What to look for and where

### Slack

- `#snowflake-costs` — monthly cost reports and where cost questions land. Check for a recent
  report to avoid contradicting it, or to cite it.
- `#snowflake-alerts` — automated long-query alerts by owner.
- `#data-announcements` — tagging or policy changes that explain a step in the data.
- Search the name of any DAG that appears in the top 10 by cost. If someone has already
  diagnosed it, quote them rather than re-deriving it.
- Search for any warehouse showing a sharp step up or down. A step usually has a cause someone
  posted about.

### GitHub (`Faire/datascience`, `Faire/platform-configs`)

- Search for the top-cost DAG names. Look for merged optimisation PRs (to confirm a fix landed
  and held) and open ones (which become recommendations).
- Merged PRs often carry a "next steps" section that was never filed separately. Those are
  free, pre-scoped recommendations.
- `airflow/ci_tests/ownership/` is the authoritative owner-to-team registry.

### Notion

- Search "Snowflake cost", "retention policy", "FinOps", "warehouse". Existing policy docs are
  the right thing to cite in a recommendation: "the policy already requires this, it is not
  being enforced" lands better than proposing a new rule.
- Check for an in-flight cost pipeline redesign before recommending anything structural.

### Google Drive

- Prior versions of this workbook. Compare warehouse sizes and settings; drift is a finding.

## What to do with it

- **A confirmed fix** becomes a finding in its own right. Show the before and after from the
  data, not just the claim.
- **An open PR** that addresses a top-cost item becomes a recommendation with the work already
  scoped. Link it.
- **A "next steps" note in a merged PR** is the cheapest recommendation available.
- **An existing policy** that covers a problem you found reframes the recommendation from
  "we should do X" to "X is already policy and is not being enforced here".
- **A contract rate** confirms or challenges your derived rate. If they disagree, the account
  is probably in overage; check before annualising anything.

## What not to do

Do not let context override the data. If Slack says a fix saved $33k a year and the data shows
a step down worth $27k, report the data figure and note the discrepancy. The workbook's
credibility rests on its numbers being checkable.

Do not cite a Slack message as the source for a number that belongs in the workbook. Slack is
for the _why_; `ACCOUNT_USAGE` is for the _what_.
