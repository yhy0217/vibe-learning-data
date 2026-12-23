# Generate Shell Script — Example Scripts

## Local-only simple E2E script (no standalone entities)

```bash
#!/bin/bash
set -e

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DEFAULT_ENV="${DEFAULT_ENV:-prerelease}"
TARGET_ENVIRONMENT="${1:-$DEFAULT_ENV}"
URL="${2:-https://www.prerelease.faire.com}"
OUTPUT_DIR="/tmp/data-seeder/e2e"

echo "=========================================="
echo "Starting E2E Data Seeding"
echo "Environment: $TARGET_ENVIRONMENT"
echo "=========================================="

mkdir -p "$OUTPUT_DIR"
export TARGET_ENVIRONMENT
export URL
export DEFAULT_ENV=$TARGET_ENVIRONMENT
export IS_E2E_TEST=true
export IS_DATA_SEEDER=true
export SANDBOX_URL=$URL

faire create data \
    --template "$SCRIPT_DIR/data_template.json" \
    --output "$OUTPUT_DIR/.env"

source "$OUTPUT_DIR/.env"

echo "=========================================="
echo "Seeding completed successfully!"
echo ""
echo "Brand: $BRAND_1_TOKEN ($BRAND_1_EMAIL / $BRAND_1_PASSWORD)"
echo "Retailer: $RETAILER_1_TOKEN ($RETAILER_1_EMAIL / $RETAILER_1_PASSWORD)"
echo "=========================================="
```

---

## Persistent data-seeder repo script

Use this format for files committed under `data/common/`, `data/prerelease/`,
or `data/sandbox/` in the data-seeder repo.

```bash
#!/bin/bash
set -e

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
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
    "Brand Partnerships" \
    "data_template.json" \
    "brand-partnerships" \
    "Creating brand partnerships data" \
    "$SCRIPT_DIR"

source "$ENV_FILE"

echo "Seeding completed successfully!"
```

---

## Local-only script with standalone entities (orders + conversations)

```bash
#!/bin/bash
set -e

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DEFAULT_ENV="${DEFAULT_ENV:-prerelease}"
TARGET_ENVIRONMENT="${1:-$DEFAULT_ENV}"
URL="${2:-https://www.prerelease.faire.com}"
OUTPUT_DIR="/tmp/data-seeder/admin"

echo "=========================================="
echo "Starting Admin Data Seeding"
echo "Environment: $TARGET_ENVIRONMENT"
echo "=========================================="

mkdir -p "$OUTPUT_DIR"
export TARGET_ENVIRONMENT
export URL
export DEFAULT_ENV=$TARGET_ENVIRONMENT
export IS_E2E_TEST=true
export IS_DATA_SEEDER=true
export SANDBOX_URL=$URL

faire create data \
    --template "$SCRIPT_DIR/data_template.json" \
    --output "$OUTPUT_DIR/.env"

source "$OUTPUT_DIR/.env"

echo "✓ Brands and retailers created"

echo "Creating test order..."
faire create order \
  --retailer "$RETAILER_1_TOKEN" \
  --brand "$BRAND_1_TOKEN" \
  --product "$PRODUCT_1_TOKEN" \
  --state "PROCESSING" \
  --env "$DEFAULT_ENV"

echo "✓ Order created"

echo "Creating conversation..."
faire create conversation \
  --sender "$RETAILER_1_TOKEN" \
  --recipient "$BRAND_1_TOKEN" \
  --env "$DEFAULT_ENV"

echo "✓ Conversation created"

echo "=========================================="
echo "Seeding completed successfully!"
echo ""
echo "Brand: $BRAND_1_TOKEN ($BRAND_1_EMAIL)"
echo "Retailer: $RETAILER_1_TOKEN ($RETAILER_1_EMAIL)"
echo "=========================================="
```

## Standalone Command Reference

```bash
# Review
faire create review \
  --brand "$BRAND_1_TOKEN" \
  --retailer "$RETAILER_1_TOKEN" \
  --rating 5 \
  --env "$DEFAULT_ENV"
```
