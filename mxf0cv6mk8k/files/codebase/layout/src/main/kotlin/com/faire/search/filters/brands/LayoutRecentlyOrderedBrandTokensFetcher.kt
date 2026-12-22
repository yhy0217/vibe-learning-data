package com.faire.search.filters.brands

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.layout.persistence.DbBrandOrderTable
import com.faire.orders.brand_orders.BrandOrderStateConstants.PAST_BRAND_CONTACTED_STATES
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.search.brands.RecentlyOrderedBrandTokensFetcher
import com.faire.yawn.project.YawnProjections
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
internal class LayoutRecentlyOrderedBrandTokensFetcher @Inject constructor() : RecentlyOrderedBrandTokensFetcher {
    override fun getBrandTokens(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        orderedAfter: DateTime?,
    ): Set<Token<BRAND>> {
        return session.createYawnProjectedCriteria(DbBrandOrderTable) { brandOrder ->
            addEq(brandOrder.retailerToken, retailerToken)
            addIn(brandOrder.state, PAST_BRAND_CONTACTED_STATES)
            if (orderedAfter != null) {
                addGt(brandOrder.sourceCreatedAt, orderedAfter)
            }
            project(YawnProjections.groupBy(brandOrder.brandToken))
        }.set()
    }
}
