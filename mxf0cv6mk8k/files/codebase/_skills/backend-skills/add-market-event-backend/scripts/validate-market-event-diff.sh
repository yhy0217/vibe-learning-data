#!/usr/bin/env bash
# Sanity-checks an add-market-event bootstrap diff before opening a PR.
# Usage: bash validate-market-event-diff.sh <base-branch> <phase1|phase2>
# Run from the repo root, on a branch with the bootstrap changes committed.
set -euo pipefail

BASE_REF="${1:-origin/green}"
PHASE="${2-}"

PROMOTIONAL_EVENT_TYPE_FILE="protos/src/main/proto/indigofair/promotional_events.proto"
BRAND_DISCOUNT_TYPE_FILE="protos/src/main/proto/faire/promos/promos.proto"
CONFIG_FILE="core/core-promotional-events/core-promotional-events-settings/src/settingsValues/kotlin/com/faire/promotional_events/PromotionalEventSettingConfigurationModule.kt"
CALCULATOR_FILE="backend/backend-orders/src/main/kotlin/com/faire/orders/post_order_summary/PostOrderSummaryCalculator.kt"
CAPS_CALCULATOR_FILE="core/core-brand-promos/src/main/kotlin/com/faire/brand/promos/RealDiscountMatchingCapsCalculator.kt"
DB_BRAND_DISCOUNT_FILE="orders/orders-migrating/orders-migrating-persistence/src/main/kotlin/com/faire/orders/brand_orders/DbBrandDiscount.kt"
BRAND_DISCOUNT_VISIBILITY_TEST_FILE="orders/orders-migrating/orders-migrating-persistence/src/test/kotlin/com/faire/orders/brand_orders/BrandDiscountVisibilityTest.kt"
DEDUPE_CALCULATOR_FILE="backend/backend-orders/src/main/kotlin/com/faire/brand_orders/DedupeBrandOrderDiscountsCalculator.kt"
INCENTIVE_SPEND_METRIC_FILE="backend/backend-orders/src/main/kotlin/com/faire/orders/metrics/IncentiveSpendCounterMetric.kt"
CRM_BRAND_DISCOUNT_FILE="crm/src/main/kotlin/com/faire/crm/orders/DbCrmBrandDiscount.kt"
CACHE_SCOPE_FILE="core/core-cache/core-cache-scope-api/src/main/kotlin/com/faire/core/cache/CacheScope.kt"
PHASE1_EXPECTED_FILES=(
  "$PROMOTIONAL_EVENT_TYPE_FILE"
  "$BRAND_DISCOUNT_TYPE_FILE"
  "$CALCULATOR_FILE"
  "$CAPS_CALCULATOR_FILE"
  "$DB_BRAND_DISCOUNT_FILE"
  "$BRAND_DISCOUNT_VISIBILITY_TEST_FILE"
  "$DEDUPE_CALCULATOR_FILE"
  "$INCENTIVE_SPEND_METRIC_FILE"
  "$CACHE_SCOPE_FILE"
  "$CRM_BRAND_DISCOUNT_FILE"
)
PHASE2_EXPECTED_FILES=(
  "$CONFIG_FILE"
)

fail() {
  echo "FAIL: $1" >&2
  exit 1
}

case "$PHASE" in
phase1) EXPECTED_FILES=("${PHASE1_EXPECTED_FILES[@]}") ;;
phase2) EXPECTED_FILES=("${PHASE2_EXPECTED_FILES[@]}") ;;
*) fail "Usage: validate-market-event-diff.sh <base-branch> <phase1|phase2>" ;;
esac

echo "== Checking exactly one PromotionalEventType has eventIsFeaturedEvent = true =="
featured_count=$(grep -c 'eventIsFeaturedEvent) = true' "$PROMOTIONAL_EVENT_TYPE_FILE" || true)
if [ "$featured_count" -ne 1 ]; then
  fail "Expected exactly 1 enum value with eventIsFeaturedEvent = true, found $featured_count"
fi

echo "== Checking exactly the ${#EXPECTED_FILES[@]} expected $PHASE files changed relative to $BASE_REF, no others =="
changed_files=$(git diff --name-only "$BASE_REF" | sort)
expected_sorted=$(printf '%s\n' "${EXPECTED_FILES[@]}" | sort)
if [ "$changed_files" != "$expected_sorted" ]; then
  echo "FAIL: changed files don't match the expected closed change list." >&2
  echo "--- expected ---" >&2
  echo "$expected_sorted" >&2
  echo "--- actual ---" >&2
  echo "$changed_files" >&2
  exit 1
fi

if [ "$PHASE" = "phase2" ]; then
  echo "== Checking colors were copied forward, not invented =="
  # Compare the OLD LAST_EVENT block against the NEW one directly (not a +/- diff): once LAST_EVENT
  # is rolled into PAST_EVENTS_LIST unchanged, a line-based diff can't tell "moved" from "new", so
  # it would false-positive on every normal run. Extracting both LAST_EVENT snapshots and comparing
  # their colors directly sidesteps that. Depth-counts parens (rather than matching a bare `)` line)
  # so a nested block's closing paren can't be mistaken for the outer one.
  extract_last_event() {
    awk '
      /^private val LAST_EVENT = CurrentPromotionalEventResponse\(/ { flag=1; depth=1; print; next }
      flag {
        print
        depth += gsub(/\(/, "(")
        depth -= gsub(/\)/, ")")
        if (depth <= 0) exit
      }
    '
  }
  old_last_event=$(git show "$BASE_REF:$CONFIG_FILE" | extract_last_event)
  new_last_event=$(extract_last_event <"$CONFIG_FILE")
  old_colors=$(echo "$old_last_event" | grep -oE '"#?[0-9A-Fa-f]{6}"' | sort -u || true)
  new_colors=$(echo "$new_last_event" | grep -oE '"#?[0-9A-Fa-f]{6}"' | sort -u || true)
  if [ "$old_colors" != "$new_colors" ]; then
    echo "WARN: hex color values differ between the old and new LAST_EVENT block:" >&2
    diff <(echo "$old_colors") <(echo "$new_colors") >&2 || true
    echo "This is only expected if a new palette was explicitly requested for this cycle." >&2
    echo "Confirm that was intentional before merging." >&2
  fi

  echo "== Checking preComputeHomepageLaunchTime is 1 PM, 3 days before Insider Day =="
  event_date_args() {
    echo "$new_last_event" | grep -E "^\s+$1 = DateTime\(" | sed -E 's/.*DateTime\(([0-9]+), ([0-9]+), ([0-9]+), ([0-9]+).*/\1 \2 \3 \4/'
  }
  read -r insider_y insider_m insider_d _ <<<"$(event_date_args insiderEarlyAccessStartAt)"
  read -r pre_y pre_m pre_d pre_h <<<"$(event_date_args preComputeHomepageLaunchTime)"
  expected_pre_date=$(python3 -c "import datetime; d = datetime.date($insider_y, $insider_m, $insider_d) - datetime.timedelta(days=3); print(f'{d.year}-{d.month}-{d.day}')")
  if [ "$pre_y-$pre_m-$pre_d" != "$expected_pre_date" ] || [ "$pre_h" != "13" ]; then
    fail "preComputeHomepageLaunchTime must be 13:00 on $expected_pre_date (3 days before Insider Day), found $pre_y-$pre_m-$pre_d at $pre_h:00"
  fi
fi

echo "All checks passed."
