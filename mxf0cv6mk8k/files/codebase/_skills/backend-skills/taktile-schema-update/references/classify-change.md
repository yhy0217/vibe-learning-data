# Classifying a schema change

Used by `taktile-schema-update` Step 3. Two independent yes/no questions decide how big the change
really is. Answer both before picking an approach.

## Axis 1 — Is the value already reachable?

**Reachable now**: the backend already has the value sitting somewhere it can read without a new
fetch, query, or model call — another field on the same aggregate, a service call already made on
this path, a cheap derivation (a ratio, a threshold, a boolean) from data already in hand.

**Needs new computation**: nothing on this path produces the value today. It needs a new query, a
new service call, a new model/score invocation, or a new field read from a vendor response that
isn't parsed yet.

## Axis 2 — Is the field's type shared?

**Private**: exactly one flow's request class uses this type. `grep -rn "<Class>("` turns up one
flow's own files (plus its tests).

**Shared**: more than one flow's payload is built from the same class, or the same nested object
inside different flows' classes (for example a `retailer_data` object reused by a limit-increase
flow and a Faire Pay application flow, even if they're different top-level request classes with
field-for-field-equal retailer objects).

## The four quadrants

|                           | Private type                                                                                                                                                                                                                                                                          | Shared type                                                                                                                                                                                                                                                                  |
| ------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| **Reachable now**         | Trivial. Add the field, wire it from the existing value, extend the one flow's producer and its test. No sign-off needed.                                                                                                                                                             | Blast-radius change. Same edit, but it reaches every flow built from that type — run Step 5 before merging, and flag the sign-off each affected flow owner needs.                                                                                                            |
| **Needs new computation** | Add the fetch/computation in the one flow's own files first (new service call, new query, new producer method), then the field. Still no cross-flow sign-off, but say in the PR description what the new computation costs (a new query or model call on every run of this one flow). | **STOP.** Don't default to adding the computation on the shared path — that makes every flow built from the type pay its cost, including ones that never asked for the field. Propose splitting a private subtype off the shared type instead, and let the requester choose. |

## The split-off precedent

When Step 3 lands in the bottom-right quadrant, propose splitting instead of extending: a shared
interface (or a common base the existing shared class already satisfies) plus a new concrete class
for the one flow that needs the extra field, with its own fields computed on its own path, rather
than growing the one shared class every flow pays for. Every flow that only needs the common shape
keeps using the original shared class unchanged. Look for an existing interface or base for the type
in question first. If none exists, introducing one is itself a shared-type edit — name it as such
and still run Step 5 against the flows that will need to start implementing it, if any existing call
site must change to accommodate it. If only the new flow is affected, introducing the interface
alongside the existing class costs nothing for other flows and needs no sign-off.
