# Named-defect catalog — worked examples by syntactic location

For each of the 8 locations in the _Named-defect inventory_ section
of `SKILL.md`, this file gives worked examples. **The catalog is
illustrative, not exhaustive** — it exists to prime pattern
recognition, not to enumerate every possible bug. When you see a
syntactic shape on a changed line, run the location-specific
trigger question, check against the patterns below, _and generalize
from them_: a defect that doesn't match a listed example but does
match the location's trigger question still belongs in the
named-defect bucket.

The defects collected here share a common shape — they are
**concrete, named, locally-grounded mismatches**: the wrong field for
the call, the wrong argument for the signature, the wrong outcome
for the default case. They are usually high-confidence findings
because grounding is just quoting the two sides of the mismatch.
Do not skip them because they look "too obvious" — obvious bugs
ship constantly, and the named-defect pass is the dedicated scan
for catching them.

## 1. Changed call sites

Trigger: a method or function call appears on a changed line.

**Wrong entity passed.** A method's signature expects one identity
type (a retailer, an account, an order) but the variable in scope
is a different identity type (a token, a user, an ID) — common in
close/cancel/reject helpers with overloads keyed to identity.

```kotlin
// signature: fun closeRejectedAccount(retailer: Retailer)
closeRejectedAccount(retailerToken)  // wrong entity — token is not a Retailer
```

**Wrong ID field for the call.** The method takes an external ID
but the caller passes the internal ID (or vice versa). Both fields
exist on the object; both are strings; the call compiles.

```kotlin
// signature: fun lookupByExternalId(externalId: String)
lookupByExternalId(account.internalId)
```

**Reordered arguments after a signature change.** A signature
changes from `(brandId, productId)` to `(productId, brandId)` and a
caller wasn't updated. Both arguments are strings, so this compiles
silently.

**Same-name arg from the wrong scope.** Two variables with the same
name exist (e.g. `request` at the outer scope and the inner scope);
the call passes the outer one when the inner one was intended.

## 2. Changed field accesses, parses, and reads

Trigger: a `.field`, `obj[key]`, JSON-parse target, or column read
appears on a changed line.

**Wrong field on a parse result.** A JSON parse extracts the wrong
field — often a semantically similar sibling like `declineCode`
vs `networkDeclineCode`, `failureCode` vs `failureMessage`,
`errorType` vs `errorCode`.

```kotlin
// network-level decline code is a separate field
val declineCode = response.failureCode  // should be response.networkDeclineCode
```

**Wrong column on a row read.** A query result is read with the
wrong column name after a schema rename, or two columns with similar
meaning exist and the wrong one is read (`updated_at` vs
`modified_at`, `email` vs `notification_email`).

**Wrong key on a map / config lookup.** A config key changed from
`order.timeout` to `orders.timeout` and one caller wasn't updated;
the new caller silently gets the default.

**Wrong field on a copy / builder.** A `.copy(field = newValue)`
copies the wrong field of two fields with similar names
(e.g. `quantity` vs `availableQuantity`), or sets the new value
on the wrong destination.

### Parser cross-reference procedure

When a changed line is a **parser field access** — i.e. it reads a
key from an unstructured JSON-like source and writes the value to a
typed destination — run this cross-reference scan in addition to the
worked-example patterns above.

**Step 1 — Identify all destination/source pairs in the parser.** For
each `destination = source.string("key")` line (or equivalent: column
reads from rows, map lookups by string key, JSON-property pulls), record
the destination variable name and the source key as a pair.

**Step 2 — Read the test fixtures that exercise this parser.** Find the
test file (often `*Test.kt`, `*ParserTest.kt`, or a fixture sibling) and
locate any JSON literal that's passed to the parser under test
(typically as a `rawResponse`, `raw`, or test-input string). Read every
key in that JSON literal — not just the ones the parser currently reads.
These fixtures are usually copied from real upstream API responses and
are the strongest available evidence of what the source schema actually
looks like.

