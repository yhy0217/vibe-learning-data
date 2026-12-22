package com.faire.catalogs.persistence.product_listing_quality.queries

import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogListingQualityHeroImageSuggestion
import com.faire.catalogs.persistence.product_listing_quality.entities.DbCatalogListingQualityHeroImageSuggestionTable
import com.faire.common.Token
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.product_listing_quality.ListingQualityHeroImageSuggestionState.ACTIVE
import com.faire.yawn.query.YawnRestrictions
import kotlin.collections.map

object ListingQualityHeroImageSuggestionQueries {
    data class EntityKey(
        val productToken: Token<PRODUCT>,
        val suggestedImageToken: Token<IMAGE>,
        val currentImageToken: Token<IMAGE>,
    )

    fun getAllByEntityKeys(
        session: ReadSession,
        entityKeys: Collection<EntityKey>,
    ): List<DbCatalogListingQualityHeroImageSuggestion> {
        if (entityKeys.isEmpty()) {
            return listOf()
        }

        return session.createYawnCriteria(DbCatalogListingQualityHeroImageSuggestionTable) { table ->
            val disjunction = entityKeys.map { key ->
                YawnRestrictions.and(
                    YawnRestrictions.eq(table.productToken, key.productToken),
                    YawnRestrictions.eq(table.suggestedImageToken, key.suggestedImageToken),
                    YawnRestrictions.eq(table.currentImageToken, key.currentImageToken),
                )
            }
            add(YawnRestrictions.or(criterion = disjunction.toTypedArray()))
        }
            .list()
    }

    fun findActiveByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): List<DbCatalogListingQualityHeroImageSuggestion> {
        return session.createYawnCriteria(DbCatalogListingQualityHeroImageSuggestionTable) { table ->
            addEq(table.productToken, productToken)
            addEq(table.state, ACTIVE)
        }
            .list()
    }

    fun findByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
    ): List<DbCatalogListingQualityHeroImageSuggestion> {
        return session.createYawnCriteria(DbCatalogListingQualityHeroImageSuggestionTable) { table ->
            addEq(table.productToken, productToken)
        }
            .list()
    }
}
