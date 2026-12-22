package com.faire.layout.product_page

/**
 * Shared by both carousels in one PDP graph. The first on-template reader resolves the slot.
 * Cache the outcome, including exceptions, so a concurrent reader cannot retry and disagree.
 */
internal class MiniShopBestsellersDecision(evaluate: () -> BestsellerProducts?) {
    private val result by lazy { runCatching(evaluate) }

    fun eligibleProducts(): BestsellerProducts? = result.getOrThrow()

    fun takesSlot(): Boolean = eligibleProducts() != null
}