**Step 3 — Enumerate similar-name keys.** For each destination/source
pair from step 1, check if the fixture's JSON contains a key whose name
has a **closer name-match** to the destination variable than the key
the parser is reading. Examples of suspicious patterns:

- Destination `networkDeclineCode` sourced from key `decline_code` when
  a key `network_decline_code` also exists in the fixture
- Destination `errorCode` sourced from key `error_type` when a key
  `error_code` or just `code` also exists
- Destination `customerEmail` sourced from key `email` when a key
  `customer_email` also exists
- Destination `firstName` sourced from key `name` when a key
  `first_name` also exists

The rule: if a fixture contains BOTH the key the parser reads AND a
sibling key with a name that better matches the destination, **the
parser is probably reading the wrong key.** This is high-confidence —
the fixture is the ground truth on what the upstream API returns, and
naming convention is the strongest signal for which field maps where.

**Step 4 — Check the test assertion.** If a test exists that asserts the
destination equals a specific value from the fixture, trace which JSON
key in the fixture holds that exact value. If the destination's name
implies a different key, the assertion is **locking in the wrong-field
bug** — the test passes but exercises buggy behavior. Emit a finding
that quotes the fixture key, the assertion value, and the
destination/source pair.

**Step 5 — Cross-vendor consistency.** If the parser is one of several
sibling vendors (e.g. parseStripe, parseAdyen, parsePlaid), and the
other vendor parsers have parallel destination/source pairings, check
whether the inconsistency is intentional or a mistake. **Crucially: do
not treat sibling parsers as the baseline unless their fixtures also
have only the simpler key.** A sibling parser doing
`networkDeclineCode = json.string("refusalReasonCode")` does NOT validate
`networkDeclineCode = json.string("decline_code")` in another vendor —
each vendor's correctness is determined by ITS own fixture's key set.

**Confidence anchor for this procedure.** If the fixture contains both
the read key and a closer-name-match sibling key, AND the destination
variable's name suggests the sibling, this is a **high-confidence
finding** (≥0.7). Quoting both the parser line and the fixture's two
keys is the grounding mechanism.

**Procedure-specific anti-patterns.**

- _Treating a sibling parser's destination/source pair as the baseline
  without verifying the sibling's fixture._ Each vendor's correctness
  is determined by its own fixture. A buggy parser with a
  buggy-test-fixture-assertion is still buggy, regardless of how other
  parsers in the same file look.
- _Skipping the fixture read on a parser change._ The fixture's JSON
  literal IS the documentation of the upstream API's field set. Reading
  the parser without reading the fixture is reading half the diff.

## 3. Changed branches, defaults, switch arms, and fallthroughs

Trigger: a `when`, `switch`, `if/else if/else`, ternary, or
fallthrough default appears on a changed line.

**Unmatched case incorrectly marked success.** A `when` / `switch`
over an external status maps known failures correctly but the
default branch returns SUCCESS instead of UNKNOWN/FAILED — so new
or unrecognized failures are silently treated as success.

```kotlin
val status = when (stripeStatus) {
  "succeeded" -> SUCCESS
  "failed", "canceled" -> FAILED
  else -> SUCCESS  // any unmatched status — including new failure codes — marked SUCCESS
}
```

**Missing case after an enum addition.** An enum gains a new value
and an existing `when` over the enum still covers only the old
values. The default arm swallows the new value silently.

**Inverted guard on an early return.** A refactor flipped an `if`
condition; the early-return path now triggers in the wrong
direction (e.g. returning when the value IS valid instead of when
it is NOT).

**Else branch with wrong fallthrough action.** A new branch is
added to an if/else chain but the else clause that handles "none
of the above" still does the wrong thing for the new case.

