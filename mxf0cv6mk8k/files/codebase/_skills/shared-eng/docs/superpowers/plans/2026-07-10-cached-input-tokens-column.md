# Cached Input Tokens Operations Column Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Promote `cached_input_tokens` from operation extras to a nullable, first-class PR Bot and Snowflake operations column.

**Architecture:** ai-executor PR #1010 remains the producer of operation and iteration values. Shared-eng flattens the value onto API rows, frontend validates and persists it in Firehose records, and platform-configs extends the existing Snowpipe-backed table and analytics view with an additive nullable column.

**Tech Stack:** Python 3 with pytest, TypeScript with Zod and Jest/Nx, JSON-driven Snowflake Terraform, GitHub pull requests.

---

## File Map

- Modify `faire-agentic-workflows/pr-ops/reviews/scripts/post_ai_reviewer_operations.py`: reserve and flatten the token field for operation and iteration rows.
- Modify `faire-agentic-workflows/pr-ops/reviews/scripts/tests/test_post_ai_reviewer_operations.py`: replace the VARIANT-only contract with the first-class row contract.
- Keep `skills/execute-plan-with-faire-agent/references/authoring-guide.md`: it already lists `cached_input_tokens` in the operation output shape.
- Modify `frontend/packages/autobots/autobots-shared/src/routers/api/aiReviewerOperations.ts`: accept, validate, and persist the field.
- Modify `frontend/packages/autobots/autobots-shared/src/routers/api/__tests__/aiReviewerOperations.test.ts`: verify present, absent, and invalid values.
- Modify `platform-configs/infra/terraform/data_engineering/snowflake/kinesis_snowpipes/files/custom_snowpipes/ai_reviewer_operations.json`: add the nullable Snowflake column through `new_columns`.

### Task 1: Promote the shared-eng poster field

**Files:**

- Modify: `faire-agentic-workflows/pr-ops/reviews/scripts/tests/test_post_ai_reviewer_operations.py:45-108,380-430`
- Modify: `faire-agentic-workflows/pr-ops/reviews/scripts/post_ai_reviewer_operations.py:3-30,77-112,319-322,405-408`

- [ ] **Step 1: Update the test helpers to model ai-executor's first-class field**

Add this parameter after `output_tokens` in both `_op` and `_iter`:

```python
cached_input_tokens: int | None = None,
```

Immediately before each helper's `if extra:` block, add:

```python
if cached_input_tokens is not None:
    out["cached_input_tokens"] = cached_input_tokens
```

- [ ] **Step 2: Replace the VARIANT-only regression with the desired row contract**

Rename the test to `test_build_api_rows_places_cached_input_tokens_in_first_class_column`. Pass values through the new helper argument, then replace the final assertions with:

```python
leaf, parent, iter_a, iter_b = rows
assert leaf["cached_input_tokens"] == 800
assert "cached_input_tokens" not in leaf.get("data", {})
assert parent["cached_input_tokens"] == 1500
assert "cached_input_tokens" not in parent.get("data", {})
assert iter_a["cached_input_tokens"] == 700
assert "cached_input_tokens" not in iter_a.get("data", {})
assert iter_b["cached_input_tokens"] == 800
assert "cached_input_tokens" not in iter_b.get("data", {})
```

- [ ] **Step 3: Run the changed test and verify RED**

Run:

```bash
cd /agent/repos/shared-eng/faire-agentic-workflows
uv run pytest pr-ops/reviews/scripts/tests/test_post_ai_reviewer_operations.py::test_build_api_rows_places_cached_input_tokens_in_first_class_column -v
```

Expected: FAIL because `cached_input_tokens` is absent from the top-level row and still appears in `data`.

- [ ] **Step 4: Reserve and flatten the field in both row builders**

Add `"cached_input_tokens"` after `"input_tokens"` in both reserved-key sets. Mirror the existing token conversion in both builders:

```python
if (
    "cached_input_tokens" in op_result
    and op_result["cached_input_tokens"] is not None
):
    row["cached_input_tokens"] = int(op_result["cached_input_tokens"])
```

```python
if (
    "cached_input_tokens" in iteration
    and iteration["cached_input_tokens"] is not None
):
    row["cached_input_tokens"] = int(iteration["cached_input_tokens"])
```

