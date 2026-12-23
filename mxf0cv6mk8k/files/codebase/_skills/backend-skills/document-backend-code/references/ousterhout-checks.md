# Ousterhout Documentation Checks

Concrete checks the `document-backend-code` skill applies to every in-scope
symbol. Each check has four parts:

1. **Signal** — the concrete code pattern that triggers the check.
2. **Why it matters** — the underlying principle from _A Philosophy of
   Software Design_ the check is grounded in.
3. **Interview question template** — the question the skill asks the author
   when this check fires for a given symbol.
4. **Suggestion bucket** — where the resulting suggestion lands: KDoc (A),
   inline comment (B), method rename (C), or informational only.

The checks are ordered so that the cheapest, most-frequent checks run first.

---

## Central principle

> **Method names describe the _what_. KDoc describes the _why_.**

A method's name should communicate the outcome the caller cares about, at the
caller's level of abstraction. KDoc on the method should communicate the
contract that the name cannot carry: preconditions, invariants, side effects,
alternatives considered, and consequences of violation. A reader should be
able to use the method correctly from the name alone, and understand it
correctly from the KDoc.

When the rename alone expresses the outcome and no contract beyond the name
applies, the bucket-C rename is the only suggestion generated for that gap.

---

## Check 1 — `COMMENT_RESTATES_CODE`

**Signal**: a comment that paraphrases the line(s) below it without adding
information.

```kotlin
// loop over orders
orders.forEach { ... }
```

**Why it matters**: redundant comments add noise without raising the
information density. Worse, they decay as code evolves and become misleading.

**Interview question template**:
`[Gn] The comment "<text>" appears to restate the code below it. Does it capture intent the code itself cannot express? If yes, what intent?`

**Suggestion bucket**:

- If the author identifies hidden intent → **B (inline comment)**, revised to
  capture only the intent.
- If the comment carries no extra information → **B (inline comment)**, with
  the proposed change being deletion.

---

## Check 2 — `METHOD_NAME_DESCRIBES_MECHANICS`

**Signal**: a method name that describes the data structure being touched, the
control flow, or a generic verb ("process", "handle", "do", "run", "execute"
combined with a noun that names a type rather than a purpose). Examples:
`processList`, `handleData`, `doWork`, `runStep2`, `iterateOrders`,
`buildMap`.

**Why it matters**: the name is the caller's primary interface. A name that
describes mechanics forces the caller to read the body to understand the
purpose. A name that describes purpose lets the caller stop at the signature.

**Interview question template**:
`[Gn] What outcome does "<currentName>" produce for the caller? Phrase your answer as the result the caller wants, not the steps the method performs.`

**Suggestion bucket**: **C (method rename)**. The proposed new name uses the
author's answer to the interview question. The skill keeps the rename
separate from KDoc so the docs commit and rename commit stay independent.

---

## Check 3 — `MISSING_KDOC_ON_PUBLIC_OR_INTERNAL_SYMBOL`

**Signal**: a `class`, `interface`, `object`, function, or property declared
`public`, `internal`, or with no visibility modifier (Kotlin defaults to
public), with no preceding KDoc block.

**Internal symbols are in scope.** This codebase commonly uses `internal` to
encapsulate logic that should be reachable across files within a module but
not across modules. Lint-level public-doc requirements skip these symbols, but
the documentation value is the same — internal classes still encode contracts
that downstream callers rely on.

**Why it matters**: KDoc on a class or function communicates the contract
without requiring the caller to read the implementation. Skipping internal
symbols leaves a documentation gap exactly where the most subtle invariants
tend to live.

**Interview question template**:
`[Gn] What is "<symbol>" for? Capture (1) the purpose at the caller's level of abstraction, (2) any contract the caller must respect, and (3) the consequence of misuse. Two or three sentences.`

**Suggestion bucket**: **A (KDoc)**.

---

## Check 4 — `UNSTATED_PRECONDITION_OR_INVARIANT`

**Signal**: any of the following appear in the symbol's body without a
matching note in its KDoc:

- `requireNotNull(x)` — caller must pass a non-null `x`.
- `requireRequestNotNull(x)` — RPC request field `x` must be non-null.
- `require(condition) { ... }` — caller-side precondition.
- `check(condition) { ... }` — internal invariant the caller indirectly relies on.
- An assumption baked into the code without enforcement (e.g. "list is sorted
  before this point", "called within a transaction", "id is non-zero").

**Misuse signal**: `requireRequestNotNull` is for HTTP/RPC endpoint request
validation specifically; `requireNotNull` is for general code. When the wrong
helper is being applied (e.g. `requireRequestNotNull` outside an RPC endpoint,
or `requireNotNull` on an RPC request field), the bucket-A suggestion captures
the precondition in KDoc and includes a one-line note recommending the correct
helper. Substituting the helper call in source is left to the author as a
follow-up.

**Why it matters**: a runtime check enforces an invariant. The KDoc explains
**why** the invariant exists. The runtime check is mute — it tells the
caller _what_ failed, never _why_ the constraint exists or how to avoid
hitting it.

**Interview question template**:
`[Gn] "<symbol>" enforces "<precondition>" via <require/check call>. What does the caller need to guarantee for this to succeed, and what is the consequence of violation? Why does this constraint exist (what would break without it)?`

**Suggestion bucket**: **A (KDoc)**, added as a `@throws` block or as a
dedicated paragraph in the symbol's KDoc.

---

## Check 5a — `INTERFACE_KDOC_LEAKS_IMPLEMENTATION`

**Signal**: KDoc on a class, interface, or public/internal method that names
a specific internal data structure, references a private helper, or describes
how the work is done rather than what the contract is.

**Why it matters**: KDoc at the interface level lets the caller ignore the
implementation. Leaking implementation pulls private concerns into the
caller's mental model and turns the KDoc into noise that decays with every
implementation change.

**Interview question template**:
`[Gn] The KDoc on "<symbol>" mentions "<implementation detail>". Does the caller need to know that detail to use this symbol correctly? If yes, what is the underlying contract the caller must respect? If no, what is the contract the KDoc should describe instead?`

**Suggestion bucket**: **A (KDoc)**, revised to describe the contract using
the author's answer; the implementation detail is dropped.

---

## Check 5b — `IMPLEMENTATION_COMMENT_RESTATES_CONTRACT`

**Signal**: a comment inside a method body that paraphrases the contract
already stated in the symbol's KDoc (e.g. an inline comment restating that
the input must be non-null, when the KDoc already says so).