**Default branch reachable from a real failure with malformed error
metadata.** A parser-style `when` / `if` over an input has branches
for known error shapes, then a **default that returns success-like**
(`SUCCESS`, `true`, `Ok(...)`, `Result.success(...)`,
`Optional.of(...)`). The default looks defensive — "no error metadata
in the input, so treat as success" — but **a real failure can route
through the default** when the upstream serialization writes empty
or null error metadata (e.g. a null structured error serializes to
`{}` because `gson.toJson(null)` or `gson.toJson(StripeError())` with
serializeNulls off produces `{}`; or an HTTP failure body is
deserialized into a Kotlin error class whose nested error object is
null, then re-serialized).

```kotlin
fun parse(json: JsonObject, base: Record): Record {
  val error = json.getAsJsonObject("error")        // null if "error" key absent
  if (error != null) {                             // branch for shaped error
    return base.copy(errorCode = error.string("code"))
  }
  return base.copy(resultCode = "SUCCESS")         // BUG: a real failure
                                                   // whose error serialized
                                                   // to `{}` reaches here
                                                   // and is mis-labeled SUCCESS
}
```

The bug shape: "no error metadata in input" was treated as synonymous
with "real success", but they can diverge when upstream serialization
is lossy. The independent persisted-truth field (database `outcome`
column, request status code, upstream HTTP status, retry-counter)
will say FAILURE while this default writes SUCCESS — the two
fields then contradict for the same record.

Any changed default that returns a success-like value on an input
with empty / missing error metadata is at least **0.7 confidence**
when a real failure path in the surrounding code can produce such an
input. Cross-reference the persisted-truth field before trusting any
"if no error metadata, return success" default.

## 4. Changed catch / except / error handlers

Trigger: a `catch`, `except`, `rescue`, or error-callback handler
appears on a changed line.

**Swallowed Throwable returns success.** A broad `catch (Throwable)`
logs the error and falls through to a success return — so the
caller (often a batch consumer, a job runner, or a retry loop)
believes the work succeeded.

```kotlin
try { process(batch) }
catch (t: Throwable) {
  logger.warn("failed", t)
}
return BatchResult.SUCCESS  // success returned even after Throwable was caught
```

**Catch too broad, swallows a propagating exception.** A
`catch (Exception)` swallows a `CancellationException`, a
transaction-rollback exception, or a framework-level signal that
needs to propagate.

**Rethrown as the wrong type.** A specific exception is wrapped
and rethrown as a generic one (`throw RuntimeException(e)`),
breaking a caller's specific handler.

**Empty catch with no comment.** A catch block with no body and
no comment explaining why suppression is safe. If the diff
introduces or widens such a block, flag the swallow.

## 5. Values derived from changed inputs

Trigger: a changed line modifies a variable that feeds a downstream
derivation (page size, total, cursor, hash, key, count, signature).

**Page size not recomputed after limit change.** A pagination
handler computes `pageSize = min(limit, MAX)` once near the top of
the function, then later code mutates `limit` (for clamping,
adjusting for filter, etc.) without recomputing `pageSize`.

```kotlin
var limit = request.limit
val pageSize = min(limit, MAX_PAGE)  // computed before adjustment
if (request.filter != null) limit -= 1  // limit changed; pageSize still stale
```

**Hash / cache key not recomputed after key-field change.** A cache
key is built from fields A, B, C at function entry; a later branch
updates one of those fields but the key is not rebuilt before the
cache write.

**Total / sum not recomputed after item edit.** An order total is
computed once; a later branch mutates an item's price or quantity
but the total is not recalculated before persisting.

**Signature / digest stale after payload mutation.** A request
body is signed before a header is added to it, or a digest is
computed before a normalization step runs.

**Derived value stale after a fetch / query / paginate / backfill
that may return less than requested.** A function call shaped like
`fetch(requestedSize)`, `backfill(requestedSize)`, `query(limit)`,
`retrieve(count)`, or `paginate(pageSize)` may return _fewer_ items
than requested — the underlying pool can be exhausted, filters can
drop rows, the backfill source can be short. If a downstream value
was derived from the _requested_ size and is used after the call
without recomputation against the _actual_ returned size, the
derived value is stale.

