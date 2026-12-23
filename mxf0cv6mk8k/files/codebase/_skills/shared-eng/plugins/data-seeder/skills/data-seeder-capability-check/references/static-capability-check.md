# Static capability check (no Faire API)

Use this content directly for Step 3 of `data-seeder-capability-check`. Prefer reading
TypeScript and existing seed patterns over any live environment. No extra Read of this file.

## Frontend paths (Strategy 2)

When `FRONTEND_PATH` points to a validated checkout, use the commands below. When frontend
source remains unavailable after Step 2's temporary-checkout fallback, do not run these commands;
record each source-dependent need as `"status": "missing"` with
`"evidence": "inconclusive — frontend source unavailable: REASON"` so the assigned frontend
agent can verify it on the capability-build ticket.

### Commands (`faire create <entity>`)

```bash
ls "${FRONTEND_PATH}/packages/internal-tools/faire-cli/src/commands/create/"
```

Each `.ts` file (except shared helpers) is typically one create subcommand. Read
`data.ts` for `DataTemplate` / V2 entity lists (`brands`, `retailers`, `orders`,
`conversations`, `returnOrders`, `flashSales`, …).

```bash
rg -n 'export.*(Schema|Command)|DataTemplate|entitiesInDataTemplate' \
  "${FRONTEND_PATH}/packages/internal-tools/faire-cli/src/commands/create/"
```

### Data creation tools

```bash
ls "${FRONTEND_PATH}/packages/core/data-creation-tools/"
rg -n 'enum |export (async )?function|Schema' \
  "${FRONTEND_PATH}/packages/core/data-creation-tools/src" \
  --glob '*.ts' \
  | head -200
```

Inspect entity folders that match the request (`brand/`, `retailer/`, `product/`,
`order/`, etc.). Prefer exported builders and schemas over comments.

### Matching rules

A capability is present only when a specific file path and symbol name confirm it. Absence of
evidence is evidence of absence — mark missing, not present.

| Requested need                      | Treat as **present** when…                                                                                                                 | Treat as **missing** when…                                                                                                       |
| ----------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------ | -------------------------------------------------------------------------------------------------------------------------------- |
| Brand / retailer / product create   | Create command + template/schema exist in faire-cli / data-creation-tools                                                                  | No command and no builder for the entity                                                                                         |
| Standard order states               | `orderState` enum includes the state in CLI/template schema                                                                                | State only exists on random-sample `faire orders` path, not create                                                               |
| Issue reports (DAMAGED / …)         | Treat as **present** only when a dedicated create/template path exists **or** the user explicitly allows a post-step (exact phrases below) | No dedicated tool/template **and** user did not explicitly allow post-steps; also missing for clawback init / admin2-only states |
| Flash sales                         | `flashSales` / return-order chain types exist in data template schema                                                                      | No flash-sale types or helpers                                                                                                   |
| Copy brand/retailer                 | Copy flows exist in CLI or data-seeder `copy-entity` patterns                                                                              | No copy path for the entity type                                                                                                 |
| Field/enum value (locale, NET60, …) | Enum or zod/yup option lists the value                                                                                                     | Value not in schema; do not invent                                                                                               |

#### Issue-report post-step detection

Treat the request as **allowing post-steps** only when the user explicitly says one of:

- "post-step is fine"
- "API call after seeding is OK" / "API post-step is OK"
- "manual `faire api call` after create is fine"
- or an unambiguous equivalent that names a post-create API/manual step as acceptable

If the user says "declarative", "in the template", "in `data_template`", or **says nothing** about
post-steps, treat as requiring declarative / dedicated-tool support. Mark **missing** when no
dedicated issue-report create command or `issueReports[]` (or equivalent) template path exists.

When plugin docs (`data-seeding` references) mark a state as **admin2-only**, classify it
**missing** for automated seeding even if a read API exists.

## Data-seeder repo signals

With `DATA_SEEDER_PATH` set:

```bash
# Existing seed layouts and entity patterns
ls "${DATA_SEEDER_PATH}/data" 2>/dev/null
rg -l 'create_data_from_template|flashSales|orders|issue' \
  "${DATA_SEEDER_PATH}/data" 2>/dev/null | head -50
```

Use these as **examples of supported shapes**, not as proof that a brand-new capability
exists. Frontend TypeScript remains the capability ground truth.

## Evidence notes

For every capability row, cite:

1. File path(s) under frontend (and optionally data-seeder)
2. Symbol or schema name when known
3. One-line rationale

Never mark a capability present based solely on "S3 capabilities JSON" or a successful
API read.
