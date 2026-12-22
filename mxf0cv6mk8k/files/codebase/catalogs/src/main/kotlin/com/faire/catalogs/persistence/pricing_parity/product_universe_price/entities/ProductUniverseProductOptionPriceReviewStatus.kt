package com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities
enum class ProductUniverseProductOptionPriceReviewStatus {
    /** Set when a price requiring review is queued for initial review. */
    INITIAL_REVIEW_SELECTED,

    /** Set when a price NOT requiring review is sampled for QA review. */
    QA_REVIEW_SAMPLED,

    /** Set when a price NOT requiring review is NOT sampled for QA review. */
    QA_REVIEW_NOT_SAMPLED,

    /** Set when manual initial review confirms the product universe price is correct. */
    INITIAL_REVIEW_MANUALLY_VERIFIED,

    /** Set when manual initial review found a product or price mismatch from the product universe. */
    INITIAL_REVIEW_MANUALLY_REJECTED,

    /**
     * Set when initial review is bypassed and assumed correct because a sampled subset of reviews from the same
     * audit passed review.
     */
    INITIAL_REVIEW_AUTO_VERIFIED,

    /**
     * Set when initial review is bypassed and assumed incorrect because some reviews from the sampled subset in the
     * same audit failed review.
     */
    INITIAL_REVIEW_AUTO_REJECTED,

    /** Set when manual QA review confirms the product universe price is correct. */
    QA_REVIEW_MANUALLY_VERIFIED,

    /** Set when manual QA review found a product or price mismatch from the product universe. */
    QA_REVIEW_MANUALLY_REJECTED,

    /**
     * Set when not queued for review because another enforcement flow (e.g. wholesale price audit) is currently in
     * progress for the brand.
     */
    SKIPPED_ANOTHER_ENFORCEMENT_FLOW_ACTIVE,

    /**
     * Set when skipped for review because the current audit for the brand has passed initial review and new reviews
     * can no longer be added to the audit.
     */
    SKIPPED_AUDIT_IN_PROGRESS,

    /**
     * Set when not queued for review because the brand is in a cool off period after their previous MSRP pricing
     * audit completed.
     */
    SKIPPED_POST_REVIEW_COOL_OFF,

    /**
     * Set when skipped for review because a newer product universe price for the same product option is made
     * available during the audit.
     */
    SKIPPED_NEWER_PRICE_AVAILABLE,

    /**
     * Set when not queued for review because the brand does not have the MSRP egregious pricing
     * enforcement setting enabled.
     */
    SKIPPED_BRAND_NOT_IN_MSRP_ENFORCEMENT,

    /** Set when not queued for review because the brand has an in-effect search downrank penalty. */
    SKIPPED_BRAND_DOWNRANKED,
}
