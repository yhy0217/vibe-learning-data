package com.faire.brand.seams

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND

interface BrandPageMadeInCountriesFetcher {
    /**
     * The countries the brand's products are made in, deduplicated across all of its products.
     *
     * Semantics to reproduce: a brand that has never added a product (no "last product added at" timestamp) yields an
     * empty set. The result may be cached keyed on the brand's last-product-added timestamp, so the set is only
     * recomputed after a product is added. Layout may cache the same way or not at all, but must not serve a set that
     * is stale relative to that timestamp.
     */
    fun getMadeInCountriesForBrand(brandToken: Token<BRAND>): Set<Country>
}
