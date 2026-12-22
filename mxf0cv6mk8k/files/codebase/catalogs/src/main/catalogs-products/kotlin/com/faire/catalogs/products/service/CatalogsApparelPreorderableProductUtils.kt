@file:TagProductArea(ProductArea.APPAREL_COLLECTIONS)

package com.faire.catalogs.products.service

import com.faire.brand.ActiveApparelBrandTokensCache
import com.faire.catalogs.category_tree.persistence.queries.CatalogCategoryQueries
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.persistence.queries.TaxonomyTypeQueries
import com.faire.category.CategoryPathIdentifiers
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.cache.CaffeineProvider
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.recommendations.ApparelPreorderableProductUtils
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val UNSUPPORTED_MESSAGE =
    "Catalogs only supports product-level apparel detection (isApparelProduct)."

/**
 * Catalogs-local implementation of [ApparelPreorderableProductUtils].
 *
 * The base class's default implementation ([com.faire.recommendations.RealApparelPreorderableProductUtils],
 * not visible from catalogs) resolves apparel via an unindexed `CategoryGroup` query that only exists in the
 * monolith. Catalogs has no `CategoryGroup` table, so this subclass resolves apparel instead via indexed
 * per-product taxonomy-type → category-path-identifier lookups against catalogs' own persistence layer.
 *
 * Only [loadIsApparelProduct] is implemented, since [ApparelPreorderableProductUtils] (the only caller in
 * catalogs, via `ProductIsApparelFilter`) only calls `isApparelProduct`. The other two loaders back
 * path-identifier and brand-level apparel APIs that catalogs does not expose, so they are intentionally
 * stubbed to throw.
 */
@Singleton
internal class CatalogsApparelPreorderableProductUtils @Inject constructor(
    private val transactor: Transactor,
    activeApparelBrandTokensCache: ActiveApparelBrandTokensCache,
    caffeineProvider: CaffeineProvider,
) : ApparelPreorderableProductUtils(
    activeApparelBrandTokensCache,
    caffeineProvider,
) {
    override fun loadIsApparelProduct(
        cacheKeys: Set<IsApparelProductCacheKey>,
    ): Map<IsApparelProductCacheKey, Boolean> {
        if (cacheKeys.isEmpty()) {
            return mapOf()
        }

        // Reads primary (not a replica) because this result is cached for 48h by the base class
        // (isApparelProductCache); a replica read could still be lagging right after a product's
        // taxonomy is set, causing the just-written product to be cached as non-apparel for a day.
        return transactor.callPrimaryReadOnly { session ->
            val taxonomyTypeTokenByProductToken = ProductQueries.getTaxonomyTypeTokensByProductToken(
                session = session,
                productTokens = cacheKeys.map { it.productToken },
            )

            val isApparelByTaxonomyTypeToken = isApparelByTaxonomyTypeToken(
                session = session,
                taxonomyTypeTokens = taxonomyTypeTokenByProductToken.values.filterNotNull().toSet(),
            )

            cacheKeys.associateWith { cacheKey ->
                val taxonomyTypeToken = taxonomyTypeTokenByProductToken[cacheKey.productToken]
                taxonomyTypeToken != null && isApparelByTaxonomyTypeToken[taxonomyTypeToken] == true
            }
        }
    }

    override fun loadIsApparelPathIdentifier(
        isApparelPathIdentifierCacheKey: Set<IsApparelPathIdentifierCacheKey>,
    ): Map<IsApparelPathIdentifierCacheKey, Boolean> {
        throw UnsupportedOperationException(UNSUPPORTED_MESSAGE)
    }

    override fun loadApparelTaxonomyTypeTokens(
        excludeAccessoriesCategorySet: Set<Boolean>,
    ): Map<Boolean, Set<Token<TAXONOMY_TYPE>>> {
        throw UnsupportedOperationException(UNSUPPORTED_MESSAGE)
    }

    private fun isApparelByTaxonomyTypeToken(
        session: ReadSession,
        taxonomyTypeTokens: Set<Token<TAXONOMY_TYPE>>,
    ): Map<Token<TAXONOMY_TYPE>, Boolean> {
        if (taxonomyTypeTokens.isEmpty()) {
            return mapOf()
        }

        val taxonomyTypes = TaxonomyTypeQueries.getNonDeletedTypes(session, taxonomyTypeTokens)
        val pathIdentifiersByTypeId = CatalogCategoryQueries.getCategoryPathIdentifiersForTaxonomyTypes(
            session = session,
            typeIds = taxonomyTypes.map { it.id },
            activeNodesOnly = true,
        )

        return taxonomyTypes.associate { taxonomyType ->
            val pathIdentifiers = pathIdentifiersByTypeId[taxonomyType.id].orEmpty()
            taxonomyType.token to pathIdentifiers.any { isApparelC1PathIdentifier(it) }
        }
    }

    private fun isApparelC1PathIdentifier(pathIdentifier: String): Boolean {
        return pathIdentifier.substringBefore('|') in CategoryPathIdentifiers.ALL_APPAREL_C1_CATEGORY_PATH_IDENTIFIERS
    }
}

/**
 * Stub to satisfy the [ApparelPreorderableProductUtils] constructor; catalogs uses it only for
 * product-level apparel detection (isApparelProduct), not brands.
 */
@Singleton
internal class CatalogsActiveApparelBrandTokensCache @Inject constructor(
    caffeineProvider: CaffeineProvider,
) : ActiveApparelBrandTokensCache(caffeineProvider) {
    override fun isApparelBrandDirect(session: ReadSession, brandToken: Token<BRAND>): Boolean = false

    override fun loadApparelBrands(brandTokens: Set<Token<BRAND>>): Map<Token<BRAND>, Boolean> {
        return brandTokens.associateWith { false }
    }
}
