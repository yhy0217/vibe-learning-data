# Run Command — Error Types and Examples

## Error Type Reference

| Type                      | Detection                                                                                | Fixable   | Retryable    | Action                                                                                                                                                                                                                               |
| ------------------------- | ---------------------------------------------------------------------------------------- | --------- | ------------ | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| Syntax error              | "syntax error", "unexpected token", "command not found"                                  | Yes       | No           | Fix bash syntax, re-run                                                                                                                                                                                                              |
| Template error            | "invalid JSON", "template validation failed", "invalid option", "required field missing" | Yes       | No           | Fix template file, re-run                                                                                                                                                                                                            |
| Duplicate tokenAlias      | "tokenAlias already exists", "duplicate key"                                             | Yes       | No           | Generate new alias, re-run                                                                                                                                                                                                           |
| Invalid tokenAlias format | "The link must be letters", "invalid link", or tokenAlias fails `^[a-z0-9]{2,50}$`       | Yes       | No           | Sanitize via `../data-seeding/scripts/sanitize-token-alias.sh`, rewrite the template, re-run                                                                                                                                         |
| Permission error          | "permission denied", "cannot execute"                                                    | Yes       | No           | `chmod +x`, re-run                                                                                                                                                                                                                   |
| Timing/availability       | "product not available", "product not found" (just created), "order creation failed"     | Wait only | Yes (10–30s) | Retry same script unchanged                                                                                                                                                                                                          |
| Transient API             | 502/503/504, connection timeout                                                          | Wait only | Yes (10s)    | Retry same script unchanged                                                                                                                                                                                                          |
| Auth error                | "authentication failed", "not authenticated", "401"                                      | No        | No           | Report immediately. Do not retry. Local: user re-authenticates via SSO and re-invokes. Cloud: set E2E_ADMIN_PASSWORD and E2E_ADMIN_USER_TOKEN.                                                                                       |
| Validation/backend        | "400", "validation failed"                                                               | Maybe     | No           | If the message names a field ("field X is invalid", "missing required field Y"), treat as fixable — edit and re-run. If it names a business rule or entity state ("brand not eligible", "order already exists"), report immediately. |
| Logic error               | Wrong token, missing dependency                                                          | No        | No           | Report to user                                                                                                                                                                                                                       |

## Example: Successful Execution

**Input:**

```json
{
  "script_path": "data/common/e2e/seed_artisan_candles/seed_artisan_candles.sh",
  "environment": "sandbox"
}
```

**Output:**

```json
{
  "success": true,
  "run_script_command": "./run_script sandbox data/common/e2e/seed_artisan_candles",
  "run_script_exit_code": 0,
  "credentials": {
    "brands": [
      {
        "name": "Artisan Candles",
        "token": "br_abc123",
        "email": "brand@faire-test.com",
        "password": "TempPass123!"
      }
    ],
    "retailers": [
      {
        "name": "The Gift Shop",
        "token": "rt_xyz789",
        "email": "retailer@faire-test.com",
        "password": "TempPass456!"
      }
    ],
    "products": [{ "id": "prod_001", "name": "Lavender Candle" }]
  },
  "errors": []
}
```

## Example: Syntax Error (Fixable)

```json
{
  "success": false,
  "errors": [
    {
      "type": "syntax_error",
      "message": "Bash syntax error at line 23: unexpected token `)'",
      "fixable": true,
      "suggestion": "Fix bash syntax error in data/sandbox/admin/seed_retailers.sh at line 23."
    }
  ]
}
```

## Example: Invalid tokenAlias Format (Fixable)

The backend reuses `tokenAlias` as the brand's URL slug ("link") via `getBrandLinkForCreation` (`packages/core/data-creation-tools/src/brand/lib/brandLink.ts` in `Faire/frontend`). Any value with uppercase, underscores, hyphens, or spaces triggers this opaque error:

**Reproducer:**

```json
{
  "tokenAlias": "PR_61711_BRAND_PRE",
  "info": { "brand_name": "Pre-Referral Test Brand" }
}
```

```text
$ faire create brand --template brand_1.json
ERROR: 400 — "The link must be letters (all lowercase) and digits only."
```

**Output:**

```json
{
  "success": false,
  "errors": [
    {
      "type": "template_error",
      "message": "Invalid tokenAlias \"PR_61711_BRAND_PRE\": tokenAlias is reused as the brand's URL slug and must match ^[a-z0-9]{2,50}$. Backend rejected with: 400 — \"The link must be letters (all lowercase) and digits only.\"",
      "fixable": true,
      "suggestion": "Run plugins/data-seeder/skills/data-seeding/scripts/sanitize-token-alias.sh \"PR_61711_BRAND_PRE\" (auto-sanitizes to \"pr61711brandpre\") or replace with a regex-valid alias such as \"pr61711prereferral\"."
    }
  ]
}
```

## Example: Authentication Error (Not Fixable)

```json
{
  "success": false,
  "errors": [
    {
      "type": "auth_error",
      "message": "Not authenticated for environment prerelease",
      "fixable": false,
      "suggestion": "Local: SSO confirm only, then retry. Cloud: set E2E_ADMIN_PASSWORD and E2E_ADMIN_USER_TOKEN."
    }
  ]
}
```