**Why it matters**: the contract belongs in one place — the symbol's KDoc —
so the caller and the implementer see one source of truth. Repeating it
inside the body adds noise and creates two places that have to stay in sync
as the contract evolves.

**Interview question template**:
`[Gn] The inline comment "<text>" inside "<symbol>" restates "<contract excerpt>" from the symbol's KDoc. Does the comment add an implementation detail not covered by the KDoc? If yes, what implementation choice does it explain? If no, the comment can be removed.`

**Suggestion bucket**: **B (inline comment)**.

- If the author identifies an implementation detail → the comment is rewritten
  to capture that detail only.
- If no implementation detail exists → the comment is removed.

---

## Check 6 — `UNSTATED_WHY_THIS_DESIGN`

**Signal**: a non-obvious design choice in the body of a symbol, with no
inline comment explaining the choice. Examples:

- An unusual data structure (e.g. `LinkedHashMap` chosen for ordering
  guarantees, or `CopyOnWriteArrayList` chosen for read-heavy access).
- A surprising ordering of operations (e.g. validation after a write).
- A defensive copy of a parameter or return value.
- A specific exception caught and swallowed.
- A magic number or threshold without context.

**Why it matters**: the code shows _what_ was chosen but not _why_ it was
chosen over alternatives. A reader has to reverse-engineer the rationale,
which is expensive and error-prone. The author already has the rationale —
capturing it once in a comment saves every future reader the cost.

**Interview question template**:
`[Gn] At <line range>, "<symbol>" uses "<observed pattern>". What was the rationale for this choice? Were alternatives considered, and if so, why was this one chosen?`

**Suggestion bucket**: **B (inline comment)**, placed immediately above the
non-obvious construct.

---

## Check 7 — `HIDDEN_COUPLING` (informational only)

**Signal**: the symbol's behavior depends on something not visible at its
call site. Examples:

- Required call order (must call `init()` before `start()`, with no enforcement).
- Implicit dependence on global or shared mutable state.
- An invariant maintained in another module that this symbol assumes.
- Side effects whose ordering matters but is not encoded in the API.

**Why it matters**: hidden coupling makes a module shallow — the caller has
to know more than the interface reveals. Documenting it warns the caller, but
the underlying problem is design, not documentation.

**Interview question template**: none. The skill surfaces this finding in the
**informational summary** at the end of phase 1c (and phase 2c). No interview
question, no approval gate, no automated edit.

**Suggestion bucket**: **informational only**. The summary entry takes the
form:

> **<symbol>** — coupling observation: <one-line description of the hidden
> coupling, e.g. "depends on `OrderContext.current()` being set by the caller's
> framework before invocation">. Consider whether the coupling can be made
> explicit in the API.

The author addresses these findings outside the documentation flow.

---

## Check 8 — `FIELD_WITH_NON_OBVIOUS_SEMANTICS`

**Signal**: a property with one of:

- A nullable type where `null` carries a specific meaning beyond "absent"
  (e.g. "not yet loaded", "loaded but empty", "intentionally cleared").
- A unit ambiguity in the name (e.g. `timeout` vs `timeoutMs`, `size` vs
  `sizeBytes`).
- A value that encodes state implicitly (e.g. a sentinel value, a magic
  string, a flag bit-packed into another field).

**Why it matters**: a property's type and name should convey its semantics. If
they cannot, the KDoc on the property must.

**Interview question template**:
`[Gn] What does "<field>" represent? If it is nullable, what does null indicate? If it has units, which units? If it can hold sentinel values, list them and explain each.`

**Suggestion bucket**: **A (KDoc)**, placed on the property declaration.

---

## How the checks compose

A single symbol may trigger multiple checks. Each check produces its own gap
with its own gap ID. The suggestions for those gaps may be:

- **All in the same bucket** — for example, two `MISSING_KDOC` gaps on two
  different methods both produce bucket-A suggestions.
- **In different buckets** — for example, a method may have both a
  `METHOD_NAME_DESCRIBES_MECHANICS` gap (bucket C, rename) and a
  `MISSING_KDOC` gap (bucket A, KDoc). The two suggestions are independent;
  the user approves them separately.

When a method is renamed via bucket C and also receives KDoc via bucket A,
apply the KDoc to the renamed method in step 1g — the rename happens after
the KDoc commit, so the KDoc edit references the old name and gets carried
forward by the rename.
