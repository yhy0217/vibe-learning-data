# Codebase & Project Context Snapshot Manifest

Generated: 2026-12-22T20:12:37.216Z

## Sources

| Source | Repo / Origin | Branch / Ref | Commit / Date | Destination |
| --- | --- | --- | --- | --- |
| Main backend snapshot | `/Users/hanyu.yao/Codes/local/backend-fbf-345538-stack` | `hanyu.yao/fbf-345538-product-option-variation-consumer-sync` | `bd30287480c7` (2026-12-21) | `files/codebase/` |
| Platform configs | `/Users/hanyu.yao/Codes/local/platform-configs` | `main` | `49f0964921` (2026-11-14) | `files/codebase/_repos/platform-configs/` |
| Datascience (sparse) | `Faire/datascience` | `master` | `be865ae` (2026-12-22) | `files/codebase/_repos/datascience/` |
| Open PR snapshots | `Faire/backend` via `gh` | M1.1 (#339344..#339384) + M1.3 (#334352) | 2026-12-22 | `files/codebase/_pr-stacks/` |
| Notion (7 pages) | Notion MCP | Live fetch | 2026-12-22 | `files/codebase/_docs/notion/` |
| Linear (P-FBG-4377 + 15 issues) | Linear MCP | Live fetch | 2026-12-22 | `files/codebase/_docs/linear/` |
| Slack (2 threads) | Slack MCP | Live fetch | 2026-12-22 | `files/codebase/_docs/slack/` |
| Local docs & reference map | `~/Codes/*.md` + uploaded map | Local copy | 2026-12-22 | `files/codebase/_docs/` |
| Datadog dashboards | UI-managed dashboards | Links + export command | 2026-12-22 | `files/codebase/_docs/datadog/dashboards.md` |

## Backend Directories Included

- `shipping`: 2029 files (source tracked: 2032)
- `core/core-events`: 360 files (source tracked: 360)
- `core/core-jobs`: 181 files (source tracked: 181)
- `misk-core`: 484 files (source tracked: 484)
- `backfila/client`: 78 files (source tracked: 78)
- `catalogs`: 5042 files (source tracked: 5044)
- `shop-integration/shop-integration-brands-shopify`: 1535 files (source tracked: 1536)
- `backend/backend-products`: 871 files (source tracked: 872)
- `carts`: 2039 files (source tracked: 2039)
- `layout`: 4680 files (source tracked: 4683)
- `.cursor/rules/generated/standards`: 5 files (source tracked: 5)
- `styleguide`: 35 files (source tracked: 35)
- `protos/src/main/proto/faire/event`: 4 files (source tracked: 4)
- `protos/src/main/proto/faire/shipping`: 33 files (source tracked: 33)
- `protos/src/main/proto/faire/catalogs/products`: 13 files (source tracked: 13)
- Root & proto guides: `AGENTS.md`, `protos/AGENTS.md`

## Known External Items Not Auto-Exportable

1. **Cursor cloud store docs** (`/cursor/stores/bc-83813263-7028-464e-8560-a61b1acf4894/`, 9 files referenced in Part A.2): reside in Cursor cloud storage, not on this machine. Local counterparts (`product-replication-to-shipping-handoff.md`, `design_doc.md`, `shipping-replication-thread.md`) are copied under `_docs/local/`.
2. **Datadog UI dashboards** (4 dashboards: `hr7-3zc-u3e`, `gsu-das-xw4`, `haf-tpi-dj7`, `uaw-9e2-9py`): require `DD_API_KEY` + `DD_APP_KEY` or manual UI export. Links and ready-to-run `curl` script are in `_docs/datadog/dashboards.md`. Code-defined Datadog Terraform monitors are copied under `_repos/platform-configs/`.
