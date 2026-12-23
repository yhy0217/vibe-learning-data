# Failure groups

The grouping stage runs after Report publishes and writes `group/failure-groups.json` under the
run's resources prefix. The file holds one product group per root cause, the run's blocked scenarios
sorted by what stopped them, and the failing checks the executor classed as something other than a
product defect. A product group holds the failures one defect causes, and a setup group holds the
blocked scenarios that share a `blocked_by` and reason. Failure, defect and issue mean what
`agentic-testing/references/verdict-semantics.md` says under Failure terms.
`scripts/failure_groups.py validate` checks a file against this page.

## Shape

```json
{
  "version": 1,
  "run_id": "run-123",
  "product_groups": [
    {
      "id": "g1",
      "defect": "Lead-time presets from the bulk uploader are missing from the product editor's list",
      "tier": "signature",
      "count": 2,
      "members": [
        { "scenario_id": "test-234", "check_id": 3 },
        { "scenario_id": "test-235", "check_id": 2 }
      ]
    }
  ],
  "setup_groups": [
    {
      "id": "s1",
      "blocked_by": "data_seeder",
      "reason": "data_incorrect",
      "count": 1,
      "members": [{ "scenario_id": "test-035", "check_id": null }]
    }
  ],
  "excluded": [
    {
      "scenario_id": "test-040",
      "check_id": 1,
      "classification": "invalid_check"
    }
  ]
}
```

## Fields

| Field                        | Meaning                                                                                                                                                                                                                     |
| ---------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `version`                    | `1`                                                                                                                                                                                                                         |
| `run_id`                     | The run's `run_id` from `run.json`                                                                                                                                                                                          |
| `product_groups[].id`        | Unique across product and setup groups                                                                                                                                                                                      |
| `product_groups[].defect`    | One sentence of at most 200 characters naming the specific defect the members share, such as a field or component and what goes wrong with it                                                                               |
| `product_groups[].tier`      | The tier that formed the group: `link` for the bot's own "same as test-0xx" references, `signature` for matching failure signatures, `llm` for LLM grouping after verification, `single` for a failure that joined no group |
| `product_groups[].signature` | Optional. The shared failure signature of a `signature` group (`signature.md`)                                                                                                                                              |
| `setup_groups[].blocked_by`  | The members' `blocked_by` from Reasons in `agentic-testing/references/verdict-semantics.md`, or `null` for a timeout or a blocked row without a valid pair                                                                  |
| `setup_groups[].reason`      | The members' `reason`, which is `timeout` when a timeout stopped them, or `null` for a blocked row without a valid pair                                                                                                     |
| `excluded[].classification`  | The check's `failure_reviews` classification: `invalid_check`, `fixture_issue`, `automation_issue` or `environment_issue`                                                                                                   |
| `count`                      | The number of members                                                                                                                                                                                                       |
| `members[]`                  | A `scenario_id` and the 1-based `check_id` of its failing check in the scenario's `checks`, with `check_id: null` for a blocked scenario                                                                                    |

## Rules

- Every `fail` check of a `failed` scenario in `test_run.json`, and every `blocked` scenario,
  appears exactly once in the file. Passed and inconclusive scenarios do not appear.
- A failing check goes in `excluded` when its `failure_reviews` classification is one of the four
  above. `confirmed_defect` and `unconfirmed` checks go in a product group.
- A blocked scenario goes in the setup group for its `blocked_by` and reason. When its notes describe a product
  symptom, such as edits that return to their old values after a save that succeeded, it goes in
  that defect's product group with `check_id: null` and leaves the setup groups.

## Building the file

The stage starts from the published `test_run.json`, whose rows carry each Execute result's
`checks`, `failure_reviews`, `observations`, `message`, `blocked_by` and `reason`. `partition`
groups blocked scenarios by `blocked_by` and `reason`, the same pair Report uses; a timeout is
reason `timeout` with a `null` `blocked_by`.

```bash
FG="<workspace_root>/shared-eng/agentic-testing/skills/agentic-testing-group-failures/scripts/failure_groups.py"
python3 "$FG" partition "$PLAN_DIR/test_run.json" --run-id "$RUN_ID" --out group/work.json
python3 "$FG" link group/work.json
```

