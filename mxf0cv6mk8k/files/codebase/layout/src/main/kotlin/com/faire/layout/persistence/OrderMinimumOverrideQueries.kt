package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import org.joda.time.DateTime

internal object OrderMinimumOverrideQueries {
    fun getOrNull(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        brandToken: Token<BRAND>,
    ): DbOrderMinimumOverride? {
        return session.createYawnCriteria(DbOrderMinimumOverrideTable) { overrides ->
            addEq(overrides.cid.retailerToken, retailerToken)
            addEq(overrides.cid.brandToken, brandToken)
        }.uniqueResult()
    }

    fun doesRetailerHaveOverrides(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        createdAfter: DateTime,
    ): Boolean {
        return getOrderMinimumOverrideCriteria(session, retailerToken, createdAfter).exists()
    }

    /**
     * The brands this retailer holds an unexpired override for.
     *
     * [createdAfter] is not optional. The replica never deletes: `OrderMinimumOverrideEventConsumer` only inserts
     * or bumps `createdAt`, while the monolith enforces
     * [com.faire.orders.brand_orders.CoreBrandOrderSetting.ORDER_MINIMUM_OVERRIDE_WINDOW_DAYS] by deleting the row.
     * So an override that expired arbitrarily long ago is still present here, and a reader that omits the cutoff
     * would treat it as active forever.
     */
    fun getOverriddenBrandTokens(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        createdAfter: DateTime,
    ): Set<Token<BRAND>> {
        return getOrderMinimumOverrideCriteria(session, retailerToken, createdAfter)
            .list()
            .mapTo(mutableSetOf()) { it.cid.brandToken }
    }

    private fun getOrderMinimumOverrideCriteria(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
        createdAfter: DateTime,
    ): EntityYawnQueryBuilder<DbOrderMinimumOverride, DbOrderMinimumOverrideTableDefType> {
        return session.createYawnCriteria(DbOrderMinimumOverrideTable) { overrides ->
            addEq(overrides.cid.retailerToken, retailerToken)
            addGe(overrides.createdAt, createdAfter)
        }
    }
}
