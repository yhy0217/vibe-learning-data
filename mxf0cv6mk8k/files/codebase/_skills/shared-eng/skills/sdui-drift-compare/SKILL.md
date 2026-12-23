---
name: sdui-drift-compare
description: >
  Compare one SDUI component's canonical key list against its registered client specs, then publish
  the drift report as a new Notion page. Reports contract and cross-client divergence plus separate
  spec-quality issues. Use for drift audits and current-state checks. Step 3 of the SDUI drift audit.
metadata:
  product_area: AI_TOOLS
  id: 254457dc-f624-459b-9d38-b532e8ab9ff4
  version: 4
---

# SDUI Drift Compare

Read `sdui-drift-rules` first. Act only as **Compare**: read specs, never source files. Remain
stateless and do not classify findings as known, accepted or new.

## 1. Gather and partition

Read the complete key list and every available client spec. Stop if the key list is missing or
incomplete; missing specs are allowed but must be named.

Partition before comparison:

- Unregistered or legacy-only platform: emit one `Scope` finding and exclude it from per-key
  comparison.
- Web surface limits: record the registered surfaces, not missing coverage.
- `composition` keys: exclude.
- `deprecated` keys: exclude from contract comparison. Report a client that still renders one, since
  that is live behavior on a retired field, but never emit `Absent` or `Narrowed` against them.
- `envelope` keys: compare separately as framework findings.

## 2. Compare each client with the contract

For every key in each registered client spec:

- Missing field → `Absent`.
- Incomplete closed or open value space → `Narrowed`.

`Unrendered` is a per-key verdict across clients, not a per-client one: after the per-client pass,
emit one `Unrendered` finding for each key that every registered client reports as `model only`.

Require per-breakpoint evidence for responsive keys; flat answers are spec-quality issues.

## 3. Compare the clients with each other

Where two clients both establish coverage for a key and describe different outcomes, emit
`Disagreement`. Compare outcomes only where both established coverage — one client's `no` against
another's `yes` is already an `Absent` finding from Step 2, not a disagreement.

Treat wording or state-name differences with matching outcomes as `Verify`, not `Disagreement`.

## 4. Validate absences

Before emitting `Absent` or `Narrowed`, require the upstream spec to name and run a query that
would have found coverage. If the evidence is missing or ambiguous, emit `Verify` instead.

Preserve uncertainty in wording: say "not found in the iOS spec," not "iOS does not implement it."

Check each claim against the files and SHA the spec read. Sparse reads cap confidence.

## 5. Write the comparison

Open with:

- Keys checked and specs read.
- Registered and unregistered platforms.
- Files read and freshness per client.
- A group-by-client finding matrix; use `—` for unregistered platforms.

Then group findings by `Group` in this order:

1. **Disagreement.**
2. **One block per client.**
3. **All clients.**
4. **Verify.**

Place `Scope` and envelope findings in separate sections. Never duplicate one finding under
multiple clients.

Every line must stand alone:

```text
{client} | {key} | {type} | {outcome}
```

Name the affected client within the first words and report all denominators.

## 6. Report spec quality separately

Group defects by skill and rule, not by row. Check for:

- Keys that differ from the canonical list or values split into keys.
- Mechanism language, measurements or outcomes that merely restate keys.
- Flat responsive answers.
- Missing sections.
- `no` columns for unregistered platforms.
- Coverage claimed beyond the files read.
- `model only` counted as coverage.

When uncertain whether drift is real or caused by a bad spec, report both the finding and the
quality issue. Never edit a skill.

## 7. Publish the report

Create one new page in the SDUI Drift Artifacts Notion database, with the title, `Component`,
`Type`, `Date` and `Layer` values `sdui-drift-rules` specifies. Do not paste the report into the
conversation instead.

The page body carries, in order:

1. The comparison from step 5.
2. The spec-quality report from step 6.
3. `Sources read` — every spec and key list read, with its exact ref or SHA.
4. `Not covered` — platforms unread, specs missing and anything deliberately skipped.

Create the page once and confirm it, then return its URL. Never edit or supersede an earlier
report; the database is append-only, so a later audit replaces it by being newer.

If the database cannot be reached or the write fails, return the full report to the caller and say
plainly that it was not published. Do not retry blindly, and do not drop findings because they had
nowhere to land.

## Out of scope

Do not read proto or client sources; decide status; or recommend fixes.

There is no design leg and no enrichment comparison. Client state the contract does not explain is
not a finding, and a spec that omits it is complete.
