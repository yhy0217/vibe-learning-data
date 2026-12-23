# Cached Input Tokens Operations Column Design

## Goal

Expose `cached_input_tokens` as a nullable, first-class field throughout the
Faire Review operations telemetry pipeline so analysts can query it directly
from Snowflake without parsing the `data` VARIANT column.

## Current State

The ai-executor change in [PR #1010](https://github.com/Faire/ai-executor/pull/1010)
adds `cached_input_tokens` to operation and fan-out iteration results in
`operations.json`. Shared-eng [PR #1034](https://github.com/Faire/shared-eng/pull/1034)
currently verifies that the field is preserved only as an extra in row `data`.
The PR Bot endpoint and Snowflake table recognize `input_tokens` and
`output_tokens`, but not `cached_input_tokens`.

## Architecture and Data Flow

The field will follow the existing token path:

1. ai-executor emits nullable `cached_input_tokens` values in operation and
   iteration results.
2. The shared-eng poster reserves the key and maps it to the top level of each
   outbound row. Reserving the key prevents duplication in `data`.
3. The PR Bot endpoint validates the value as a non-negative integer and writes
   either the supplied value or `null` to the Firehose payload.
4. The existing `ai_reviewer_operations` Firehose stream carries the JSON
   without infrastructure changes.
5. The Snowpipe mapping casts the JSON value to a nullable `NUMBER` column on
   `RAW.KINESIS.AI_REVIEWER_OPERATIONS`; the analytics view exposes the same
   column.

Missing values remain valid and become `NULL`. Existing
`input_tokens`, `output_tokens`, and `total_cost_usd` behavior is unchanged.

## Repository Changes

### shared-eng

Update the existing PR #1034 rather than stacking a second PR:

- Add `cached_input_tokens` to `OPERATION_RESULT_RESERVED_KEYS` and
  `ITERATION_RESULT_RESERVED_KEYS`.
- Map present, non-`None` values with `int(...)` in
  `_build_operation_row` and `_build_iteration_row`.
- Replace the VARIANT-only regression with assertions that operation, fan-out
  parent, and iteration rows expose the top-level value and omit it from
  `data`.
- Keep the faire-agent output-shape documentation accurate.
- Document in the poster module that cached tokens are a first-class column.

The reserved-key lists remain in lockstep with ai-executor
`OperationResult.to_dict()` and `_RESERVED_OP_RESULT_KEYS`.

### frontend

Create an independent PR for the existing legacy Express endpoint:

- Add an optional `cached_input_tokens` field to the request and Firehose row
  types.
- Validate it with the same non-negative integer schema as `input_tokens`.
- Normalize absent values to `null` in `buildRow`.
- Extend endpoint tests for accepted values, Firehose persistence, and absent
  values.

No route, authentication, metrics, stream, or code-generation changes are
needed.

### platform-configs

Create an independent PR that adds:

```json
{
  "name": "cached_input_tokens",
  "type": "NUMBER"
}
```

to `new_columns` in the `ai_reviewer_operations` custom Snowpipe definition.
The established Terraform templates then add the nullable RAW table column,
update the Snowpipe projection, and expose it through the analytics view. The
existing Firehose stream, IAM policy, and S3 stage require no changes.

### ai-executor

PR #1010 remains the upstream producer dependency. This work does not modify
its cost estimator or expand token attribution beyond the data it already
captures.

## Compatibility and Rollout

All changes are additive and nullable. The preferred deployment order is:

1. Apply the platform-configs Snowflake change.
2. Deploy the frontend PR Bot change.
3. Merge/deploy shared-eng PR #1034 and ai-executor PR #1010.

This order avoids dropping the new key before the API and Snowpipe recognize
it. Temporary skew is non-fatal: older producers omit the field, and the new
column remains `NULL`.

Fan-out parent totals retain ai-executor's current aggregation behavior.
Analysts summing operation telemetry must continue using the existing
row-selection convention to avoid counting both parent and iteration rows.

## Testing

- shared-eng: first update the poster tests and verify they fail while the field
  remains in `data`; then implement the reserved-key and row-builder changes and
  run the complete poster test file.
- frontend: first extend endpoint expectations and verify they fail; then update
  the schema/types/row builder and run the focused Jest suite plus relevant type
  and lint checks.
- platform-configs: validate JSON formatting and repository checks, then review
  the `snowflake-kinesis-snowpipes` Spacelift proposed plan before apply.

## Out of Scope

- `reasoning_output_tokens`
- `cache_creation_input_tokens`
- Datadog cached-token metrics
- Attribution for the out-of-process `codex_review` CLI script operation
- Changes to the cache-aware Codex cost estimator
- Historical Snowflake backfill
