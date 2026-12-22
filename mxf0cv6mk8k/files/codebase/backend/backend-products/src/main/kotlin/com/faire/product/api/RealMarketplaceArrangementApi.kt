package com.faire.product.api

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.session.SessionData.Companion.sessionException
import com.faire.core.session.SessionDataProvider
import com.faire.product.arrangement.MarketplaceArrangementLoader
import com.faire.proto.data.GetMarketplaceArrangementProductsResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class RealMarketplaceArrangementApi @Inject constructor(
    private val sessionDataProvider: SessionDataProvider,
    private val marketplaceArrangementLoader: MarketplaceArrangementLoader,
) : MarketplaceArrangementApi {
    override fun marketplaceArrangement(
        brandToken: Token<BRAND>,
        query: String?,
        pageNumber: Int?,
        pageSize: Int?,
    ): GetMarketplaceArrangementProductsResponse {
        val sessionData = sessionDataProvider.getOrThrow()
        if (!sessionData.isEmployee && !sessionData.isUserOf(brandToken)) {
            throw sessionException()
        }

        return marketplaceArrangementLoader.load(
            brandToken,
            query,
            pageNumber = pageNumber?.toLong(),
            pageSize = pageSize?.toLong(),
        )
    }
}
