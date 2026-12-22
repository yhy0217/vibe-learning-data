package com.faire.layout.retailers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.layout.persistence.DbMarketListRetailerBrandTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.common.PromotionalEventType
import com.faire.retailers.boards.RetailerMarketListBrandFetcher
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutRetailerMarketListBrandFetcher @Inject constructor(
    private val transactor: Transactor,
) : RetailerMarketListBrandFetcher {
    override fun getBrandTokens(retailerToken: Token<RETAILER>, eventType: PromotionalEventType): Set<Token<BRAND>> {
        return transactor.callReplicaReadOnly { session ->
            session.createYawnProjectedCriteria(DbMarketListRetailerBrandTable) { marketListRetailerBrands ->
                addEq(marketListRetailerBrands.retailerToken, retailerToken)
                addEq(marketListRetailerBrands.eventType, eventType)
                addEq(marketListRetailerBrands.deleted, false)

                project(marketListRetailerBrands.brandToken)
            }.set()
        }
    }
}
