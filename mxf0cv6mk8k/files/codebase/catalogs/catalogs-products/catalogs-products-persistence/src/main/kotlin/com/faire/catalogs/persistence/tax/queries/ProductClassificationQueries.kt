package com.faire.catalogs.persistence.tax.queries

import com.faire.catalogs.persistence.entities.DbCatalogProductOptionTable
import com.faire.catalogs.persistence.tax.DbTaxonomyTypeAvalaraTaxCode
import com.faire.catalogs.persistence.tax.DbTaxonomyTypeAvalaraTaxCodeTable
import com.faire.catalogs.persistence.tax.entities.DbProductOptionAvalaraTaxCode
import com.faire.catalogs.persistence.tax.entities.DbProductOptionAvalaraTaxCodeTable
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.mapToSet
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED

/**
 * Queries for discovering product options that need tax classification in risky taxonomies
 * (no [DbProductOptionAvalaraTaxCode] row, non-deleted product and option).
 *
 * Criteria align with [com.faire.catalogs.products.tax.classification.service.AmtccProductOptionTokenFetcher].
 */
object ProductClassificationQueries {

    /**
     * Taxonomy types marked risky in [DbTaxonomyTypeAvalaraTaxCode].
     */
    fun findRiskyTaxonomyTypeTokens(session: ReadSession): Set<Token<TAXONOMY_TYPE>> {
        return session.createYawnCriteria(DbTaxonomyTypeAvalaraTaxCodeTable) { tax ->
            addEq(tax.isRisky, true)
        }.list()
            .mapToSet { it.taxonomyTypeToken }
    }

    /**
     * Product option tokens in risky taxonomies with no Avalara tax code mapping, excluding soft-deleted
     * products and options. Ordered by option token ascending; use [afterProductOptionToken] for keyset pagination.
     */
    fun findUnmappedProductOptionTokensInRiskyTaxonomies(
        session: ReadSession,
        maxResults: Int,
        afterProductOptionToken: Token<PRODUCT_OPTION>? = null,
    ): List<Token<PRODUCT_OPTION>> {
        val riskyTaxonomyTypeTokens = findRiskyTaxonomyTypeTokens(session)
        if (riskyTaxonomyTypeTokens.isEmpty()) return listOf()

        return unmappedRiskyOptionsCriteria(
            session = session,
            riskyTaxonomyTypeTokens = riskyTaxonomyTypeTokens,
            afterProductOptionToken = afterProductOptionToken,
            ordered = true,
        ).maxResults(maxResults)
            .list()
            .map { it.token }
    }

    /**
     * Total count of options matching [findUnmappedProductOptionTokensInRiskyTaxonomies] (no pagination cap).
     */
    fun countUnmappedProductOptionsInRiskyTaxonomies(session: ReadSession): Long {
        val riskyTaxonomyTypeTokens = findRiskyTaxonomyTypeTokens(session)
        if (riskyTaxonomyTypeTokens.isEmpty()) return 0L

        return unmappedRiskyOptionsCriteria(
            session = session,
            riskyTaxonomyTypeTokens = riskyTaxonomyTypeTokens,
            ordered = false,
        ).rowCount()
    }

    private fun unmappedRiskyOptionsCriteria(
        session: ReadSession,
        riskyTaxonomyTypeTokens: Set<Token<TAXONOMY_TYPE>>,
        afterProductOptionToken: Token<PRODUCT_OPTION>? = null,
        ordered: Boolean = true,
    ) = session.createYawnCriteria(DbCatalogProductOptionTable) { option ->
        val product = join(option.product)
        addIsNotNull(product.taxonomyTypeToken)
        addNotEq(product.states.lifecycleState, SOFT_DELETED)
        addNotEq(option.states.lifecycleState, SOFT_DELETED)
        addIn(product.taxonomyTypeToken, riskyTaxonomyTypeTokens)

        addNotExists(DbProductOptionAvalaraTaxCodeTable.forSubQuery()) { taxCode ->
            addEq(taxCode.productOptionToken, option.token)
        }

        if (afterProductOptionToken != null) {
            addGt(option.token, afterProductOptionToken)
        }
        if (ordered) {
            orderAsc(option.token)
        }
    }
}
