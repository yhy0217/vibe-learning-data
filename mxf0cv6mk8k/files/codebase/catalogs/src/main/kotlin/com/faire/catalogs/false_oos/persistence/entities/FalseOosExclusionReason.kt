package com.faire.catalogs.false_oos.persistence.entities

/**
 * Reason that a brand explicitly dismissed (i.e. excluded) the false-OOS nudge for a product option.
 *
 * Persisted as the string name in the `false_oos_product_option_exclusion.reason` column.
 */
enum class FalseOosExclusionReason {
    /** The brand confirmed the product is genuinely out of stock. */
    OUT_OF_STOCK,

    /** The brand confirmed the product is discontinued. */
    DISCONTINUED,

    /** The brand reserves this product for its own direct-to-consumer channels. */
    RESERVED_FOR_DTC,

    /** The brand reserves this product for other wholesale channels. */
    RESERVED_FOR_OTHER_WHOLESALE,

    /** The brand is keeping this product out of stock because it has low inventory. */
    LOW_INVENTORY,

    /** The brand selected an "other" reason (free-form text supplied in `reasonText`). */
    OTHER,
}
