package com.faire.brand.header

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.session.SessionData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.search.brands.FollowedBrandsFetcher
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class IsFollowingProducer @Inject internal constructor(
    private val followedBrandsFetcher: FollowedBrandsFetcher,
) : Producer {
    @Produces
    fun produce(sessionData: SessionData, brandToken: Token<BRAND>): Boolean {
        val retailerToken = sessionData.retailerToken ?: return false
        return brandToken in followedBrandsFetcher.getBrandTokens(retailerToken)
    }
}