Extend the module docstring after the outcome-field description:

```text
Token usage (`input_tokens`, `output_tokens`, and `cached_input_tokens`) is
emitted as first-class row fields. These reserved keys are not duplicated in
the free-form `data` payload.
```

- [ ] **Step 5: Run the focused and full poster tests**

Run:

```bash
cd /agent/repos/shared-eng/faire-agentic-workflows
uv run pytest pr-ops/reviews/scripts/tests/test_post_ai_reviewer_operations.py::test_build_api_rows_places_cached_input_tokens_in_first_class_column -v
uv run pytest pr-ops/reviews/scripts/tests/test_post_ai_reviewer_operations.py -v
```

Expected: both commands PASS with no warnings.

- [ ] **Step 6: Format, lint, commit, push, and update shared-eng PR #1034**

Run:

```bash
cd /agent/repos/shared-eng
./trunk fmt
./trunk check
git add faire-agentic-workflows/pr-ops/reviews/scripts/post_ai_reviewer_operations.py \
  faire-agentic-workflows/pr-ops/reviews/scripts/tests/test_post_ai_reviewer_operations.py
git commit -m "feat: promote cached input tokens in operations telemetry"
git push -u origin quinn.cursor.record-cached-input-tokens-dc5b
```

Update PR #1034's title and body to describe the first-class column contract and link ai-executor PR #1010 plus the frontend and platform-configs PRs once created.

### Task 2: Accept and persist the field in frontend

**Files:**

- Modify: `packages/autobots/autobots-shared/src/routers/api/__tests__/aiReviewerOperations.test.ts:16-32,91-151,219-262`
- Modify: `packages/autobots/autobots-shared/src/routers/api/aiReviewerOperations.ts:40-84,91-120,200-230,241-269`

- [ ] **Step 1: Create the frontend feature branch**

Run:

```bash
cd /agent/repos/frontend
git switch -c quinn.cursor.cached-input-tokens-api-715f
```

- [ ] **Step 2: Add failing present, absent, and invalid-value assertions**

In the happy-path test, construct the row with `cached_input_tokens: 3072` and expect the Firehose object to contain:

```typescript
input_tokens: 4096,
cached_input_tokens: 3072,
output_tokens: 256,
```

In `should null out optional fields that are not provided`, add:

```typescript
cached_input_tokens: null,
```

Add a validation test:

```typescript
it("should reject negative cached input tokens", async () => {
  const { res, status } = buildResponse();
  const invalid = {
    ...buildOperationRow(),
    cached_input_tokens: -1,
  };

  await aiReviewerOperations(buildRequest({ rows: [invalid] }), res, jest.fn());

  expect(uploadSpy).not.toHaveBeenCalled();
  expect(status).toHaveBeenCalledWith(400);
});
```

- [ ] **Step 3: Run the endpoint suite and verify RED**

Run:

```bash
cd /agent/repos/frontend
yarn nx test autobots-shared aiReviewerOperations.test.ts
```

Expected: FAIL because the Zod object strips the unknown field, the Firehose row has no `cached_input_tokens`, and the negative value is accepted as an unknown key.

- [ ] **Step 4: Add the field to the wire schema and Firehose row**

Add the following line between `input_tokens` and `output_tokens` in
`IAiReviewerOperation`:

```typescript
cached_input_tokens?: number;
```

Add the complete validation expression between the existing token validators:

```typescript
cached_input_tokens: z.number().int().nonnegative().optional(),
```

Add this row field between the existing token row fields:

```typescript
cached_input_tokens: number | null;
```

Add this mapping between the existing token mappings in `buildRow`:

```typescript
cached_input_tokens: op.cached_input_tokens ?? null,
```

Update the endpoint contract comment to say all three token fields are first-class and share the fan-out double-counting rule.

- [ ] **Step 5: Commit and publish the pre-validation revision**

Run:

```bash
cd /agent/repos/frontend
git add packages/autobots/autobots-shared/src/routers/api/aiReviewerOperations.ts \
  packages/autobots/autobots-shared/src/routers/api/__tests__/aiReviewerOperations.test.ts
git commit -m "feat(pr-bot): persist cached input tokens telemetry"
git push -u origin quinn.cursor.cached-input-tokens-api-715f
```

