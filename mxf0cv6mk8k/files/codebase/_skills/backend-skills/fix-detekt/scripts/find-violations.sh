#!/bin/bash
# Find all files in a baseline that have a specific violation type

set -e

if [ "$#" -ne 2 ]; then
  echo "Usage: $0 <path-to-detekt-baseline.xml> <rule-name>"
  echo "Example: $0 backend/backend-orders/src/main/kotlin/detekt-baseline.xml LargeClass"
  exit 1
fi

BASELINE_FILE="$1"
RULE_NAME="$2"

if [ ! -f "$BASELINE_FILE" ]; then
  echo "Error: File not found: $BASELINE_FILE"
  exit 1
fi

echo "Finding $RULE_NAME violations in: $BASELINE_FILE"
echo ""

# Extract file names for specific rule
grep '<ID>' "$BASELINE_FILE" |
  grep "^[[:space:]]*<ID>$RULE_NAME:" |
  sed 's/.*<ID>[^:]*:\([^$]*\)\$.*/\1/' |
  sort -u |
  awk '{printf "- %s\n", $1}'

COUNT=$(grep '<ID>' "$BASELINE_FILE" | grep -c "^[[:space:]]*<ID>$RULE_NAME:" || echo 0)
echo ""
echo "Total $RULE_NAME violations: $COUNT"
