package com.faire.recommendations

import com.faire.brand.ActiveApparelBrandTokensCache
import com.faire.category.CategoryPathIdentifiers
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.cache.CaffeineProvider
import com.faire.layout.persistence.CategoryQueries
import com.faire.layout.persistence.DbCategoryTreeNodeTaxonomyTypeTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutApparelPreorderableProductUtils @Inject constructor(
    private val transactor: Transactor,
    activeApparelBrandTokensCache: ActiveApparelBrandTokensCache,
    caffeineProvider: CaffeineProvider,
) : ApparelPreorderableProductUtils(activeApparelBrandTokensCache, caffeineProvider) {
    override fun loadIsApparelPathIdentifier(
        isApparelPathIdentifierCacheKey: Set<IsApparelPathIdentifierCacheKey>,
    ): Map<IsApparelPathIdentifierCacheKey, Boolean> {
        return isApparelPathIdentifierCacheKey.associateWith { cacheKey ->
            val pathIdentifier = cacheKey.pathIdentifier

            transactor.callReplicaReadOnly { session ->
                CategoryQueries.isPathIdentifierInGroups(
                    session = session,
                    pathIdentifier = pathIdentifier,
                    categoryGroups = CategoryPathIdentifiers.getApparelCategoryGroups(excludeAccessoriesCategory = true),
                )
            }
        }
    }

    override fun loadIsApparelProduct(cacheKeys: Set<IsApparelProductCacheKey>): Map<IsApparelProductCacheKey, Boolean> {
        TODO("Not yet implemented")
    }

    override fun loadApparelTaxonomyTypeTokens(
        excludeAccessoriesCategorySet: Set<Boolean>,
    ): Map<Boolean, Set<Token<TAXONOMY_TYPE>>> {
        return excludeAccessoriesCategorySet.associateWith { excludeAccessories ->
            transactor.callReplicaReadOnly { session ->
                session.createYawnProjectedCriteria(DbCategoryTreeNodeTaxonomyTypeTable) { row ->
                    val categoryTreeNodes = join(row.categoryTreeNode)
                    val categoryTreeNodeMetadata = join(categoryTreeNodes.categoryTreeNodeMetadata)
                    val taxonomyType = join(row.taxonomyType)
                    addEq(row.deleted, false)
                    addEq(categoryTreeNodes.deleted, false)
                    addEq(categoryTreeNodes.active, true)
                    addEq(taxonomyType.deleted, false)
                    addIn(
                        categoryTreeNodeMetadata.categoryGroup,
                        CategoryPathIdentifiers.getApparelCategoryGroups(excludeAccessories),
                    )
                    project(taxonomyType.token)
                }.set()
            }
        }
    }
}
