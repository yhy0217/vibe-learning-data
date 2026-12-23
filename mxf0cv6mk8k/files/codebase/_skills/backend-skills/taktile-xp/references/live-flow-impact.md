# Live-flow impact: who else a shared-field change reaches

Use this whenever a change adds, removes, renames or retypes a field in an object Taktile already
receives: an object in the request this XP reuses (for example `retailer_data`), or one of the
shared IDV objects. The backend builds that object once, so the change reaches every flow sent the
same object, not only this XP's flow. Ops then has to update those flows' input schemas, or some of
them will fail.

The code and the feature guide say which flows the backend sends the object to. The Taktile
connector says what those flows look like live: which version is serving, whether its input schema
has the object, whether the object rejects keys it doesn't list, and whether the field is already
there.

## Rules

- **Read only.** MUST NOT call any Taktile tool that writes (`flows__put_schema`,
  `flows__edit_node`, `flows__update_flow`, `flows__create_flow_version`, or anything else that
  creates, edits, publishes, runs or deletes). Ops updates their flows themselves.
- Check only live flows: versions that take live traffic. A draft or a published version with 0% of
  traffic is not live.
- Without the Taktile connector (prerequisite check 6), use the fallback at the end. Don't ask Ops
  to look the flows up.

## Steps

1. **Which flows the backend sends the object to.** Take the limit-increase flow slugs from the
   catalog's `xp-registry.md`. For a shared IDV object, also take every flow in `input-fields.md`
   ("Other Taktile flows that send the same objects"). A new retailer field always includes the Faire
   Pay application flow: it sends its own retailer type, but that type is kept field-for-field equal
   to the shared one, so the new key reaches Faire Pay's flow too.
2. **Find each flow.** Use `flows__list_flows` with `search` set to the slug. The flows in
   `input-fields.md` have no slug in the catalog, so search by name instead (for example "Faire Pay",
   "Creditsafe", "IDV"). Page with `next_skip` until it is null. If a search finds no flow, or more
   than one that could be it, list it as `Unknown — <flow owner>` rather than guess.
3. **Find its live version.** Use `flows__read_live_traffic`, and take each version in `serving`
   with a percentage above 0. If nothing is serving, the flow isn't live; say so and skip it.
4. **Read its input schema.** Use `flows__read_flow_version` with `shallow: false`, because a
   shallow read leaves out the schemas. Live flows are large, so the result is usually saved to a
   file. Read `.input_schema` from that file with `jq`, never the whole graph. When more than a
   couple of flows need reading, do steps 2–4 in a subagent and have it return only the table
   below.
5. **Check the object.** Under `.input_schema.properties.<object>`:
   - Is the object there? If it isn't, the flow doesn't read it and isn't affected.
   - Is `additionalProperties` set to `false`? Then the schema rejects keys it doesn't list, so the
     flow must add the new field before the backend change deploys.
   - Is the field already in its `properties`?
6. **Other flows with the same object name** (optional, when it's cheap): a live flow outside
   step 1 whose schema has the same top-level key. Don't count it as affected. List it separately
   as "same object name; Eng to confirm which backend request feeds it".

## What to tell Ops

One table, then one sentence on what has to happen before go-live:

| Flow   | Live version     | Reads `<object>`? | Rejects unknown keys? | Field already there? | Before this goes live                      |
| ------ | ---------------- | ----------------- | --------------------- | -------------------- | ------------------------------------------ |
| <name> | <version> (100%) | yes               | yes                   | no                   | Add `<object>.<field>` to its input schema |

For example: "Adding `is_blacklisted` to `retailer_data` changes what these 3 live flows receive.
Two of them reject keys they don't list, so add the field to their input schemas before this goes
live, or their decisions fail from the deploy until you do. Are you OK going ahead?"

Removing, renaming or retyping a field breaks every flow that reads it, whatever
`additionalProperties` says. Say which nodes read it when the schema shows that, and otherwise say
the flow owner has to check.

## Fallback without the connector

List the flows from step 1 by name. Record under **Open questions & risks**, as
`Unknown — <flow owner>` for each one, that its input schema must accept the new key before the
backend change deploys, or its requests fail from the deploy until it is updated. Say once that
connecting Taktile would let Claude check this itself (prerequisites, fix 6).
