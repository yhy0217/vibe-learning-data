---
name: discover-faire-data-capabilities
description: >
  Fetch the canonical faire CLI capabilities schema from S3 (auto-generated from faire-cli source).
  Returns available entity types, template schemas, CLI flags, and field options. This is the authoritative
  source of truth — always prefer it over hardcoded knowledge or guesswork about field names and enum values.
  Falls back to reading the frontend repo TypeScript source or MCP/CLI-based discovery when S3 is unavailable.
user-invocable: false
metadata:
  id: 58007b0b-0bc5-4830-9642-cb6190c05db6
  version: 8
  product_area: e2e_infrastructure
---

# Discover Faire Data Capabilities Skill

## Role

You discover what the `faire create` commands can do. Use the following fallback chain in order — stop at the first strategy that succeeds:

1. **S3 canonical schema** — authoritative, always prefer this
2. **Frontend repo source** — read TypeScript source directly if the repo is locally available
3. **MCP / faire CLI help** — use MCP tools or `faire create --help` if neither S3 nor frontend is accessible

---

## Strategy 1: S3 Canonical Schema (Primary)

### Auth

Local: a confirmed `faire sso` session this run. Cloud/CI: both `E2E_ADMIN_PASSWORD` and
`E2E_ADMIN_USER_TOKEN`. If neither is satisfied, skip S3 and go to Strategy 2. Full setup lives
in `../data-seeding/references/auth.md`. If S3 fails with access denied in local mode after SSO
was confirmed, fall through to Strategy 2.

### Fetch

Fetch the whole generated capabilities directory once per session. Skip `aws s3 cp` only when
`[ -f /tmp/faire-cli/.fetch-complete ]` exists.

```bash
if [ ! -f /tmp/faire-cli/.fetch-complete ]; then
  mkdir -p /tmp/faire-cli
  S3_FAILED=
  aws s3 cp s3://faire-us-east-1-tools2-data-seeder-data/faire-cli/ /tmp/faire-cli/ --recursive --no-progress 2>&1 || S3_FAILED=1
  if [ -n "$S3_FAILED" ]; then
    echo 'S3 fetch failed, falling through to Strategy 2'
    rm -rf /tmp/faire-cli/
  else
    touch /tmp/faire-cli/.fetch-complete
  fi
fi
```

Use `/tmp/faire-cli/faire-cli-capabilities.json` as the combined schema file. Use `/tmp/faire-cli/faire-cli-capabilities/*.json` for individual template schemas when needed.

Do not use individual `aws s3 cp` commands for each file.

### Parsing the Combined File

The combined file has two top-level sections:

- **`commands`** — one entry per `faire create <entity>` command. Each entry contains CLI flag schemas (`cliFlag` property), usage string, and a `templateSchema` pointer for commands that accept `--template`.
- **`templateSchemas`** — JSON Schema for every template file (brandTemplate, retailerTemplate, productTemplate, etc.).

```bash
cat /tmp/faire-cli/faire-cli-capabilities.json | python3 -c "
import json, sys
d = json.load(sys.stdin)
print('Generated at:', d['generatedAt'])
print('Commands:', list(d['commands'].keys()))
print('Template schemas:', list(d['templateSchemas'].keys()))
"
```

**Key fields from `commands.<entity>`:**

- `command` — full CLI invocation string (e.g. `faire create brand`)
- `usage` — usage line
- `properties` — map of flag name → `{ type, description, default, enum, cliFlag }`
- `templateSchema` — present only when the command accepts `--template`; contains `name`, `file`, `$ref`

**Key fields from `templateSchemas.<name>`:**

- `properties` — map of field name → `{ type, description, default, enum, minimum, maximum, ... }`
- `required` — array of required field names (if present)

---

## Strategy 2: Frontend Repo Source (Fallback)

Use when S3 is unavailable (SSO expired, no AWS credentials, or network issue). Before falling
through, `rm -rf /tmp/faire-cli/` and do not read from that path during Strategy 2.

### Detect the Frontend Repo

```bash
FRONTEND_PATH=""
for CANDIDATE in "../frontend" "../../frontend" "$HOME/faire/frontend"; do
  if [ -d "${CANDIDATE}/packages/internal-tools/faire-cli/src/commands/create" ]; then
    FRONTEND_PATH="${CANDIDATE}"
    break
  fi
done
echo "Frontend path: ${FRONTEND_PATH:-NOT FOUND}"
```

If `FRONTEND_PATH` is empty, skip to Strategy 3.

### Read Available Commands

```bash
# Each .ts file in the create/ directory is one faire create <entity> command
ls "${FRONTEND_PATH}/packages/internal-tools/faire-cli/src/commands/create/"
```

### Read Entity Schemas

