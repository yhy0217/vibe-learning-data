package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.common.TokenType.RETAILER
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import org.joda.time.DateTime

internal object BrandPromoCollectionRetailerTargetQueries {
    fun findCollectionTokensWithExpiriesForRetailer(
        session: ReadSession,
        retailerToken: Token<RETAILER>,
    ): Map<Token<BRAND_PROMO_COLLECTION>, DateTime?> {
        return session.createYawnCriteria(DbBrandPromoCollectionRetailerTargetTable) { target ->
            addEq(target.cid.retailerToken, retailerToken)
            addEq(target.deleted, false)
        }.list().associate { it.cid.brandPromoCollectionToken to it.expiresAt }
    }
}
