# Revise mode and change mode

## Revise mode (`Draft`, `Ops/DS/S&O review`, `Eng review`)

Never run revise mode on a doc at `Approved` or later, even to apply a review comment: once Eng has
approved, every design edit goes through change mode below, and anything else goes in **Engineering
notes** or a **Change log** row.

1. Fetch the doc with discussions, then fetch every unresolved comment thread on all blocks. If
   there are none, say so and ask Ops what they want changed — reviewers often give feedback in
   Slack or a meeting rather than in comments. Treat their answer as a list of change requests.
2. Sort each comment thread into one of:

   | Kind                                | What to do                                                                                       |
   | ----------------------------------- | ------------------------------------------------------------------------------------------------ |
   | Change request                      | Make the smallest edit to the block it is anchored on                                            |
   | Question for Ops                    | Ask Ops in chat; edit only once they answer                                                      |
   | Question you can answer             | Answer it in that section's **Proposed approach** (or Engineering notes), citing code or catalog |
   | Design discussion between Ops / Eng | Update the **Proposed approach** only once the thread shows what they agreed; otherwise leave it |
   | Already addressed / chat            | Nothing                                                                                          |

3. Show Ops the sorted list and the planned edits; edit on their yes. A change to a 🙋 box, or to
   any text Ops typed, is proposed as new wording for Ops to approve, never rewritten silently.
4. If a change moves a part's class, update its **Reuse** cell and approach sentence in **Approach
   at a glance**, and the `Overall classification` property. If a part became 🔴, write its
   recommended approach and alternatives (`net-new-proposals.md`).
5. Sweep for stale copies. A changed name, rule or class is usually repeated elsewhere: the part's
   **Approach at a glance** row, **Open questions & risks**, other sections' approaches, and
   **Engineering notes**. Search the fresh fetch for the old wording and fix every copy you wrote.
   Rollout & monitoring's staging cases come from **Who's included** and the outcomes, so a change
   to either means re-proposing the affected cases there; a changed output or node name moves its
   **Data in Snowflake** row. If a 🙋 box now contradicts the doc (for example a retailer Ops asked
   to try in staging whom the XP no longer covers), don't edit it: say so in that section's approach
   and tell Ops.
6. Do not reply to, resolve or delete comments. End by listing, per thread, what was done, so the
   authors can resolve them.
7. Leave `Status` unchanged, except moving `Draft` → `Ops/DS/S&O review` on the Ops DRI's say-so.

## Change mode (`Approved`, `Building`, `Live`)

The doc stays the description of how the XP behaves, so the change is recorded before it is built.
This is the only way a **Proposed approach** changes after approval, and only after step 2's Change
log row exists; Eng re-reviews the change by filling that row's **Reviewed by**. Something that
records what was done rather than changing the design (a staging test script, overrides used,
monitoring coverage, a link) is not a design change: it goes in **Engineering notes** or a Change log
row, and no **Proposed approach** is touched.

1. Ask what should change, in business terms, and why.
2. Add a row to the **Change log** table **first**: today's date, the change in plain language,
   sections touched (by title), **PR** blank, **Reviewed by** blank. Insert it as a new row under
   the header; replace the template's `…` row if it is still there.
3. Classify the change alone with discover's rules. A ramp or flag flip is not a change-mode job —
   send it to `taktile-xp-go-live`.
4. Update only the touched sections so they describe the new behaviour — Ops' approved wording in
   🙋 boxes, the approach and tables otherwise — and the touched rows of **Approach at a glance**.
   Keep the old value visible in the change-log row ("raise min sales from \$50k to \$100k").
5. Tell Ops the next step: 🔴 → Eng works through the changed approach with Ops in the doc, then
   fills **Reviewed by**; 🟢 / 🟡 → Eng fills **Reviewed by**. Either way, the build follows once
   that is filled.
6. Never change `Status`.