`partition` writes the setup groups and `excluded` in final form and lists every other failing
check under `candidates`, with its classification and the notes from its check `evidence`, its
latest review's `reason` and `evidence`, and the scenario's `observations`. A check whose row has
a `surface`, the page or screen Execute recorded it on, keeps it under `surface`, `null` included.
A check with no review counts as `unconfirmed`. `link` joins candidates whose notes tie "same" to another scenario
through "as", "in" or "like" within one clause, such as "Same validation error as test-005", into
`link` groups whose `defect` stays `null` until the stage names it. A negation earlier in the
clause, as in "does not look the same as", links nothing. Neither does a reference to or from a
scenario with more than one failing check, since the note does not say which check it means.

After `key` (`signature.md`), `bucket` sorts the remaining candidates by their signature's action,
entity, field and mismatch, then its page, with candidates that have no signature last, and splits
them into `buckets` of at most 10. Each bucket lists its `members` as `<scenario_id>#<check_id>`
references and three `orders`: the sorted order and two shuffles keyed
by the run id and bucket id, so a rerun gives the same orders. A bucket of one or two members gets
one order, since every order reads the same.

The stage then groups each order on its own and writes one result per order under `proposals`, keyed
by bucket id. Each result is a list of groups, each with a `defect` sentence and its `members`:

```json
{
  "proposals": {
    "b1": [
      [
        {
          "defect": "Saved customizations revert after reload",
          "members": ["test-036#1", "test-219#2"]
        }
      ],
      [
        {
          "defect": "Customization edits are not saved",
          "members": ["test-036#1", "test-219#2"]
        }
      ],
      [
        { "defect": "Edits revert", "members": ["test-036#1"] },
        { "defect": "Limit not kept", "members": ["test-219#2"] }
      ]
    ]
  }
}
```

`agree` keeps each pair of checks that a majority of the results put in the same group, two of
three or the one result of a one-order bucket, joins the kept pairs into `llm` groups named after
the proposed group that overlaps them most, and leaves the rest in `candidates`. A bucket with fewer
results than orders forms no groups.

The last steps read what the stage writes into `work.json` after each LLM pass:

| Field         | Shape                                                                                                                | Step     | Rule                                                                                                                                                                                                                                                                        |
| ------------- | -------------------------------------------------------------------------------------------------------------------- | -------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `assignments` | `{"<ref>": ["g2", "g2"]}`, the group picked for a leftover check in each of two candidate orders, or `null`          | `assign` | The check joins the group only when both picks name the same existing group. With one product group both orders are the same, so one pick is enough                                                                                                                         |
| `verdicts`    | `{"g2": {"<ref>": ["keep", "keep"]}}`, two judgements per member with the order of the group's other members swapped | `verify` | A member leaves its group unless both verdicts are `keep`, and a missing verdict is not `keep`. It returns to `candidates` with the classification and notes kept under `evidence`, as does the last member of a group cut to one. In a group of two, one verdict is enough |
| `defects`     | `{"g2": "..."}` for groups whose `defect` is still `null`, `{"<ref>": "..."}` for each check left in `candidates`    | `write`  | Fills each `defect`; every remaining candidate becomes a `single` group                                                                                                                                                                                                     |

```bash
python3 "$FG" assign group/work.json
python3 "$FG" verify group/work.json
python3 "$FG" write group/work.json --out group/failure-groups.json --test-run "$PLAN_DIR/test_run.json"
```

`write` keeps only the fields on this page, then validates the result and exits 1 when it finds a
problem, such as a group without a `defect`.

## Validating

```bash
python3 "<workspace_root>/shared-eng/agentic-testing/skills/agentic-testing-group-failures/scripts/failure_groups.py" validate \
  group/failure-groups.json --test-run "$PLAN_DIR/test_run.json"
```

It prints `{"ok": ..., "groups": ..., "problems": [...]}` and exits 1 when it finds a problem.
Without `--test-run` it checks the file's shape alone.
