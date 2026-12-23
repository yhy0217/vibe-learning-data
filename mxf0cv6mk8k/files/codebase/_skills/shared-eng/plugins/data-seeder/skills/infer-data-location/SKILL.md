---
name: infer-data-location
description: >
  Infer the correct data directory (common, prerelease, sandbox) for data seeding templates and scripts.
  Called by `data-seeding` before any files are created. Determines
  whether data should run on both environments (common), prerelease only, or sandbox only based on
  the use case and user's request.
user-invocable: false
metadata:
  id: ac2d36ed-dd67-4d04-aa19-8f45501aa1a9
  version: 3
  product_area: e2e_infrastructure
---

# Infer Data Location Skill

## Role

The input is the raw user message as received by `data-seeding`, plus the optional `use_case`
string from `parse-request` (e.g. `e2e`, `admin`, `faire-plus`). Return the inference directly.
Set `needs_user_confirmation: true` only when the user requests mutually exclusive targets in
the same prompt — for example both "sandbox only" and "prerelease only". All other conflicts
are resolved by the precedence rules below without asking.

## Output

```json
{
  "location": "common" | "prerelease" | "sandbox",
  "directory": "data/common/e2e/",
  "reasoning": "E2E testing should run on both prerelease and sandbox environments",
  "runs_on": ["prerelease", "sandbox"],
  "needs_user_confirmation": false
}
```

`directory` is `data/<location>/<use_case>/`, with `use_case` defaulting to `e2e` when absent.
Example: location=prerelease, use_case=e2e → `data/prerelease/e2e/`.

## Decision Logic

### Use `data/common/` when

- Data needed in both prerelease and sandbox
- User explicitly asks for both environments or shared/common data

**Keywords:** "common", "shared", "both environments", "prerelease and sandbox"

### Use `data/prerelease/` when

- User explicitly says "prerelease" or "pre-release" (explicit environment wins over use-case defaults)
- No environment is mentioned (default)
- General testing (e2e, android, pos) with no environment-specific requirements
- Customer support / CS tools testing
- Fulfilled by Faire (FBF) testing
- Features in prerelease deployment only

**Keywords:** "prerelease", "pre-release", "customer support", "customer-support", "FBF", "fulfilled by faire"

### Use `data/sandbox/` when

- Admin user creation (sandbox has separate admin)
- Faire Plus features
- User explicitly says "sandbox"

**Keywords:** "sandbox", "sbx", "admin user", "faire plus", "faire+"

### Use-case-to-location map

| Use case             | Default location |
| -------------------- | ---------------- |
| `e2e`                | `prerelease`     |
| `android`            | `prerelease`     |
| `pos`                | `prerelease`     |
| `customer-support`   | `prerelease`     |
| `fulfilled-by-faire` | `prerelease`     |
| `admin`              | `sandbox`        |
| `faire-plus`         | `sandbox`        |

When in doubt, default to `data/prerelease/`. Use `data/common/` only when the user wants data seeded into both prerelease and sandbox.

**Precedence:** explicit environment beats use-case mapping. Example: `prerelease, admin, temp` resolves to `data/prerelease/admin/` without asking, even though `admin` alone maps to sandbox.

## Workflow

1. Infer location from prompt and use case
2. If explicit environment and use case point to different locations, apply the precedence rule and continue. Do not ask the user to choose.
3. Return the inferred location. Set `needs_user_confirmation: true` only when the user explicitly asks for incompatible targets, such as both `sandbox only` and `prerelease only` in the same request.

Optional status text:

```text
Based on your request: "[prompt]"

Using:
📁 data/[location]/[use_case]/

This means the data will run on: [environments]

Reasoning: [explanation]
```

See `references/examples-and-decision-tree.md` for a full decision tree and worked examples for each scenario (e2e, CS, admin, android, FBF, Faire Plus, explicit overrides).
