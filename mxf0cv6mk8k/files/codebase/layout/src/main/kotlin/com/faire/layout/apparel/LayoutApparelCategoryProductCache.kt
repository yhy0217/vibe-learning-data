package com.faire.layout.apparel

import com.faire.catalogs.products.ApparelCategoryProductCache
import com.faire.category.CategoryPathIdentifiers
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.cache.CacheSerializationPerformance
import com.faire.core.cache.CaffeineProvider
import com.faire.core.cache.getWithRedisCaching
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.layout.persistence.DbApparelProduct
import com.faire.layout.persistence.DbApparelProductTable
import com.faire.layout.persistence.DbCategoryTreeNodeTaxonomyTypeTable
import com.faire.layout.persistence.ProductsQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.google.inject.TypeLiteral
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

@Singleton
@TagProductArea(ProductArea.APPAREL_BRAND)
internal class LayoutApparelCategoryProductCache @Inject constructor(
    private val transactor: Transactor,
    caffeineProvider: CaffeineProvider,
) : ApparelCategoryProductCache {
    private val apparelCategoryProductCache = caffeineProvider.getWithRedisCaching(
        expireAfter = Duration.ofHours(24),
        cacheName = "LayoutShowroomProductChecker.apparelCategoryProductCache",
        valueTypeLiteral = object : TypeLiteral<Boolean>() {},
        batchLoadFunction = ::loadApparelCategoryProductCache,
        maximumSize = 500_000L,
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.APPAREL_BRAND,
    )

    private val apparelTaxonomyTypeCache = caffeineProvider.getWithRedisCaching(
        expireAfter = Duration.ofHours(24),
        cacheName = "LayoutApparelCategoryProductCache.apparelTaxonomyTypeCache",
        valueTypeLiteral = object : TypeLiteral<Boolean>() {},
        batchLoadFunction = ::loadApparelTaxonomyTypeCache,
        maximumSize = 10_000L,
        serializerPerformanceMode = CacheSerializationPerformance.STANDARD,
        productArea = ProductArea.APPAREL_BRAND,
    )

    override fun isApparelCategoryProduct(productToken: Token<PRODUCT>): Boolean {
        return apparelCategoryProductCache[productToken] == true
    }

    override fun isApparelCategoryProductBatched(productTokens: Set<Token<PRODUCT>>): Map<Token<PRODUCT>, Boolean> {
        return apparelCategoryProductCache.getAll(productTokens)
    }

    fun isApparelTaxonomyTypeBatched(taxonomyTypeTokens: Set<Token<TAXONOMY_TYPE>>): Map<Token<TAXONOMY_TYPE>, Boolean> {
        return apparelTaxonomyTypeCache.getAll(taxonomyTypeTokens)
    }

    private fun loadApparelCategoryProductCache(
        productTokens: Set<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, Boolean> {
        return transactor.callPrimaryReadOnly { session ->
            val dbApparelProducts = session.createYawnCriteria(DbApparelProductTable) { row ->
                addIn(row.productToken, productTokens)
            }.list()
                .associateBy { it.productToken }

            productTokens.associateWith { dbApparelProducts[it]?.isApparel ?: false }
        }
    }

    private fun loadApparelCategoryProductCacheFromCategoryProductTable(
        session: ReadSession,
        productTokens: Set<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, Boolean> {
        val apparelProductTokens = ProductsQueries.getProductTokensInCategoryGroups(
            session = session,
            productTokens = productTokens,
            categoryGroups = CategoryPathIdentifiers.getApparelCategoryGroups(excludeAccessoriesCategory = true),
        )

        return productTokens.associateWith { it in apparelProductTokens }
    }

    override fun refreshApparelProductTable(productTokens: Set<Token<PRODUCT>>) {
        transactor.callPrimary { session ->
            val apparelProductTokens = loadApparelCategoryProductCacheFromCategoryProductTable(
                session = session,
                productTokens = productTokens,
            )
            val existingDbApparelProducts = session.createYawnCriteria(DbApparelProductTable) { row ->
                addIn(row.productToken, apparelProductTokens.keys)
            }.list()
                .associateBy { it.productToken }

            for (productToken in productTokens) {
                val dbApparelProduct = DbApparelProduct.createOrUpdate(
                    session = session,
                    existingProduct = existingDbApparelProducts[productToken],
                    productToken = productToken,
                    isApparel = apparelProductTokens[productToken] == true,
                )
                session.save(dbApparelProduct)
            }
        }

        // Invalidate the cache for the products that were just loaded
        apparelCategoryProductCache.invalidateAll(productTokens)
    }

    private fun loadApparelTaxonomyTypeCache(
        taxonomyTypeTokens: Set<Token<TAXONOMY_TYPE>>,
    ): Map<Token<TAXONOMY_TYPE>, Boolean> {
        if (taxonomyTypeTokens.isEmpty()) return mapOf()

        val categoryGroupToMatch = CategoryPathIdentifiers.getApparelCategoryGroups(excludeAccessoriesCategory = true)
        val apparelTaxonomyTypeTokens = transactor.callReplicaReadOnly { session ->
            session.createYawnProjectedCriteria(DbCategoryTreeNodeTaxonomyTypeTable) { row ->
                val categoryTreeNodes = join(row.categoryTreeNode)
                val categoryTreeNodeMetadata = join(categoryTreeNodes.categoryTreeNodeMetadata)
                val taxonomyType = join(row.taxonomyType)
                addEq(row.deleted, false)
                addEq(categoryTreeNodes.deleted, false)
                addEq(categoryTreeNodes.active, true)
                addEq(taxonomyType.deleted, false)
                addIn(categoryTreeNodeMetadata.categoryGroup, categoryGroupToMatch)
                addIn(taxonomyType.token, taxonomyTypeTokens)
                project(taxonomyType.token)
            }.set()
        }

        return taxonomyTypeTokens.associateWith { it in apparelTaxonomyTypeTokens }
    }
}
