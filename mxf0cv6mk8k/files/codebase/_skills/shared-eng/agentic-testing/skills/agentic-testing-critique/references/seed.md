# Seed mode checklist

Review one scenario's `<id>_seeded_scenario.json` after Seed returned
`blocked`; the orchestrator runs Seed Critique on no other result. Allowed
decisions: `accept`, `reseed`, or `patch_plan`. A `created` seed whose data does
not match the scenario is Execute Critique's seed match, not this review.

Read: the scenario in `test_plan.json`, `seeded_uri`, and the other seeded files in
`sibling_seeded_uris`. In a blocked file, read `seeded_data_status.reason`,
`warnings`, `requirements`, and `capability_follow_up`. In a `created` file,
read `seeded_data`.

## Checklist

1. **Status.** Is the file `blocked` or `created`? Read a sibling's `created` file
   only for a recipe that met the same need.
2. **Cause.** From `reason`, `warnings`, and each requirement's `evidence`, is the
   cause a missing capability, a transient error (5xx, timeout, lock or
   unique-key race), or a plan mistake?
3. **Capability.** A `capability_follow_up` with an `unsatisfied` requirement and
   no transient evidence is a genuine missing capability.

## Decide

A transient 5xx, timeout, or lock race in the evidence is reseeded as it was
asked. Otherwise ask in this order and stop at the first yes:

1. **Sibling recipe.** Did a `created` file in `sibling_seeded_uris` meet the
   same need, with a `satisfied` requirement whose `evidence` has a `request:`
   and a `read-back:`? `reseed` with that `request:`.

   An empty `sibling_seeded_uris` is a no.

2. **Existing template.** Does an existing data-seeding template meet the need:
   a case in `plugins/data-seeder/skills/data-seeding/references/request-rewrite-cache.md`
   whose **Match** fits the requirement? `reseed` with that template's **Set**.
3. **Drop what the change doesn't need.** Imagine the scenario without the
   blocking requirement. Ask: would a broken change still fail, and would a
   working change still pass? Both yes: `patch_plan` that drops it or loosens
   it.
4. **Impossible data.** Does the plan ask for data that cannot exist or that
   contradicts its own steps? `patch_plan` that fixes the `data`.

With no yes, `accept` the block. A scenario gets at most one alternative
attempt: one recipe in one reseed, or one patch.

| Finding                                                              | Decision     | Category               |
| -------------------------------------------------------------------- | ------------ | ---------------------- |
| Transient 5xx, timeout, or lock race in the evidence                 | `reseed`     | `transient_seed_error` |
| A sibling seed in this run met the same need (question 1)            | `reseed`     | `seed_mismatch`        |
| An existing data-seeding template meets the need (question 2)        | `reseed`     | `seed_mismatch`        |
| A requirement the change does not need blocks the seed (question 3)  | `patch_plan` | `test_plan_mistake`    |
| The plan asks for impossible or self-contradicting data (question 4) | `patch_plan` | `test_plan_mistake`    |
| No question has a yes: a genuine `missing_capability` or other block | `accept`     | `genuine_block`        |

For a `reseed` from question 1 or 2, the rationale names the sibling scenario or
the template case, and quotes the sibling's `request:` and `read-back:` or the
template's **Set** as the hint Seed reads. For a transient reseed, the rationale
names the error, and Seed gets no hint.

Set `needs_reseed` to `false` for `accept`, and `true` for `reseed`.