Create a draft PR targeting `main` with the repository template sections `Why`, `What`, and `What was tested`, and identify ai-executor PR #1010, shared-eng PR #1034, and the platform-configs PR as related changes.

- [ ] **Step 6: Run focused and package validation**

Run:

```bash
cd /agent/repos/frontend
yarn nx test autobots-shared aiReviewerOperations.test.ts
yarn nx tsc autobots-shared
yarn nx lint autobots-shared
```

Expected: all commands PASS. If validation requires a correction, commit it separately, push the branch, and update the PR before continuing.

### Task 3: Add the Snowflake column in platform-configs

**Files:**

- Modify: `infra/terraform/data_engineering/snowflake/kinesis_snowpipes/files/custom_snowpipes/ai_reviewer_operations.json:20-131`

- [ ] **Step 1: Create the platform-configs feature branch**

Run:

```bash
cd /agent/repos/platform-configs
git switch -c quinn.cursor.cached-input-tokens-snowflake-715f
```

- [ ] **Step 2: Add the column through the additive migration list**

Leave every existing `columns` entry in place. Add `new_columns` after the existing `columns` array:

```json
  ],
  "new_columns": [
    {
      "name": "cached_input_tokens",
      "type": "NUMBER"
    }
  ]
}
```

This produces a nullable Snowflake `NUMBER(38,0)` column and makes the existing pipe and analytics-view templates project `$1:cached_input_tokens::NUMBER`.

- [ ] **Step 3: Validate the JSON before publishing**

Run:

```bash
cd /agent/repos/platform-configs
jq empty infra/terraform/data_engineering/snowflake/kinesis_snowpipes/files/custom_snowpipes/ai_reviewer_operations.json
./trunk fmt
./trunk check
```

Expected: JSON parsing succeeds and Trunk reports no issues.

- [ ] **Step 4: Commit, push, and create the platform-configs PR**

Run:

```bash
cd /agent/repos/platform-configs
git add infra/terraform/data_engineering/snowflake/kinesis_snowpipes/files/custom_snowpipes/ai_reviewer_operations.json
git commit -m "feat(snowflake): add cached input tokens operations column"
git push -u origin quinn.cursor.cached-input-tokens-snowflake-715f
```

Create a draft PR targeting `main` using the `Overview` and `Rollout` template. State that the `snowflake-kinesis-snowpipes` Spacelift proposed plan must show one nullable column addition plus pipe/view updates before apply.

### Task 4: Verify contracts and link dependent PRs

**Files:**

- Verify only: `ai-executor/src/faire_bot/profiles/workflow_state.py`
- Verify only: `shared-eng/faire-agentic-workflows/pr-ops/reviews/scripts/post_ai_reviewer_operations.py`
- Verify only: `frontend/packages/autobots/autobots-shared/src/routers/api/aiReviewerOperations.ts`
- Verify only: `platform-configs/infra/terraform/data_engineering/snowflake/kinesis_snowpipes/files/custom_snowpipes/ai_reviewer_operations.json`

- [ ] **Step 1: Confirm the field contract at every boundary**

Verify:

```text
ai-executor OperationResult.to_dict()
  -> shared-eng top-level row.cached_input_tokens
  -> frontend non-negative integer validation and Firehose number/null
  -> Snowpipe NUMBER column and analytics view
```

Also confirm shared-eng excludes the reserved field from `data`, and that no change touched `input_tokens`, `output_tokens`, or `total_cost_usd`.

- [ ] **Step 2: Check each repository is clean and pushed**

Run:

```bash
git -C /agent/repos/shared-eng status --short --branch
git -C /agent/repos/frontend status --short --branch
git -C /agent/repos/platform-configs status --short --branch
```

Expected: each feature branch is clean and synchronized with its remote.

- [ ] **Step 3: Update dependency links and rollout notes**

Update shared-eng PR #1034, the frontend PR, and the platform-configs PR so each links:

- ai-executor PR #1010
- shared-eng PR #1034
- the newly created frontend PR
- the newly created platform-configs PR
- Linear CREV-102

Record the preferred rollout order: platform-configs Snowflake apply, frontend deploy, then producer/poster rollout.
