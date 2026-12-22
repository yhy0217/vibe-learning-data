package com.faire.catalogs.persistence.pricing_parity.msrp_review.entities

/**
 * Persistence encoding of why Brand Match was not confirmed.
 *
 * Constant names are prefixed (`BRAND_MATCH_REASON_*`) because `@Enumerated(EnumType.STRING)`
 * persists those exact names into the deployed `brand_match_reason` column. Renaming a constant
 * would make mixed-version and rollback hydrations fail `Enum.valueOf`. There is no UNKNOWN value:
 * unset is stored as null.
 */
enum class MsrpReviewBrandMatchReason {
    BRAND_MATCH_REASON_SELLER_NOT_FOUND,
    BRAND_MATCH_REASON_THIRD_PARTY,
    BRAND_MATCH_REASON_PRODUCT_SOLD_OUT,
    BRAND_MATCH_REASON_BROKEN_SOURCE_URL,
    BRAND_MATCH_REASON_OTHER,
}
