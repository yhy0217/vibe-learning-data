package com.faire.pdp.producers.suggested_orders

/** A reason a card or the whole section is withheld, as opposed to a [SuggestedOrderDrift] that costs one row. */
internal enum class SuggestedOrdersSuppression {
    PRODUCT_CUSTOMIZABLE,
    NOTHING_RESOLVED,
    TOO_FEW_FOR_SALE,
    NOTHING_ORDERABLE,
    IDENTICAL_OPTION_SET,
}
