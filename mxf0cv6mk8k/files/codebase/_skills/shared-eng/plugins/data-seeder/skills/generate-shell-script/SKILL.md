---
name: generate-shell-script
description: >
  Generate bash scripts that orchestrate data creation. For repo-backed runs, use the
  data-seeder `create_data_from_template` helper. Called by `data-seeding` after templates
  and `data_template.json` are ready. Does not execute scripts or open PRs.
user-invocable: false
metadata:
  id: 352ae11f-3194-4920-8be5-756bbe4e60d1
  version: 9
  product_area: e2e_infrastructure
---

# Generate Shell Script Skill

## Role

Generate bash scripts that run data seeding by:

1. Running the correct command for the workflow mode:
   - Temporary: `faire create data --template` (only if a script file is actually needed)
   - Repo-backed: `utils/create_data_from_template.sh` helper
2. Running standalone `faire create` commands for entities not in the data template
3. Sourcing the `.env` file and displaying credentials

**All generated scripts MUST export `IS_E2E_TEST=true` and `IS_DATA_SEEDER=true` before any data creation commands.**

## Repository requirement

For local/temporary runs, generated scripts can live under `./tmp/data-seeder/[slug]/` and should call `faire create data` directly.

For persistent data, generate executable scripts only inside a real data-seeder checkout and use the repo-native `create_data_from_template` helper. This preserves the format expected by CI and existing scripts such as `data/prerelease/brand-partnerships/brand-partnerships.sh`.

## Input

```json
{
  "dataTemplate": {
    "path": "data/common/e2e/data_template.json",
    "entities": ["brands", "retailers", "products"]
  },
  "standaloneEntities": {
    "orders": [
      {
        "retailer": "$RETAILER_1",
        "brand": "$BRAND_1",
        "product": "$PRODUCT_1",
        "orderState": "DELIVERED"
      }
    ]
  },
  "environment": "prerelease",
  "useCase": "e2e",
  "scriptPath": "data/common/e2e/e2e.sh"
}
```

## Script Structure

### 1. Header and setup

```bash
#!/bin/bash
set -e

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DEFAULT_ENV="${DEFAULT_ENV:-prerelease}"
TARGET_ENVIRONMENT="${1:-$DEFAULT_ENV}"
```

### 2. Choose script format

If `DATA_SEEDER_SCRIPT_FORMAT` is set, it must be `create_data_from_template` or
`direct_faire_create_data` — use it. Otherwise: `scriptPath` starts with `data/` →
`create_data_from_template`; starts with `tmp/` or `./tmp/` → `direct_faire_create_data`;
any other prefix → ask the caller: `scriptPath <value> does not start with data/ or tmp/. Should this be create_data_from_template (repo-backed) or direct_faire_create_data (local)? Set DATA_SEEDER_SCRIPT_FORMAT to proceed.`

### 3. Local/temporary script format

Use this format for local runs:

```bash
OUTPUT_DIR="/tmp/data-seeder/[use-case-slug]"
mkdir -p "$OUTPUT_DIR"

export TARGET_ENVIRONMENT
export URL="${2:-https://www.prerelease.faire.com}"
export DEFAULT_ENV=$TARGET_ENVIRONMENT
export IS_E2E_TEST=true
export IS_DATA_SEEDER=true
export SANDBOX_URL=$URL

faire create data \
    --template "$SCRIPT_DIR/data_template.json" \
    --output "$OUTPUT_DIR/.env"

source "$OUTPUT_DIR/.env"
```

### 4. Persistent script format

Use this repo-native format for persistent data-seeder PRs. The script should live beside `data_template.json`.

```bash
DEFAULT_ENV="${DEFAULT_ENV:-prerelease}"
TARGET_ENVIRONMENT="${1:-$DEFAULT_ENV}"
URL="${2:-https://www.prerelease.faire.com}"

REPO_ROOT="$SCRIPT_DIR"
while [ ! -f "$REPO_ROOT/utils/create_data_from_template.sh" ] && [ "$REPO_ROOT" != "/" ]; do
  REPO_ROOT="$(cd "$REPO_ROOT/.." && pwd)"
done
if [ ! -f "$REPO_ROOT/utils/create_data_from_template.sh" ]; then
  echo "ERROR: utils/create_data_from_template.sh not found above $SCRIPT_DIR" >&2
  exit 1
fi
source "$REPO_ROOT/utils/create_data_from_template.sh"

export TARGET_ENVIRONMENT URL
export DEFAULT_ENV=$TARGET_ENVIRONMENT
export IS_E2E_TEST=true
export IS_DATA_SEEDER=true
export SANDBOX_URL=$URL

create_data_from_template \
    "[Use Case]" \
    "data_template.json" \
    "[output-dir-name]" \
    "Creating [description]" \
    "$SCRIPT_DIR"

source "$ENV_FILE"
```

Do not use `faire create data --template` in scripts intended to be committed to the data-seeder repo unless you are intentionally updating a legacy local-only draft script. Do not use `yarn faire`.

Do not add `faire login`, `faire sso`, or any SSO/auth command to generated scripts.
Authentication is handled by the caller.

### 5. Standalone entity commands (only if needed)

For entities not in the data template, use standalone `faire create` commands. To discover what's available:

```bash
faire create --help
```

Or use `standaloneOnlyEntities` from `discover-faire-data-capabilities`.

### 6. Reference contract for env var names

Copy the entity `label` exactly, then append `_` + 1-based index + `_TOKEN` (and `_EMAIL` /
`_PASSWORD` as needed): `label: "RETAILER"` → `$RETAILER_1_TOKEN`,
`label: "PRIMARY_RETAILER"` → `$PRIMARY_RETAILER_1_TOKEN`. Never start at `_0`. Never add a
use-case prefix that is not already in the label.

### 7. Keep scripts minimal

After sourcing the `.env` file, only add commands the user explicitly requested (standalone
`faire create` calls or a credential echo). Do not add `validate_tokens`, health checks, or
other boilerplate unless the user asks for it by name.

See `references/example-scripts.md` for a simple E2E script and a script with standalone entities (orders + conversations).
