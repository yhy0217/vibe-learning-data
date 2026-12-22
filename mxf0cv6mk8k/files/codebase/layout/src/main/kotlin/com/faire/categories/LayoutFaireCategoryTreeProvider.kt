package com.faire.categories

import com.faire.category.CategoryTreeProviderUtils
import com.faire.category.FaireCategoryTreeProvider
import com.faire.core.cache.CaffeineProvider
import com.faire.persistence.Transactor
import com.faire.proto.data.Category
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Do no inject this provider directly.
 * Use [CategoryTreeService] instead.
 */
@Singleton
internal class LayoutFaireCategoryTreeProvider @Inject constructor(
    caffeineProvider: CaffeineProvider,
    private val transactor: Transactor,
    private val layoutNavigationTreeProviderUtils: LayoutNavigationTreeProviderUtils,
    private val categoryTreeProviderUtils: CategoryTreeProviderUtils,
) : FaireCategoryTreeProvider(
    caffeineProvider,
) {
    override fun buildCategoryTreeFromDatabase(key: GeneralCategoriesCacheKey): List<Category> {
        return transactor.callReplicaReadOnly { session ->
            val nodesByParent = layoutNavigationTreeProviderUtils.getCategoryTreeNodesGroupedByParent(session, key.localeKey)

            categoryTreeProviderUtils.getFullNavigationTreeNodesByNode(
                nodesGroupedByParent = nodesByParent,
                filterCategoryNode = true,
                // Never sort by unique display name since this is a cache loading function
                // Sorting is done in the service layer
                sortByUniqueDisplayName = false,
            )
        }
    }
}
