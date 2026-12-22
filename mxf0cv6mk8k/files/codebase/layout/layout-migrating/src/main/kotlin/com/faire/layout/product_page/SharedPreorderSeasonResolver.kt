package com.faire.layout.product_page

import com.faire.proto.data.SeasonYear

/**
 * Decides whether a list of preorderable product recommendations shares a single
 * preorder season-year that should drive the "Shop all <season>" filter on the
 * Mini Brand Shop's brand info button.
 *
 * Extracted from [ProductPageMiniShopBrandInfoFetcher] so the season-intersection
 * logic — independent of the [com.faire.product.PreorderSeasonCalculator] (which
 * needs settings, clock, and a season-year factory) and of the brand / retailer
 * fetching collaborators — can be unit tested directly.
 */
internal object SharedPreorderSeasonResolver {
    /**
     * Resolve the shared season-year for a list of product season-sets, in the
     * order recommendations appear in the grid.
     *
     * Each entry is the result of mapping a single recommendation product:
     *
     * - `null` if the product is not preorderable, or has no expected shipping
     *   window. This is a hard short-circuit: a single non-preorderable product
     *   means no shared season can be returned.
     * - the (non-empty) set of [SeasonYear]s spanned by the product's shipping
     *   window otherwise.
     *
     * @return the first season-year that every product belongs to (iteration
     *   order matches the first product's seasons), or `null` if any product is
     *   non-preorderable or no season is shared by all products.
     */
    fun resolve(productSeasons: List<Set<SeasonYear>?>): SeasonYear? {
        val nonNullSeasons = productSeasons.map { it ?: return null }

        return nonNullSeasons.flatten().toSet().firstOrNull { seasonYear ->
            nonNullSeasons.all { seasonYear in it }
        }
    }
}
