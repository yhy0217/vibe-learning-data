# `PostOrderSummaryCalculator` — worked example

Real content from `backend/backend-orders/src/main/kotlin/com/faire/orders/post_order_summary/PostOrderSummaryCalculator.kt`
as of the July 2026 cycle, showing both places a new market constant must be added.

## The exhaustive `when` block

```kotlin
when (discount.type) {
    // ... other branches ...

    FAIRE_MARKET_JANUARY_2024,
    FAIRE_MARKET_JANUARY_2025,
    FAIRE_MARKET_JANUARY_2026,
    FAIRE_WINTER_MARKET_2021,
    FAIRE_WINTER_MARKET_2021_APPAREL_PREORDER_FREE_SHIPPING,
    FAIRE_WINTER_MARKET_2022,
    FAIRE_WINTER_MARKET_2023,
    -> SummaryItem.Type.FAIRE_WINTER_MARKET

    FAIRE_MARKET_JULY_2023,
    FAIRE_MARKET_JULY_2024,
    FAIRE_MARKET_JULY_2025,
    FAIRE_MARKET_JULY_2026,
    FAIRE_SUMMER_MARKET_2020,
    FAIRE_SUMMER_MARKET_2021,
    FAIRE_SUMMER_MARKET_2022,
    -> SummaryItem.Type.FAIRE_SUMMER_MARKET
}
```

A new `FAIRE_MARKET_JANUARY_*` value joins the first list (comma-separated, any position);
`FAIRE_MARKET_JULY_*` joins the second. The `when` is intentionally exhaustive, so a missed
addition here is a compile error — you can't silently skip this one.

## The companion sets (silent to skip — no compile error)

```kotlin
companion object {
    val FAIRE_SUMMER_MARKET_DISCOUNT_TYPES = setOf(
        FAIRE_MARKET_JULY_2023,
        FAIRE_MARKET_JULY_2024,
        FAIRE_MARKET_JULY_2025,
        FAIRE_MARKET_JULY_2026,
        FAIRE_SUMMER_MARKET_2020,
        FAIRE_SUMMER_MARKET_2021,
        FAIRE_SUMMER_MARKET_2022,
    )
    val FAIRE_WINTER_MARKET_DISCOUNT_TYPES = setOf(
        FAIRE_MARKET_JANUARY_2024,
        FAIRE_MARKET_JANUARY_2025,
        FAIRE_MARKET_JANUARY_2026,
        FAIRE_WINTER_MARKET_2021,
        FAIRE_WINTER_MARKET_2021_APPAREL_PREORDER_FREE_SHIPPING,
        FAIRE_WINTER_MARKET_2022,
        FAIRE_WINTER_MARKET_2023,
    )
}
```

Same membership rule as the `when` block above — add the new value to exactly one set, matching
whichever list you added it to in the `when` block. These two lists must stay in sync with each
other; a mismatch (present in one, not the other) is a real bug this skill must not introduce.
