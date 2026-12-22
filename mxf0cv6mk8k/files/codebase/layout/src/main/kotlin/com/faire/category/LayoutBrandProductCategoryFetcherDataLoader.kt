package com.faire.category

import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.layout.persistence.CategoryQueries
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutBrandProductCategoryFetcherDataLoader @Inject constructor(
    private val transactor: Transactor,
) : TaxonomyTypeCategoryFetcher.DataLoader {
    override fun getCategoryTreeNodesByTaxonomyTypeTokens(
        taxonomyTypeTokens: Set<Token<TAXONOMY_TYPE>>,
    ): Map<Token<TAXONOMY_TYPE>, List<TaxonomyTypeCategoryFetcher.DataLoader.CategoryTreeNodeData>> {
        return transactor.callPrimaryReadOnly { session ->
            CategoryQueries.getCategoryTreeNodesByTaxonomyTypeTokens(session, taxonomyTypeTokens)
                .mapValues { entry ->
                    entry.value.map { node ->
                        TaxonomyTypeCategoryFetcher.DataLoader.CategoryTreeNodeData(
                            englishDisplayName = node.englishDisplayName,
                            pathIdentifier = node.pathIdentifier,
                            treeLevel = node.treeLevel,
                        )
                    }
                }
        }
    }
}
