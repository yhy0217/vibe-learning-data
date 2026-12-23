#!/bin/bash
# Analyze a detekt baseline file to show violation counts by rule

set -e

if [ "$#" -ne 1 ]; then
  echo "Usage: $0 <path-to-detekt-baseline.xml>"
  echo "Example: $0 backend/backend-orders/src/main/kotlin/detekt-baseline.xml"
  exit 1
fi

BASELINE_FILE="$1"

if [ ! -f "$BASELINE_FILE" ]; then
  echo "Error: File not found: $BASELINE_FILE"
  exit 1
fi

echo "Analyzing baseline: $BASELINE_FILE"
echo ""

# Extract rule names from IDs and count occurrences
echo "Violation counts by rule:"
echo "========================"
grep '<ID>' "$BASELINE_FILE" |
  sed 's/.*<ID>\([^:]*\):.*/\1/' |
  sort |
  uniq -c |
  sort -rn |
  awk '{printf "%-5s %s\n", $1, $2}'

echo ""
echo "Total violations: $(grep -c '<ID>' "$BASELINE_FILE" || echo 0)"