```kotlin
val needed = pageSize - alreadyFetched
val leftover = pageSize - needed                  // derived from requested
val firstBatch = fetch(requestedSize = needed)    // may return ≤ needed
val secondBatch = fetch(requestedSize = leftover) // bug: leftover should be
                                                  // sized against firstBatch.size,
                                                  // not against the requested `needed`
```

The model's default mental model treats `fetch(N)` as returning
exactly N. Real fetches return ≤ N. On every changed function with
a call shaped like `fetchX(requestedSize, ...)`,
`backfillX(requestedSize, ...)`, `paginateX(pageSize, ...)`, or
`retrieveX(count, ...)`, look for a derived value sized against the
_requested_ count that is used after the call without recomputation
against the actual returned collection size.

## 6. Changed constants, literals, regex, status strings, magic numbers

Trigger: a literal value, constant, regex, enum-string, or magic
number changed on a changed line.

**Wrong unit.** A timeout literal is `5000` and the surrounding
code uses seconds (not milliseconds), or vice versa. Or a duration
is set in days where the API expects hours.

**Wrong status string after a rename.** The enum string changes
from `"PENDING"` to `"pending"` but a serialization layer enforces
case-sensitive matching downstream — the new string silently
fails round-trip.

**Off-by-one magnitude.** A batch size goes from `100` to `1000`
and downstream rate-limit math, page-allocation, or memory budget
no longer holds.

**Regex pattern silently widened or narrowed.** A regex character
class is changed (`[a-z]` → `[a-z0-9]`, or `.+` → `.*`) and the
validator now accepts inputs it shouldn't, or rejects inputs it
should accept.

**Wrong constant referenced.** A reference like
`Constants.MAX_RETRIES` was changed to `Constants.MAX_ATTEMPTS`
but those constants have different values, or one is unset.

## 7. Changed return statements

Trigger: a `return` statement appears on a changed line.

**Returns the wrong field of the right object.** A function meant
to return an ID returns the object itself (caller may compile if
the caller only uses `.id`), or returns the wrong field
(`.id` vs `.externalId`, `.email` vs `.username`).

```kotlin
// function meant to return the external ID for downstream lookup
return account  // should be account.externalId
```

**Returns the unsaved entity instead of the saved one.** After a
write that mutates server-generated fields (PK, timestamps,
sequence numbers), the function returns the pre-save entity, so
callers see null/zero in those fields.

**Returns null instead of empty.** A function whose callers
iterate the result returns null on a path that previously returned
an empty list, breaking callers that loop without a null guard.

**Returns success on a failure path.** An error branch returns
`Result.success(default)` instead of `Result.failure(...)`, or
returns `Optional.empty()` instead of throwing on a hard error.

## 8. Changed predicates and boolean expressions

Trigger: a boolean expression, comparison, or guard appears on a
changed line.

**Flipped operator after a refactor.** An `if (status != ACTIVE)`
was "simplified" to `if (status == ACTIVE)` but the guarded block
still assumes the original direction.

**Wrong field in the comparison.** A check that should compare
`order.retailerId` to `currentUser.retailerId` instead compares
`order.id` to `currentUser.retailerId` — both are strings, the
comparison compiles, the check is meaningless.

**Comparing fields of different types / scales.** The comparison
is between a millisecond timestamp and a second timestamp, or a
cents amount and a dollars amount.

**Missing null / empty guard in the new branch.** An added
predicate checks `list.isNotEmpty()` but the original chain
implicitly assumed non-null; now `list` can be null and the
`isNotEmpty()` call throws.

**Boolean precedence without parens.** `a && b || c` where the
intent was `a && (b || c)` — common in newly added composite
guards.
