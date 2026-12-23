# The field contract handoff

Used by `taktile-xp-input-schema` Step 5. This is the deliverable. Produce one table covering
**every** key this flow sends, not only the new ones: a new Taktile flow needs its whole input
schema. Use these columns:

| Wire key (dotted path)         | JSON type | Nullable | Always present | Parent object   | Sensitive |
| ------------------------------ | --------- | -------- | -------------- | --------------- | --------- |
| `retailer_data.retailer_token` | string    | no       | yes            | `retailer_data` | no        |

Rules:

- Take each type from the Kotlin declaration, using the Kotlin→JSON table and the parent-object
  rules in `add-taktile-limit-increase-field` Step 5 (`networkInformationData` is nullable, so its
  keys can be missing; `storesData` is a list; vendor-report maps have no declared keys). Do not
  restate those rules from memory. Read them.
- Wire keys are snake_case. The 8 top-level keys are pinned by `LimitIncreaseTaktileClientTest`
  ("request data is a Map with the eight snake_case top-level keys"). The doc lists only the fields
  this XP's flow uses, so most keys have no row: take them from the Kotlin. Where a key has a row,
  its **Taktile input key** and **Taktile input type** cells already match (Step 2 checked them).
- **Sensitive** is `yes` or `no`: the doc's **Sensitive?** cell where the key has a row, otherwise
  the feature guide's `input-fields.md` column.
- Mark every new field that is still pending as **pending — do not add to the schema yet**.
- Tell the owner that if the parent object uses `additionalProperties: false`, the schema must be
  updated before the PR that sends the field merges.

Put the table in the PR description and in your reply to Ops. Ops pastes it into the Taktile input
schema for the flow slug in `Taktile flow slug(s)`. The flow need not exist before Eng review; if it
does not exist yet, Ops creates it from this table, and it must exist before the staging tests.
