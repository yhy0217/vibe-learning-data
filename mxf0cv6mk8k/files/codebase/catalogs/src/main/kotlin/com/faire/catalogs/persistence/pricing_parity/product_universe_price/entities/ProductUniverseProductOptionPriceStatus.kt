package com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities
enum class ProductUniverseProductOptionPriceStatus {
    PENDING,
    REVIEW_REQUIRED,
    REJECTED,
    APPEALED,
    INVALID,
    RESOLVED,
    STALE,
    ;

    companion object {
        /** Statuses at which a price issue is done — no further brand action is expected. */
        val TERMINAL_STATUS: Set<ProductUniverseProductOptionPriceStatus> = setOf(
            RESOLVED,
            REJECTED,
            INVALID,
            STALE,
        )

        /** All statuses that represent an active or completed appeal lifecycle. */
        val APPEAL_STATUSES: Set<ProductUniverseProductOptionPriceStatus> = setOf(
            APPEALED,
        )

        /** Statuses that a price may hold after an appeal decision has been applied. */
        val POST_APPEAL_STATUSES: Set<ProductUniverseProductOptionPriceStatus> = setOf(
            REJECTED,
            PENDING,
            RESOLVED,
        )

        /**
         * Statuses that count a price as resolved for appeal reporting. REJECTED means the reviewer
         * accepted the brand's rejection, not that the reviewer rejected the appeal.
         */
        val RESOLVED_APPEAL_STATUSES: Set<ProductUniverseProductOptionPriceStatus> = setOf(
            REJECTED,
            RESOLVED,
        )
    }
}
