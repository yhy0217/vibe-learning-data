# LLM grouping

Every judgement in the Group stage decides whether one code fix would plausibly repair both
failures. A wrong merge files one ticket and hides any second defect inside it, and a missed merge
costs a reviewer one extra look, so when unsure, keep failures apart.

## Reading a failure

A candidate's `notes` hold the check's evidence, the executor's review and the scenario's
observations. Its `surface`, when present, is the page or screen Execute recorded when it judged
the check, and its signature, when it has one, sits in `signatures`. Read the failure from the
first failing check: what the user did, what was stored or shown, and how it differed from the
expected outcome.

One check can report more than one independent failure. A failure is independent when it would still
happen with the earlier one fixed. List every independent failure a check reports, in the order the
note reports them, since the check can share a root cause through any of them.

A failure the note calls minor, or mentions in passing beside the failure its step is about, is a
side remark. List it, but a side remark never forms a group or places a check in one, since grouping
on it would hide the check's main failure behind a smaller one.

When comparing failures, ignore text that says nothing about the cause:

- Success messages and status words the app shows after every action.
- Status prefixes and boilerplate the executor repeats across notes.
- Setup steps that many tests share.
- Downstream effects of an earlier failure: symptoms that would disappear if that failure were
  fixed. The failure that caused them decides the group.
- The page's language. Notes in different languages can describe the same failure.

## Blocked product symptoms

A blocked scenario describes a product symptom when its notes report the app doing something wrong
after a step succeeded. Missing test data, account state or configuration is setup, even when the
note calls it a bug.

## Proposals

For one order of a bucket, read the members in that order and return a list of groups covering
every member exactly once, each with a `defect` and its `members` as `<scenario_id>#<check_id>`
references. A member that shares a defect with no one forms a group of its own.

Read every existing product group's defect, under `defects`, first. A member whose failure matches
one of them forms a group of its own in every order, even when another member matches the same
group, so assignment places both in the existing group instead of a second group for the same
defect.

- Two members share a group only when the same stored field or component misbehaves in the same
  way. A shared page, feature or word is not enough.
- A member with several independent failures goes with the members that share one of them that
  is not a side remark. When two groups each share one, it goes with the group sharing its
  earliest independent failure.
- Name the defect at the level a fix would touch, the field or component and what goes wrong with
  it, never a generic symptom such as "Value doesn't persist".
- Each order is a separate pass. Do not look at another order's result before finishing this one.

## Assignment

Show the check and every product group with its `defect` and one or two members' notes. Pick the
group whose defect matches any one of the check's independent failures other than side remarks,
choosing between two groups as Proposals says, or `null` when none matches. A check whose first failure stands alone
can still belong to a group through its second. Read the groups in the order given and decide from
the content, so the same check gets the same answer in either order.

## Verification

For one member of a group, read the group's `defect`, which the stage names before verification,
and the other members' notes, then answer `keep` when one fix would plausibly repair one of this
member's independent failures other than side remarks along with the rest, and `split` otherwise.
The second verdict reads the other members in reverse order and is judged afresh. A member whose
evidence contradicts the defect, such as a value that was stored correctly in a group
about values that are not stored, is `split`.

## Defects

Write each `defect` as one English sentence of at most 200 characters that names the field or
component and what goes wrong with it. Leave out test ids, scenario titles and the word "bug". A
group formed by `link` or `signature` gets the defect its members share; a `single` check gets its
own.