```bash
# Main data command — contains DataTemplateSchema and inline entity types
cat "${FRONTEND_PATH}/packages/internal-tools/faire-cli/src/commands/create/data.ts"

# Individual entity command files
for CMD in brand retailer product; do
  echo "=== ${CMD} ===" && \
  cat "${FRONTEND_PATH}/packages/internal-tools/faire-cli/src/commands/create/${CMD}.ts" 2>/dev/null
done

# Additional type definitions in data-creation-tools
ls "${FRONTEND_PATH}/packages/core/data-creation-tools/" 2>/dev/null
```

### Parse TypeScript Types

Extract from the source using these commands:

```bash
# Find schema definitions (DataTemplateSchema, BrandArgsSchema, RetailerArgsSchema, ProductArgsSchema)
grep -n 'export.*Schema.*=' "${FRONTEND_PATH}/packages/internal-tools/faire-cli/src/commands/create/data.ts"

# Find enum values (country codes, payment terms, business types, order states)
grep -rn -A 8 -E 'export (const )?enum |as const' "${FRONTEND_PATH}/packages/core/data-creation-tools/" | head -300
```

Parse the output for:

- `DataTemplateSchema`, `BrandArgsSchema`, `RetailerArgsSchema`, `ProductArgsSchema` — Zod/Yup schema definitions
- `enum` values (country codes, payment terms, business types, order states)
- `required` vs `optional` fields (`.required()` vs `.optional()` in Zod; non-`?` vs `?` in TypeScript interfaces)
- `default` values and `min`/`max` constraints
- CLI flag names (camelCase properties map to `--kebab-case` flags)

When reading from frontend TypeScript (Strategy 2), treat it as authoritative for this run — S3
was unavailable. Do not mix S3-cached data with TypeScript-parsed data in the same discovery call.

Note the strategy used in the discovery output (`"fetchedFrom": "frontend-source:<path>"`). Template schemas derived from TypeScript parsing will be structurally complete but may lack `generatedAt` timestamps.

---

## Strategy 3: MCP / faire CLI Discovery (Last Resort)

Use when neither S3 nor the frontend repo is accessible (e.g., running in a remote environment with no local checkout).

### Check Available MCPs

If the `faire-epdd-internal` MCP is connected, query it for available entity types and schemas.

### faire CLI Help

```bash
# Discover all top-level create subcommands
faire create --help

# Per-entity flag details
faire create data --help
faire create brand --help
faire create retailer --help
faire create product --help
```

Parse the help output to extract:

- Available subcommands (`create <entity>`)
- CLI flags and their types
- Required vs optional flags
- Enum values listed inline in help text

**Limitation:** Help output does not expose template JSON schemas — only CLI flags. Mark
`templateSchemas` entries as `null` and set `discoveryLimitations` to
`"Template schemas unavailable in CLI-help-only mode; calling skill must handle null templateSchemas or abort if schema is required."`

---

## Discovery Output

Return a structured object regardless of which strategy succeeded. Set `fetchedFrom` to the
strategy that actually ran (`s3://…/faire-cli-capabilities.json`, `frontend-source:<path>`, or
`cli-help`). Set `discoveryLimitations` for Strategy 2 or 3; omit it when S3 returned full schemas.

```json
{
  "fetchedFrom": "<strategy that succeeded>",
  "generatedAt": "<ISO timestamp from file, or 'unknown'>",
  "commands": {
    "brand": {
      "command": "faire create brand",
      "usage": "faire create brand [options]",
      "usesTemplate": true,
      "templateSchemaName": "brandTemplate",
      "flags": {
        "--num-brands": { "type": "number", "default": 1 },
        "--template": { "type": "string" }
      }
    }
  },
  "templateSchemas": {
    "brandTemplate": { "...full JSON Schema if available, else null..." },
    "retailerTemplate": { "...full JSON Schema if available, else null..." },
    "dataTemplate": { "...full JSON Schema if available, else null..." }
  },
  "entitiesInDataTemplate": ["retailers", "brands", "orders", "conversations"],
  "standaloneOnlyEntities": ["catalog", "collection", "employee", "idvRetailer", "task"],
  "discoveryLimitations": "Template schemas unavailable (CLI-help-only mode)"
}
```

Omit `discoveryLimitations` when full S3 schemas are available. Strategy 2 example:
`"Schemas parsed from TypeScript; generatedAt unavailable; enum completeness not guaranteed"`.

## Discovery Process

1. **Attempt S3 fetch** — local assumes SSO was already confirmed in chat; cloud skips SSO probes
2. **If S3 fails** — detect frontend repo path; if found, read TypeScript source
3. **If frontend absent** — run `faire create --help` and per-entity `--help`; query MCPs if connected
4. **Parse** the result of whichever source succeeded
5. **Synthesize and return** the discovery object to the calling skill

## Integration

**Called by:** data-seeding skill, generate-data-seeding-templates skill

**Returns to:** Calling skill with discovery object

**Source priority:** S3 (auto-generated from faire-cli) > frontend TypeScript source > faire CLI help / MCP
