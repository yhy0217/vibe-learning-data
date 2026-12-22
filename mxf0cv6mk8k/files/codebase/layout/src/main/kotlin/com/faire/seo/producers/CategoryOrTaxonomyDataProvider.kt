package com.faire.seo.producers

import com.faire.category.CategoryTreeService
import com.faire.common.Token
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.core.cache.WireAdapter
import com.faire.layout.persistence.DbTaxonomyType
import com.faire.layout.persistence.TaxonomyTypeQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.producers.api.Batched
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Category
import com.faire.search.filters.SearchFilterKeys.CATEGORY_KEY_PREFIX
import com.faire.search.filters.SearchFilterKeys.TAXONOMY_TYPE_KEY_PREFIX
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal open class CategoryOrTaxonomyDataProvider @Inject constructor(
    private val categoryTreeService: CategoryTreeService,
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
) : Producer {
    @Produces
    open fun produces(
        @Batched(1) relatedFilterKeys: List<String>,
    ): Map<String, CategoryOrTaxonomyData?> {
        return relatedFilterKeys.associateWith { getCategoryOrTaxonomyData(it) }
    }

    fun getCategoryOrTaxonomyData(filterKey: String): CategoryOrTaxonomyData? {
        val type = getCategoryOrTaxonomyType(filterKey) ?: return null
        return when (type) {
            CategoryOrTaxonomyType.CATEGORY -> {
                CategoryOrTaxonomyData(
                    category = getCategoryFromFilterKey(filterKey),
                    type = type,
                    searchFilterKey = filterKey,
                )
            }
            CategoryOrTaxonomyType.TAXONOMY -> {
                getTaxonomyData(filterKey)
            }
        }
    }

    private fun getCategoryOrTaxonomyType(filterKey: String): CategoryOrTaxonomyType? {
        return if (filterKey.startsWith(CATEGORY_KEY_PREFIX)) {
            CategoryOrTaxonomyType.CATEGORY
        } else if (filterKey.startsWith(TAXONOMY_TYPE_KEY_PREFIX)) {
            CategoryOrTaxonomyType.TAXONOMY
        } else {
            null
        }
    }

    private fun getCategoryFromFilterKey(filterKey: String): Category? {
        val categoryTree = categoryTreeService.getTree()
        val categoryPath = filterKey.split(":").last()
        return categoryTree.findCategoryByPathIdentifier(categoryPath)
    }

    private fun getTaxonomyData(filterKey: String): CategoryOrTaxonomyData {
        val groupOrTypeName = filterKey.removePrefix(TAXONOMY_TYPE_KEY_PREFIX)
        return transactor.callReplicaReadOnly { session ->
            val taxonomyTypes = findTaxonomyTypesInGroup(session, groupOrTypeName)
            val taxonomyType = taxonomyTypes.firstOrNull()
            CategoryOrTaxonomyData(
                type = CategoryOrTaxonomyType.TAXONOMY,
                searchFilterKey = taxonomyType?.let { TAXONOMY_TYPE_KEY_PREFIX + it.groupName } ?: filterKey,
                taxonomyTypeTokens = taxonomyTypes.map { it.token },
                englishGroupName = taxonomyType?.groupName,
                title = taxonomyType?.let { wireAdapter.toWire(it).groupName },
            )
        }
    }

    private fun findTaxonomyTypesInGroup(session: ReadSession, groupOrTypeName: String): List<DbTaxonomyType> {
        val taxonomyTypesInGroup = TaxonomyTypeQueries.getTypesByEnglishGroupName(session, groupOrTypeName)
        if (taxonomyTypesInGroup.isNotEmpty()) return taxonomyTypesInGroup

        val groupName = TaxonomyTypeQueries.getTypeByEnglishNameOrNull(session, groupOrTypeName)?.groupName
            ?: return listOf()
        return TaxonomyTypeQueries.getTypesByEnglishGroupName(session, groupName)
    }
}

internal data class CategoryOrTaxonomyData(
    val category: Category? = null,
    val type: CategoryOrTaxonomyType,
    val searchFilterKey: String,
    val taxonomyTypeTokens: List<Token<TAXONOMY_TYPE>> = listOf(),
    val englishGroupName: String? = null,
    val title: String? = null,
)

internal enum class CategoryOrTaxonomyType {
    CATEGORY,
    TAXONOMY,
}
