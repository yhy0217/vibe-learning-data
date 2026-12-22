package com.faire.layout_compiler.brand_tiles.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.session.SessionData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.search.brands.FollowedBrandsFetcher
import jakarta.inject.Inject
import jakarta.inject.Qualifier
import jakarta.inject.Singleton

/**
 * Produces the set of followed brands for the current retailer.
 */
@Singleton
class FollowedBrandsProducer @Inject internal constructor(
    private val followedBrandsFetcher: FollowedBrandsFetcher,
) : Producer {
    @Produces
    fun produces(sessionData: SessionData): Set<Token<BRAND>> {
        val retailerToken = sessionData.retailerToken ?: return setOf()

        return followedBrandsFetcher.getBrandTokens(retailerToken)
    }

    @Qualifier
    @Retention(AnnotationRetention.RUNTIME)
    @Target(AnnotationTarget.VALUE_PARAMETER)
    annotation class FollowedBrands
}
