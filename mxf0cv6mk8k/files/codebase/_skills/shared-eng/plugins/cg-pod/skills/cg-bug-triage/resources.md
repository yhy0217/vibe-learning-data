<!-- markdownlint-disable MD034 -->

# CG Bug Triage — Resources

Canonical links for **engineer-assisted** CG triage. Process lives in Notion;
the agent helps research and draft — the engineer approves every write.

Open these when assisting triage; do not rely on memory.

## Tracker boards & queries

Jira boards, filters, JQL, and MCP tool mappings live in
[adapters/jira.md](adapters/jira.md).

## Notion — triage process

| Doc                                            | URL                                                       |
| ---------------------------------------------- | --------------------------------------------------------- |
| Triaging Tickets (process overview)            | https://app.notion.com/p/03fa593d493d4dd5a6145a4ed93ae165 |
| Ticket assignment                              | https://app.notion.com/p/7bd3c8168c3f4c629e4a6d8040fcc361 |
| Q&A Bug & CA assignment / prioritization       | https://app.notion.com/p/2882efb5c25a8088afeae37ec98e29f8 |
| After P0/P1 — notify engineer (parent callout) | https://app.notion.com/p/28b2efb5c25a80678084d816afdf82fa |
| Bug Assignment Rotation (database)             | https://app.notion.com/p/2882efb5c25a804383f9e612187e9b6b |
| Rotation data source                           | `collection://2882efb5-c25a-80c1-a9ce-000b9a28ffc5`       |
| Definition of Ready                            | https://app.notion.com/p/422c36fd548b4e91810d97662e605f8b |
| Issue Triage, Prioritization & SLAs            | https://app.notion.com/p/8580a679a344469a8287aef3da4ef208 |
| JIRA Ticket Types                              | https://app.notion.com/p/c23545eca3934057af7561a5ccbb5a71 |
| Story Points                                   | https://app.notion.com/p/f314ea2fbb7d43f7a6f369a21ce7e1f5 |
| DRI-ship notes (epics/projects)                | https://app.notion.com/p/2482efb5c25a80749da0d29469c627a2 |
| Brand Catalog Growth Pod hub                   | https://app.notion.com/p/1813c4ecbe264216b964d2af29199c14 |

### Rotation query

```sql
SELECT url, Name, Email, Discipline, "Next up", "Order"
FROM "collection://2882efb5-c25a-80c1-a9ce-000b9a28ffc5"
ORDER BY "Order", Name
```

**Next up** checkbox: `__YES__` / `__NO__` via `notion-update-page`.

## Ownership source of truth

Canonical ProductArea → pod mapping lives in **Faire/backend** (not this repo).
`product_area.proto` is canonical for **both** backend and frontend — the FE
`ProductArea.ts` file is a generated mirror only (via `@protobufOption (pod)` JSDoc).
Do not invent enum values — look them up.

| Resource                                                      | Path / URL                                                                                                          |
| ------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------- |
| ProductArea enum + `(pod)` (canonical BE+FE)                  | `protos/protos-backend-logging/src/main/proto/faire/logging/product_area.proto`                                     |
| Pod enum + optional `(jiraNameOverride)`                      | `protos/protos-backend-logging/src/main/proto/faire/logging/pod.proto` (override on 6 of 220 pods only)             |
| Kotlin usage                                                  | `com.faire.core.logging.proto.ProductArea` via `@TagProductArea(ProductArea.…)` on handlers                         |
| FE ProductArea mirror (**generated — verify against proto.**) | `packages/web-api/types-observability-api/src/faire/logging/ProductArea.ts`                                         |
| FE file ownership                                             | `.productarea.yml` + `faire blame <file> --why`                                                                     |
| CG pod identity                                               | `FAIRE_POD_BRAND_CATALOG_GROWTH` / Jira `"pod[dropdown]" = "Brand Catalog Growth"` (derived; no `jiraNameOverride`) |
| Who owns what                                                 | https://dev.faire.team/tools/who-owns-what                                                                          |

**Backend:** handler → `@TagProductArea` → `product_area.proto` `(pod)` → Jira pod
name: `jiraNameOverride` if present on the pod enum, else title-case the enum with
`FAIRE_POD_` stripped (per `Pod.friendlyName` in
`build-logic/faire-product-areas/.../product_area/Pod.kt`).

**Frontend:** route/component file → `faire blame` / `.productarea.yml` →
**ProductArea enum name** → resolve enum → `(pod)` in backend `product_area.proto`
(**not** the generated `.ts` file). Offline fallback only:
`packages/web-api/types-observability-api/src/faire/logging/ProductArea.ts`
(**generated mirror — verify against proto.**).

## Slack / Pulse / metrics

| Resource                                      | URL / ID                                                    |
| --------------------------------------------- | ----------------------------------------------------------- |
| Pod Slack                                     | `#pod-brand-catalog-growth` (`C063MS5FWQP`)                 |
| Pulse / debt Slack channel (Jira Bot threads) | `C064BHQ7LMU`                                               |
| Weighted Issues Debt (Mode)                   | https://data.faire.team/mode/reports/5602f96e249d           |
| Team Pulse metrics                            | https://dev.faire.team/pulse/FAIRE_POD_BRAND_CATALOG_GROWTH |
| Who owns what (pod routing)                   | https://dev.faire.team/tools/who-owns-what                  |

## Priority cheat sheet (from SLA doc)

| Priority      | SLA                               |
| ------------- | --------------------------------- |
| P0            | Immediately                       |
| P1            | 3 business days                   |
| P2            | 14 days                           |
| P3            | 60 days                           |
| Unprioritized | Prioritize within 2 business days |

Escalation cues: ZD ≥10 broken-workflow → P0; ZD 4–9 → P1; fatal Top10 CUJ (any volume) → min P1; HVHP listing break → elevate.

Labels: add `triaged` when ready; use `needs-information` when blocked; `express` sparingly for P1 / critical P2.
