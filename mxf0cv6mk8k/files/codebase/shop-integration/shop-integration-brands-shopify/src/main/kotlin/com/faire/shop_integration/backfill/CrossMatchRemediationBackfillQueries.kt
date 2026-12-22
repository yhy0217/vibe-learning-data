package com.faire.shop_integration.backfill

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.shop_integration.BrandProductOptionMatchDetails.MatchStatus
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatch
import com.faire.shop_integration.faire.brand.product_match.DbBrandProductOptionMatchTable
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption

internal object CrossMatchRemediationBackfillQueries {
    fun findMatchedMatchesForStaleProductsOnPosProduct(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        posProductId: Id<DbPosProduct>,
        staleProductTokens: Set<Token<PRODUCT>>,
    ): List<DbBrandProductOptionMatch> {
        if (staleProductTokens.isEmpty()) {
            return listOf()
        }

        return session.createYawnCriteria(DbBrandProductOptionMatchTable) { matches ->
            val faireProductOptions = join(matches.faire_product_option)
            val posProductOptions = join(matches.pos_product_option)
            val posProducts = join(posProductOptions.product)

            addEq(matches.brand_link, brandLinkId)
            addEq(matches.match_status, MatchStatus.MATCHED)
            addEq(posProducts.id, posProductId)
            addEq(posProductOptions.deleted, false)
            addIn(faireProductOptions.productToken, staleProductTokens)
        }.list()
    }

    fun findIgnoredStaleProductTokensOnPosProduct(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        posProductId: Id<DbPosProduct>,
        staleProductTokens: Set<Token<PRODUCT>>,
    ): Set<Token<PRODUCT>> {
        if (staleProductTokens.isEmpty()) {
            return setOf()
        }

        return session.createYawnProjectedCriteria(DbBrandProductOptionMatchTable) { matches ->
            val faireProductOptions = join(matches.faire_product_option)
            val posProductOptions = join(matches.pos_product_option)
            val posProducts = join(posProductOptions.product)

            addEq(matches.brand_link, brandLinkId)
            addEq(matches.match_status, MatchStatus.IGNORED)
            addEq(posProducts.id, posProductId)
            addIn(faireProductOptions.productToken, staleProductTokens)

            project(faireProductOptions.productToken)
        }.set()
    }

    /**
     * Returns the subset of [staleProductTokens] whose Faire product is already deleted from
     * Faire (match_status = DELETED_FROM_FAIRE or DELETED). These tokens are treated as already
     * covered without requiring a prior IGNORED match row.
     */
    fun findDeletedFromFaireStaleProductTokensOnPosProduct(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        posProductId: Id<DbPosProduct>,
        staleProductTokens: Set<Token<PRODUCT>>,
    ): Set<Token<PRODUCT>> {
        if (staleProductTokens.isEmpty()) {
            return setOf()
        }

        return session.createYawnProjectedCriteria(DbBrandProductOptionMatchTable) { matches ->
            val faireProductOptions = join(matches.faire_product_option)
            val posProductOptions = join(matches.pos_product_option)
            val posProducts = join(posProductOptions.product)

            addEq(matches.brand_link, brandLinkId)
            addIn(matches.match_status, setOf(MatchStatus.DELETED_FROM_FAIRE, MatchStatus.DELETED))
            addEq(posProducts.id, posProductId)
            addIn(faireProductOptions.productToken, staleProductTokens)

            project(faireProductOptions.productToken)
        }.set()
    }

    fun findIgnoredOrDeletedMatchesForStaleProductsOnPosProduct(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        posProductId: Id<DbPosProduct>,
        staleProductTokens: Set<Token<PRODUCT>>,
    ): List<DbBrandProductOptionMatch> {
        if (staleProductTokens.isEmpty()) {
            return listOf()
        }

        return session.createYawnCriteria(DbBrandProductOptionMatchTable) { matches ->
            val faireProductOptions = join(matches.faire_product_option)
            val posProductOptions = join(matches.pos_product_option)
            val posProducts = join(posProductOptions.product)

            addEq(matches.brand_link, brandLinkId)
            addIn(matches.match_status, setOf(MatchStatus.IGNORED, MatchStatus.DELETED_FROM_FAIRE, MatchStatus.DELETED))
            addEq(posProducts.id, posProductId)
            addIn(faireProductOptions.productToken, staleProductTokens)
        }.list()
    }

    fun findFaireProductTokensWithActiveMatchedOptionsOutsidePosProduct(
        session: ReadSession,
        faireProductTokens: Set<Token<PRODUCT>>,
        excludingPosProductId: Id<DbPosProduct>,
    ): Set<Token<PRODUCT>> {
        if (faireProductTokens.isEmpty()) {
            return setOf()
        }

        return session.createYawnProjectedCriteria(DbBrandProductOptionMatchTable) { matches ->
            val faireProductOptions = join(matches.faire_product_option)
            val posProductOptions = join(matches.pos_product_option)
            val posProducts = join(posProductOptions.product)

            addEq(matches.match_status, MatchStatus.MATCHED)
            addIn(faireProductOptions.productToken, faireProductTokens)
            addEq(posProductOptions.deleted, false)
            addNotEq(posProducts.id, excludingPosProductId)

            project(faireProductOptions.productToken)
        }.set()
    }

    fun getMatchedPosOptionIdsForSurvivorOnPosProduct(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        posProductId: Id<DbPosProduct>,
        survivorProductToken: Token<PRODUCT>,
    ): Set<Id<DbPosProductOption>> {
        return session.createYawnProjectedCriteria(DbBrandProductOptionMatchTable) { matches ->
            val faireProductOptions = join(matches.faire_product_option)
            val posProductOptions = join(matches.pos_product_option)
            val posProducts = join(posProductOptions.product)

            addEq(matches.brand_link, brandLinkId)
            addEq(matches.match_status, MatchStatus.MATCHED)
            addEq(posProducts.id, posProductId)
            addEq(posProductOptions.deleted, false)
            addEq(faireProductOptions.productToken, survivorProductToken)

            project(posProductOptions.id)
        }.set()
    }
}
