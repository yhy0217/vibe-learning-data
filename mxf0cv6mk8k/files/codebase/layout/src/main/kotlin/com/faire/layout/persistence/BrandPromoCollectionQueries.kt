package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_PROMO_COLLECTION
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.BrandPromoCollection
import com.faire.yawn.project.YawnProjections

internal object BrandPromoCollectionQueries :
    EntityWithTokenQueries<DbBrandPromoCollection, BRAND_PROMO_COLLECTION>(DbBrandPromoCollection::class.java) {
    fun findActiveTokensByBrands(
        session: ReadSession,
        brandTokens: Collection<Token<BRAND>>,
    ): List<Pair<Token<BRAND>, Token<BRAND_PROMO_COLLECTION>>> {
        return session.createYawnProjectedCriteria(DbBrandPromoCollectionTable) { row ->
            addIn(row.brandToken, brandTokens)
            addEq(row.state, BrandPromoCollection.State.ACTIVE)
            project(YawnProjections.pair(row.brandToken, row.token))
        }.list()
    }
}
