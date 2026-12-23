---
name: persist-data-seeder
description: >
  Run `faire data-seeder persist` for an already-created brand or retailer token.
  Use this skill only when the caller has already resolved token, productArea,
  reason, and requester. Optionally pass endDate (YYYY-MM-DD) when the caller
  asked for a specific persist expiry. Do not infer missing required fields.
user-invocable: false
metadata:
  id: 47a6a729-9a8b-409d-95dc-820e66c707c7
  version: 3
  product_area: e2e_infrastructure
---

# Persist Data Seeder

## Role

Run the data-seeder persist CLI:

```bash
faire data-seeder persist "<token>" --productArea "<product_area>" --reason "<reason>" --requester "<requester>" [--endDate YYYY-MM-DD]
```

This skill does not parse free-form requests. The caller provides all inputs.

## Required inputs

| Field          | Required | Example              |
| -------------- | -------- | -------------------- |
| `token`        | yes      | `b_abc123`, `r_xyz`  |
| `product_area` | yes      | `e2e`, `checkout`    |
| `reason`       | yes      | `test`, `weekly e2e` |
| `requester`    | yes      | `aniela.cole`        |
| `end_date`     | no       | `2026-09-30`         |

If any required field is missing or blank, do not run the command. Return a concise failure with:

```json
{
  "success": false,
  "missing_input": ["token", "reason"],
  "command": "",
  "exit_code": null,
  "summary": "Missing required persist input(s): token, reason"
}
```

## Optional `--endDate`

- When the caller provides `end_date` (or `endDate`) as `YYYY-MM-DD`, append
  `--endDate "<end_date>"` to the command.
- The date is stored on the manifest entry; template generation treats it as the
  **inclusive** expiry.
- When omitted, leave the flag off — CLI default is unchanged (4 weeks from creation).
- Do not invent an end date. Only pass `--endDate` when the caller explicitly
  supplied one (directly or via parsed `persist_end_date` from intake).
- Reject values that are not `YYYY-MM-DD` before running the command. On invalid format,
  return failure without running the CLI:

```json
{
  "success": false,
  "missing_input": [],
  "command": "",
  "exit_code": null,
  "summary": "Invalid end_date '2026-13-99': must be YYYY-MM-DD."
}
```

Format-only validation (regex) is enough here; the CLI catches calendar-invalid dates.

## Execution

1. Validate that all four required fields are non-empty.
2. If `end_date` is present, validate it matches `^[0-9]{4}-[0-9]{2}-[0-9]{2}$`.
   On invalid format, return the failure JSON above without running the CLI.
3. Quote every argument when building the command.
4. Run exactly one of:

   Without end date:

   ```bash
   faire data-seeder persist "<token>" --productArea "<product_area>" --reason "<reason>" --requester "<requester>"
   ```

   With end date:

   ```bash
   faire data-seeder persist "<token>" --productArea "<product_area>" --reason "<reason>" --requester "<requester>" --endDate "<end_date>"
   ```

5. Run the command using the Bash tool (or equivalent shell execution tool available in the
   current environment) and capture its stdout, stderr, exit code, and the exact command string
   as executed.
6. Return success only when the command exits `0`.

## Output

Return structured command evidence:

```json
{
  "success": true,
  "token": "b_abc123",
  "product_area": "e2e",
  "reason": "test",
  "requester": "aniela.cole",
  "end_date": "2026-09-30",
  "command": "faire data-seeder persist \"b_abc123\" --productArea \"e2e\" --reason \"test\" --requester \"aniela.cole\" --endDate \"2026-09-30\"",
  "exit_code": 0,
  "stdout": "...",
  "stderr": "",
  "summary": "Persisted b_abc123 for e2e until 2026-09-30."
}
```

When `end_date` was not provided, omit it from the JSON (or set it to `null`) and
summarize without an expiry (CLI default applies).

On failure, include the same fields where available, with `success: false`, the non-zero
`exit_code`, and a short actionable `summary`.
