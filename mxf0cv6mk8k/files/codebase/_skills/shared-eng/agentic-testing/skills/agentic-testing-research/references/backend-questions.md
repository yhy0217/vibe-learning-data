# Backend questions

Used by [PR research](pr.md) for three questions only the backend
can answer: what a backend anchor in the diff does ("Backend anchor investigation"), which entity
states a server-computed field can and cannot hold, and whether the server ever sends a response
shape the changed UI needs (both in "Full entity-state-gate enumeration"). Answer each one by
searching and reading the backend checkout.

## Where the backend is

`Faire/backend` is part of the factory, cloned at `<workspace_root>/backend`. Run every search
below from there. Read only what each question needs, and record only its answer: the fields below,
with `file:line` evidence, never raw backend source.

## Backend anchor

`<anchor>` is the exact symbol, route string, or proto message name found in the diff.

1. Locate the file that defines or handles this endpoint, mutation, or proto message.
2. Read the full handler or resolver function, not just the lines that look diff-adjacent.
3. Read sibling files in the same package or module that operate on the same request object or
   entity, looking for validation rules, conditional branches, error codes, or side effects (fraud
   checks, async event emission, feature-flag gates) that are not visible from the app diff.
4. Check for existing backend tests covering this handler, and note what they already assert.
5. For each validation rule, hidden branch, and error code you found, state the exact app input,
   form field, or user action that would trigger it, if you can identify one from the diff or the app
   code that calls this anchor. Set `feTrigger` to `null` if no such path exists: never guess one.

Record one `backend_investigation.findings` entry:

```json
{
  "anchor": "<anchor>",
  "handlerFile": "<path>",
  "validationRules": [
    { "description": "...", "feTrigger": "<app input or action, or null>" }
  ],
  "errorCodes": [
    { "code": "...", "feTrigger": "<app input or action, or null>" }
  ],
  "hiddenBranches": [
    { "description": "...", "feTrigger": "<app input or action, or null>" }
  ],
  "existingBackendTests": ["short description of what's already covered"]
}
```

## Lifecycle constraint

`<field>` is the response or proto field the gate reads, and `<value>` the value that shows the
changed component.

1. Locate where the backend computes `<field>` for the client response.
2. State the entity state that produces `<value>` (a lifecycle stage, a payment term, a membership)
   in one plain-English sentence, the way a QA would describe the fixture.
3. State the entity states under which `<field>` cannot be `<value>`, especially later or earlier
   lifecycle stages (shipped, delivered, returned, expired, cancelled), one short phrase each. Only
   states the code rules out; never list states you merely did not see.

The answer:

```json
{
  "field": "<field>",
  "server_condition": "<entity state that produces the value>",
  "incompatible_with": [
    "<entity state under which the field cannot hold the value>"
  ],
  "evidence": "<file:line>"
}
```

## Response shape

`<shape>` is the combination the changed UI needs, in proto terms ("a `RefinementSection` whose
`singleSelect.selectConfig.searchConfig` is set"), and `<surface>` the endpoint or screen that
returns it ("`/api/v3/layout/search-refinements` on retailer search results").

1. Find every place that constructs the outermost message or field in `<shape>`. List all of them,
   not the first one found.
2. For each, follow every input that decides the shape (a flag, a parameter, a list) back to every
   call site that sets it. A class that only forwards a value is not the answer; its callers are. A
   parameter left at its default counts as set to the default.
3. For each call site, say whether it can produce `<shape>`, and if only under a condition, name it
   (a backend setting, a request field, an entity state) in one plain-English phrase.
4. If that condition is an entity state, state the entity states under which `<shape>` cannot be
   returned, especially later or earlier lifecycle stages, one short phrase each. Only states the
   code rules out; never list states you merely did not see. Otherwise the list is empty.

The verdict is `emitted` only with a call site that produces the shape, `never_emitted` only after
step 2 covered every call site, and `unknown` otherwise. The answer:

```json
{
  "shape": "<shape>",
  "verdict": "emitted | never_emitted | unknown",
  "condition": "<plain-English condition under which it is emitted, or null>",
  "incompatible_with": [
    "<only when the condition is an entity state: a state under which the shape cannot be returned>"
  ],
  "producers": [
    { "file_line": "<file:line>", "emits": true, "why": "<short phrase>" }
  ],
  "evidence": "<the search or path that enumerated the producers, with its hit count>"
}
```

## Failure handling

If the backend checkout is missing or unreadable, or a question can't be answered from it, leave that
question's fields out and add one `blocked_notes` line naming what wasn't checked.
