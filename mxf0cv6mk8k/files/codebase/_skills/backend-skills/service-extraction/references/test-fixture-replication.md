# Service Extraction: Replication-Backed Test Fixtures

During service extraction the monolith keeps calling the extracted service through an RPC
boundary. In tests that boundary is satisfied by a fake. A common anti-pattern is a fake that,
instead of behaving like the remote service, reaches into the service's `*-migrating`
production code (services, factories, entity writers, queries, transactor) to do the real work.
That makes monolith test code compile- and runtime-dependent on `*-migrating` implementations —
exactly the coupling extraction is meant to remove.

This skill converts such fakes so the monolith depends only on the **wire contract** and a
**replication fixture**, never on the service's internals.

## When to use

- A fake RPC client / fake server in the monolith still injects `*-migrating` classes (anything
  that creates, mutates, or queries the service's entities) to fulfill a call.
- A test fixture writes the service's entities directly through migrating code.
- You are splitting a monolith test whose real subject is service-side entity-creation behavior.

## Boundaries (not in scope)

- Creating the read-only projection a service consumes — see [replicated view](replicated-view.md).
- Moving an entity's source of truth — see [migrating entity](migrating-entity.md).
- Cross-cutting PR constraints — load [guardrails](guardrails.md) alongside this skill.

## Core requirements

These are the invariants the work must satisfy. Figure out the lower-level mechanics (module
placement, fixture wiring, build deps, naming) from the surrounding codebase and the sibling
skills above. In particular we'd like to use the `ServiceEventFixture` harness: add to an
existing extensions file when present, or create a new one if the project does not have one.

### 1. Replace direct entity writes with faked replication

In production the monolith learns about the service's entities through **replication**: the
service owns the entity and the monolith reads a replicated view. The fake must reproduce that
shape, not shortcut it.

- The fake must **not** call `*-migrating` code to create or update entities. Instead, extend
  the service event fixture so the fake emits the same replication event a real service write
  would, and the monolith's replicated view is populated from that event.
- The fixture extension lives with the service's test fixtures (in the service module), so the
  monolith only takes a dependency on the fixture and the wire types — never on migrating
  internals.
- After conversion, monolith tests hitting the targeted service boundary must build and run with
  **no** dependency on the service's `*-migrating` implementation modules. Verify this.

### 2. Split coverage across the monolith/service seam — preserve it verbatim

A monolith test that today asserts on _service-internal_ behavior (how the entity gets created,
what fields the factory derives, validation rules) is testing the wrong side of the seam once
the service owns that logic.

- Move that coverage into a test **in the service itself**, preserving the exact validation
  logic — every assertion, input, and edge case — while adapting only the test setup to the
  service's test framework. The _what_ it checks must not change, even if the _how_ it arranges
  the subject does. Do not water it down or "summarize" it.
- If any assertion genuinely cannot be carried over unchanged (for example, it asserted on a
  monolith-only side effect), call that out in the PR description so the change is visible and
  no validation is silently lost.
- The monolith test keeps only what it legitimately owns: its own workflow and state, observed
  through the **replicated** entity produced by the fixture.
- Net coverage must not drop. If a behavior has no service-side home yet, create one rather than
  deleting the assertion.

### 3. Be explicit about replicated fields — get domain sign-off

Driving the monolith use case often requires the replication event / view to carry **new
fields** the monolith reads.

- Call out every newly replicated field explicitly in the PR description — what it is and why
  the monolith needs it.
- A service domain expert must sign off that each field belongs in the extraction's replication
  contract. Replicating a field is a commitment, not a convenience.
- Consult any `SERVICE_EXTRACTION*.md` (or equivalent boundary docs) in the codebase before
  adding fields — they record which data is in scope to replicate and which is deliberately not.
  If a field isn't covered there, resolve it with the service owners rather than assuming.

## Definition of done

- The fake reproduces the RPC contract using only wire types + the replication fixture.
- The monolith test target no longer depends on the service's `*-migrating` code.
- Service-internal behavior that the monolith previously asserted is preserved verbatim in a
  service-side test.
- Every newly replicated field is named in the PR and signed off by a service domain expert.
