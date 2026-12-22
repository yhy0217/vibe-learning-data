package com.faire.catalogs.products.tax.classification.service

import com.faire.catalogs.persistence.entities.DbCatalogProductOptionTable
import com.faire.catalogs.persistence.tax.DbTaxonomyTypeAvalaraTaxCodeTable
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.common.mapToSet
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.Product
import com.faire.yawn.query.YawnRestrictions
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.sql.JoinType

private val logger = Logger.getLogger(ProductArea.TAXES)

private const val MAX_RESULTS = 100_000

/**
 * Discovers product option tokens that need vendor-side AMTCC classification: purchasable options
 * in **risky** taxonomy types with **no valid** row in `product_option_avalara_tax_codes`.
 *
 * Purchasability matches [com.faire.catalogs.persistence.entities.DbCatalogProduct.isPurchasable]:
 * product is PUBLISHED + FOR_SALE AND brand is active.
 *
 * Row building for the CSV is handled by [AmtccProductOptionRowBuilder].
 */
@Singleton
@TagProductArea(ProductArea.TAXES)
internal class AmtccProductOptionTokenFetcher @Inject constructor(
    private val transactor: Transactor,
) {

    /** All product option tokens matching the unmapped + risky criteria (for enqueueing upload jobs). */
    fun fetchAllProductOptionTokens(): Set<Token<PRODUCT_OPTION>> {
        return transactor.callReplicaReadOnly { session ->
            val riskyTaxonomyTypeTokens = loadRiskyTaxonomyTypeTokens(session)
            if (riskyTaxonomyTypeTokens.isEmpty()) {
                logger.warn(
                    "No risky taxonomy types found for AMTCC classification; skipping token fetch",
                    mapOf(),
                )
                return@callReplicaReadOnly setOf()
            }

            val tokens = session.createYawnProjectedCriteria(DbCatalogProductOptionTable) { option ->
                val product = join(option.product)
                val brand = join(product.brand)
                val taxCode = join(option.productOptionAvalaraTaxCode, JoinType.LEFT_OUTER_JOIN)

                addEq(product.states.lifecycleState, Product.LifecycleState.PUBLISHED)
                addEq(product.states.state, Product.State.FOR_SALE)
                addEq(brand.active, true)
                addIn(product.taxonomyTypeToken, riskyTaxonomyTypeTokens)
                addNotEq(option.states.lifecycleState, Product.LifecycleState.SOFT_DELETED)

                addOr(
                    YawnRestrictions.isNull(taxCode.productOptionToken),
                    YawnRestrictions.eq(taxCode.avalaraTaxCode, ""),
                )

                project(option.token)
            }.maxResults(MAX_RESULTS).set()

            if (tokens.size >= MAX_RESULTS) {
                logger.error(
                    "AMTCC token fetcher hit maxResults cap; some options may be silently skipped",
                    mapOf(
                        "maxResults" to MAX_RESULTS,
                        "returnedCount" to tokens.size,
                    ),
                )
            }

            tokens
        }
    }

    private fun loadRiskyTaxonomyTypeTokens(session: ReadSession): Set<Token<TAXONOMY_TYPE>> {
        return session.createYawnCriteria(DbTaxonomyTypeAvalaraTaxCodeTable) { tax ->
            addEq(tax.isRisky, true)
        }.list().mapToSet { it.taxonomyTypeToken }
    }
}
