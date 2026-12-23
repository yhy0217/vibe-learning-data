# New fields: which of the field skill's edits this layer makes

Used by `taktile-xp-input-schema` Step 4. `add-taktile-limit-increase-field` was written for the
live NBM and B&M flows, so its Step 3 and Step 4 lists name their files. Sort every edit in the
tier's lists into one of three kinds before making any:

- **Own files**: the XP this doc is about. In mode A, the `<flow>/` files Step 3 creates and their
  tests. In mode B, that XP's existing files (for the NBM or B&M XP itself, its NBM or B&M files).
- **Shared, needed**: types and producers that other live flows also use, edited because the key
  cannot reach this XP's payload without them. Each one changes the payload of every live flow that
  uses it, so each **touches live flows**: name those flows in the hand-back and in the PR
  description, so build flags them to Ops and the Eng reviewer.
- **Skipped**: plumbing that exists only to feed the key into the NBM or B&M flow. In mode B on the
  NBM or B&M XP itself, that plumbing is own files instead.

Every construction site of a class you change must still compile. Enumerate them first with
`grep -rn "<Class>(" backend/`, tests included. A test that stops compiling or fails because of a
shared edit is updated where it lives. A test edit whose only job is to prove a skipped route is made
in this XP's own test instead.

## Mode A, by tier

**Tier 1.** No edits of any kind.

**Tier 2.**

- Own: assert the field in this XP's producer component test.
- Shared: the `UserData` property and its `toLimitIncreaseUserData()` mapping in
  `LimitIncreaseTaktileFlowRequest.kt`. Every fetcher uses that projection, so NBM, B&M Pop 1 and
  B&M Pop 2 send the key too. Also `LimitIncreaseTaktileClientTest` and
  `LimitIncreaseTaktileTestFixtures`.
- Skipped: the `BmLimitIncreaseTaktileFlowRequestProducerComponentTest` assertion, unless that test
  stops compiling.

**Tier 3.**

- Own, **passed in**: a `@<Flow><Score>` qualifier and a matching parameter on both `produce`
  declarations of this XP's fetcher, passed by name into `InternalModelData`. Hand back the new
  signature: layer 4 asks its one `fetchScores` call for the model too and returns the score, and
  layer 5 passes it. **Scored in graph**: nothing beyond the shared edits.
- Shared: the constant and the `Double?` property on `InternalModelData`, so the key appears in every
  limit-increase payload. The B&M edit to `LimitIncreaseInternalModelDataProducer`, which fills the
  value for B&M Pop 1, B&M Pop 2 and any **scored in graph** fetcher.
  `NbmLimitIncreaseTaktileFlowRequestProducer` builds `InternalModelData` positionally: name its
  argument and pass `null` for the new property, so NBM sends the key as `null`. Then
  `LimitIncreaseTaktileClientTest`'s exact `internal_model_data` map, the B&M fetcher test's
  `scoresToReturn`, and every other `InternalModelData(` site.
- Skipped: NBM's nine edits (evaluator, fetcher, handler) and the three NBM tests that cover them.

A tier 3 field on a **not sent** fetcher has no source. A tier 3 row makes 3a's first question a
yes, so go back to 3a in `mode-a-fetcher.md` and pick the shape again.

**Tier 4.**

- Own: assert the value through this XP's fetcher integration test, with a distinct non-default
  value.
- Shared: the property on the shared IDV type in `backend-risk-api` and in both producers in
  `backend-vendor-data-producer`, with their tests in those modules; the fixtures and
  `LimitIncreaseTaktileClientTest` in `backend-net-terms`. For a retailer field, also Faire Pay's
  separate retailer type and its producer. The flows that gain the key, and that Faire Pay note, are
  in the feature guide's `input-fields.md` ("Other Taktile flows that send the same objects"): name
  each of them as touching live flows.
- Skipped: the assertions in the B&M and NBM fetcher integration tests. This XP's test covers the
  same shared producer.

**Tier 5.**

- Own: the new `LimitIncrease<Thing>DataProducer` and its integration test, a `@Dependency` on this
  XP's fetcher, the argument in its request producer, and the assertion in its fetcher integration
  test.
- Shared: the top-level property on `LimitIncreaseTaktileFlowRequest` and every construction site.
  The B&M and NBM request producers are construction sites, so, as the field skill says, both graphs
  get the `@Dependency` and both fetcher tests assert the value. That adds the query to live NBM and
  B&M runs: the cost finding covers them, and the top-level key count changes for every flow.
- Skipped: nothing. The slot is shared by construction.

## Mode B

Sort the XP's existing files the same way. For the NBM or B&M XP, the field skill's lists apply as
written, and every edit to the other live flow's files touches live flows. For an XP these skills
built, tier 3 (**passed in**) works as in mode A: this layer edits only its `<flow>/` fetcher and
hands back the new `produce` signature, and its evaluator and handler change in layers 4 and 5,
which that hand-back adds to the build plan. NBM's and B&M's own plumbing is skipped as in mode A.
