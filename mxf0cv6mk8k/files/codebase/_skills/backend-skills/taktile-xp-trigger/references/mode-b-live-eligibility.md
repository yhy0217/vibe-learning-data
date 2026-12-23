# Mode B: changing eligibility on a live XP

Used by `taktile-xp-trigger` Step 5.

1. Confirm the live-XP gate in the shared contract: a `Change log` row dated today that names
   **Who's included** and has **Reviewed by** filled. The **Who's included** rules table (its filled
   rows, not placeholder rows) must already show the new rules. A changed rule that is 🔴 (`evaluator.md`
   2a) is built only as the section's **Proposed approach** describes it; if the approach does not
   say, STOP and ask Ops and Eng to settle it in the doc.
2. If the evaluator is shared by two XPs (`evaluator.md` 2b, rung 1), STOP: splitting it is a design
   question for Ops and Eng to settle in the doc. If the XP's fetcher takes
   `signUpProbabilityOfDefault` (**passed in**), the evaluator must keep returning it; a change that
   removes the last sign-up model rule changes the fetcher too, so STOP and say it needs
   `taktile-xp-input-schema` as well.
3. Edit only the XP's evaluator file and its test class. New rules follow `evaluator.md` 2b, rung 3. A removed
   rule takes its test cases with it. A threshold change edits one constant and its boundary tests.
4. Tell Ops plainly that this changes who enters a running experiment, so the DS partner (and any
   S&O partners) should know the date for the analysis.
