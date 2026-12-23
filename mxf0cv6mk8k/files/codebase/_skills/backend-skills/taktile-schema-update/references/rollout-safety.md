# Rollout safety: old and new versions running side by side

Used by `taktile-schema-update` Step 4b. Applies to every change, shared type or private.

Three things deploy independently: the backend (a rolling deploy, so old and new pods both serve
requests for minutes, and a rollback brings the old version back), the flow's Taktile input schema,
and the flow's rules. At any moment any combination of them can be live. A change is safe only if
every combination below works.

| State that can be live                             | What Taktile receives                                                         | Safe only if                                                                                         |
| -------------------------------------------------- | ----------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------- |
| Schema updated, backend not yet deployed           | Payloads without the new key                                                  | The key is not `required` and every rule reading it has a fallback                                   |
| Backend mid-deploy                                 | Some requests with the key, some without, to the same flow in the same minute | Same as above, and the rule decides sensibly for both                                                |
| Backend deployed, schema not yet updated           | A key the schema doesn't list                                                 | The parent object does not set `additionalProperties: false`; otherwise the schema must change first |
| A rule reads the field before the backend sends it | Payloads without the key                                                      | The rule has a fallback for missing and for `null`                                                   |
| Backend rolled back                                | The key stops being sent                                                      | The fallback stays in place for as long as any rule reads the field                                  |
| Backtest or replay of an older payload             | Payloads without the key                                                      | Same fallback                                                                                        |

## Kotlin side

- **A key can be missing from old versions, not from the new one.** New code always serializes the
  property (`serializeNulls()` is on), so a non-null type is fine for a value that is always
  computable. Make it nullable when the value can't always be derived.
- **Never send a real-looking answer for "unknown".** If deriving the value can fail or time out,
  send `null`, not `false` or `0`. Whether a failure should send `null` or fail the whole request is
  the requester's call; ask, and say which rule reads it.
- **A new derivation must not be able to break the existing decision path** unless the requester
  has chosen that. A new query or call on the trigger path gets the same timeout and failure
  handling as its neighbours.
- **If the class is also deserialized anywhere** (a job or event payload, a stored row, a replayed
  request — grep the class outside the trigger path), old data will be read by new code and the
  reverse. Gson does not reliably apply Kotlin default values, so make the property nullable and
  handle `null` where it is read. Load `backwards-compat-review` for anything serialized.

## Taktile schema side (handed to a human in the field contract)

- Add the new property as **optional**: not in `required`; the JSON type allows `null` when the
  Kotlin type is nullable.
- Every rule, node or expression that reads it handles **missing and `null`**, with a stated
  fallback chosen so the flow decides exactly as it did before the field existed. Write that
  fallback in the contract's "Fallback when absent" column.
- Do not make the field `required`, and do not tighten its type, in the same change. Tighten only
  after every deployed version and every replay you care about sends it, which is usually never.

## Order for adding a field

1. **Schema first**: add the optional property, and the fallback in any node that will read it.
   This is safe with the backend not sending it yet. If the parent has
   `additionalProperties: false`, this step must finish before step 2.
2. **Deploy the backend.** Mixed old and new pods are safe because of step 1.
3. **Verify it arrives**: check recent requests or decision data for the flow (read-only, through
   the Taktile connector or Datadog) show the key populated. Say what you checked.
4. **Then publish the rules that act on it.**

State this order in the hand-back and in the PR description. A PR that can merge only after step 1
is a draft until the schema owner confirms it.

## Order for removing, renaming or retyping

Never one step. A rename or retype is an add of a new key followed by a removal of the old one.

1. Add the new key by the order above, if there is one.
2. Move every rule off the old key, and confirm no live flow still reads it.
3. If the old key is `required` in the schema, relax that first.
4. Stop sending the old key (backend deploy).
5. Wait until that backend version is stable and can no longer be rolled back to the old one. A
   rollback brings the old key back, and a schema that already dropped it and sets
   `additionalProperties: false` would reject those requests.
6. Only then drop the old key from the schema.

## STOP when

- **No safe fallback exists.** A rule can't behave correctly when the field is missing or `null`.
  Do not make the field `required` to force it. Ask the requester how to gate the rule: a setting
  or XP flag on the rule side, or "no rule reads it until step 3 shows it arriving everywhere".
- **The schema owner insists on `required`** before the backend sends the field everywhere. Say
  that this breaks requests during every deploy and rollback, and hand it back.
