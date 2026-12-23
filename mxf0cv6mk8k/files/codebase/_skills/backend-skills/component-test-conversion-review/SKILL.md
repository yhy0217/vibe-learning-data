---
name: component-test-conversion-review
description: >
  Review a backend PR that moves coverage which already exists in integration tests down to the
  component-test layer — converting, migrating, or porting `src/integrationTest` suites to
  `src/componentTest`. Checks that the replacement keeps the old coverage and its load-bearing
  comments, binds real collaborators and canonical seeders instead of conversion-local doubles,
  retains the integration tests that still earn their place, and updates the build graph. Scoped to
  PRs that replace existing coverage.
paths:
  - "**/src/componentTest/**"
file_review_triggers:
  - "**/src/componentTest/**/*.kt"
include_summary: true
metadata:
  product_area: BACKEND_TEST_INFRA
  id: c44adcd3-2e0e-46e7-877f-894d2b7e9127
  version: 8
---

# Component-test conversion review

Read [`references/component-test-conventions.md`](references/component-test-conventions.md) first.
It defines what correct looks like for the things you are about to review: which test rule to pick,
how the subject under test gets resolved, the order to try when binding collaborators, the order to
try when seeding state, and naming and structure. This skill assumes those rules and covers only
what is particular to reviewing a conversion.

Those rules are written unconditionally, for someone writing a test from scratch. You are not: you
are reviewing one change. Apply them only to what the conversion introduced or altered. A rule
broken by code this PR did not touch is somebody else's finding, or nobody's.

## When this applies

Settle this before reviewing anything. The skill covers one situation: coverage that used to live
in `src/integrationTest` now living in `src/componentTest`. Establish at least one of:

- an integration-test file or method is deleted or moved here, and component coverage replaces it;
- the PR says it is replacing integration coverage, or continues a conversion whose integration-test
  deletions landed in a related PR — conversions split across several PRs are in scope;
- a component test is named as replacement coverage for a specific integration test.

A component test written for new production code is not a conversion, and neither is an ordinary
edit to an existing test. If you cannot establish a conversion, stop and produce nothing at all:
no findings, and no summary either. This runs as an automated reviewer on other people's PRs, so
saying "nothing to review here" is itself noise — silence is the correct output.

In a mixed PR, review only the converted coverage and the fixtures and build wiring the conversion
created.

## What counts as a finding

Every finding must be about the conversion. Before you write one, name the thing it concerns: the
removed coverage, its replacement, or a fixture, binding, or build entry the conversion introduced.
If you cannot name that, discard the finding — it is not this review's. A defect that would read the
same in code written from scratch belongs to another reviewer, except an unfalsifiable carry-over
(below): the conversion is what carried it.

Three kinds qualify. Comment on a changed line only when you can name the defect and a concrete fix.

**Contract loss.** Name the old contract and how the replacement loses or bypasses it.

**Misplaced ownership.** Setup, doubles, or infrastructure the conversion introduced that duplicates
or bypasses a canonical owner — name that owner. These need no lost behaviour behind them, so do not
withhold one because the resulting state happens to be correct. The bar for filing is low: a
bypassed canonical owner is worth a comment.

**Unfalsifiable carry-over.** An assertion the conversion carried over that cannot fail, or a
removed never-failing case whose predicate nothing covers now (coverage parity, below). File it even
when the old test had the same line.

### How to argue an ownership finding

This governs wording, not whether you file. Single-PR framing reads as tidiness, so argue at pattern
scale. Once state is set outside its canonical owner, two tests that look like they use the same
fixture no longer describe the same state, so the fixture's name stops predicting behaviour. A later
change to the owner's defaults silently misses the private path. Across a conversion programme those
writes accumulate into drift nobody can audit. That is a correctness exposure, not a preference
about tidiness. Prefer that framing to "future tests may copy this" — and file the finding either
way, even when you cannot phrase the harm strongly.

### Hand-rolled doubles

A private or file-local class implementing a production interface, introduced by the conversion, is
a finding whenever a real implementation could be bound instead. Before filing, read that
implementation and work out what binding it would actually take: check whether the available seeders
and fixtures can produce the inputs it derives its result from. If they cannot, say so and ask for
the narrowest seam beneath it rather than proposing a remedy that will not work.

When it can be bound, state the remedy as binding the real implementation, and name the setup it
needs. The defect is the hand-rolled double itself; weakened coverage is supporting evidence. When a
double is warranted, ask for a `Fake*` in the owner module's `testFixtures` (conventions, item 3).

## Conversion-specific checks

**Coverage parity.** Map every removed test to equivalent coverage: the same branches, values,
failures, DB state, side effects, ordering, pagination, and aggregation. Matching names and matching
counts do not prove parity. Parity is with what the old test could detect, not with its text: a
carried-over assertion that cannot fail is a finding even when the old test had the same line
(conventions → Carrying assertions over). A removed case that could never fail still pinned a
predicate; find where that predicate is covered now, and file a finding when nothing covers it.

**Comments.** Carry over what was load-bearing in the old test — invariants, fixture relationships,
regressions, boundary decisions. Narration and restated assertions can go.

**Retained integration coverage.** API and Action serialization, auth and session behaviour,
framework and production DI, and async handoffs still want an integration test. A surviving
happy-path integration test is the usual default rather than a rule: name the ingress or wiring
contract that needs one, and accept its absence when the component tests genuinely hold that surface
or another class already covers it.

Before keeping an integration test for production DI or framework wiring, check that it installs
the production module. One that registers the class through its own test-local module (a local
`JerseyResourceModule`, a hand-built binding) never covered production registration, so keeping it
for that reason keeps the cost without the coverage.

**Blast radius.** When the conversion changes shared test infrastructure, it changes it for every
existing caller. Work out who else is affected. That includes a dependency the conversion adds to a
component target other classes share: a broad testFixtures target lands on every class in the
package, and a new `main` dep changes what `withClassUnderTest` resolves for all of them. Ask for a
narrow fixture target when one fake is all the test needs. A new non-private `Fake*` in a target
built with `service_deps = True` can replace the real class wherever auto-bind resolves that
interface; ask for the neighbour targets to be run.

## Reporting

Report every distinct root cause you find, not only the most severe — a conversion usually has more
than one. One comment per root cause. Do not ask for one-to-one code structure, shared abstractions
with a single caller, or unrelated cleanup. No findings is a valid result.

**Line numbers.** Cite lines from the post-change file as it exists on disk: never a position
counted within the diff, never a line past the end of the file. Anchor to the line holding the
construct you describe — the binding, the helper signature, the call. Re-open the file at that line
and confirm before you emit; if it holds a closing brace, a blank line, or an unrelated assertion,
find the real one. A correct finding on the wrong line gets discarded.
