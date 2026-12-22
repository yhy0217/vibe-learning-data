package com.faire.catalogs.persistence.geo_restrictions.queries

import com.faire.catalogs.persistence.geo_restrictions.entities.DbProductGeoRestriction
import com.faire.catalogs.persistence.geo_restrictions.entities.DbProductGeoRestrictionTable
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object ProductGeoRestrictionQueries {

    /**
     * Retrieves all active geo restrictions for a given product.
     */
    fun findActiveByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): List<DbProductGeoRestriction> {
        return session.createYawnCriteria(DbProductGeoRestrictionTable) { restrictions ->
            addEq(restrictions.productToken, productToken)
            addEq(restrictions.isActive, true)
        }.list()
    }

    fun findActiveByProductTokens(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): List<DbProductGeoRestriction> {
        if (productTokens.isEmpty()) return listOf()

        return session.createYawnCriteria(DbProductGeoRestrictionTable) { restrictions ->
            addIn(restrictions.productToken, productTokens)
            addEq(restrictions.isActive, true)
        }.list()
    }

    /**
     * Retrieves all geo restrictions (both active and inactive) for a given product.
     */
    fun findAllByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): List<DbProductGeoRestriction> {
        return session.createYawnCriteria(DbProductGeoRestrictionTable) { restrictions ->
            addEq(restrictions.productToken, productToken)
        }.list()
    }
}
