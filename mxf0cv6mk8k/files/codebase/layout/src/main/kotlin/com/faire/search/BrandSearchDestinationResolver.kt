package com.faire.search

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_BASED_COLLECTION
import com.faire.common.UrlFactory
import com.faire.common.toToken
import okhttp3.HttpUrl

/**
 * TEMPORARY HACK — DELETE THIS WHOLE FILE.
 *
 * 42Pops is a distributor being tested as the supply for one brand (Zenana). Retailers who search
 * for that brand get the 42Pops brand search carousel, and its brand page turns out to be a bad
 * landing spot, so for that one brand searched by that one exact query, every link in that carousel
 * is pointed at one hardcoded product-based collection instead.
 *
 * Search has no concept of a brand -> collection destination, so this hardcoded pair of tokens is
 * the entire "feature". It exists to measure whether the redirect helps during the 42Pops pricing
 * test and it gets ripped out either way: deleted outright when the test ends, or replaced by a
 * real, data-driven mapping if it wins.
 *
 * Do not add brands here. A second brand means it is time to build the real thing.
 */
internal object BrandSearchDestinationResolver {
    private val ZENANA_TEST_DISTRIBUTOR_BRAND_TOKEN = "b_849n5pbfjm".toToken<BRAND>()
    private val ZENANA_TEST_COLLECTION_TOKEN = "pbc_eksh2r4jhe".toToken<PRODUCT_BASED_COLLECTION>()
    private const val ZENANA_TEST_QUERY = "zenana"

    /**
     * The URL every link in the brand search carousel (brand header, "Shop all", mobile show-all)
     * points at: the brand page, except for the hardcoded brand above searched by exactly
     * [ZENANA_TEST_QUERY], ignoring surrounding whitespace and case. A query that merely contains
     * the brand name ("zenana tops") keeps the normal brand page.
     *
     * [isCollectionLinkEnabled] is a lambda so the kill switch is only read for the one brand and
     * query it can affect, instead of on every brand search.
     */
    fun resolveBrandSearchDestination(
        brandToken: Token<BRAND>,
        query: String,
        urlFactory: UrlFactory,
        isCollectionLinkEnabled: () -> Boolean,
    ): HttpUrl {
        val isZenanaQuery = query.trim().equals(ZENANA_TEST_QUERY, ignoreCase = true)
        return if (
            brandToken == ZENANA_TEST_DISTRIBUTOR_BRAND_TOKEN &&
            isZenanaQuery &&
            isCollectionLinkEnabled()
        ) {
            urlFactory.productBasedCollectionPage(ZENANA_TEST_COLLECTION_TOKEN)
        } else {
            urlFactory.brandSearch(brandToken, query)
        }
    }
}
