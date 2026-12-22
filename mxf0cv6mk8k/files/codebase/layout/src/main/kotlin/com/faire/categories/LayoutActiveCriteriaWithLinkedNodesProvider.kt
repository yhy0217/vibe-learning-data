package com.faire.categories

import com.faire.category.navigation.ActiveCriteriaWithLinkedNodesProvider
import com.faire.category.navigation.LeanCategoryNavigationLinkedCriteriaData
import com.faire.category.navigation.NavigationTreeNodesProvider.Companion.ROOT_PATH_IDENTIFIER
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea.NAVIGATION_INFRASTRUCTURE
import com.faire.layout.persistence.CategoryNavigationCriteriaQueries
import com.faire.layout.persistence.CategoryQueries
import com.faire.layout.persistence.DbCategoryTreeNode
import com.faire.layout.persistence.DbNavigationTreeNode
import com.faire.layout.persistence.NavigationQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.LeanCategoryNavigationCriteria
import com.faire.proto.data.NavigationCriteriaKey
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(NAVIGATION_INFRASTRUCTURE)
@Singleton
internal class LayoutActiveCriteriaWithLinkedNodesProvider @Inject constructor(
    private val transactor: Transactor,
) : ActiveCriteriaWithLinkedNodesProvider() {
    override fun getCriteria(): List<LeanCategoryNavigationCriteria> {
        return transactor.callReplicaReadOnly { session ->
            val categoryNodeCriteria = CategoryNavigationCriteriaQueries.listAllCriteriaWithLinkedNodes(session)
            val navigationNodeCriteria = CategoryNavigationCriteriaQueries.listAllCriteriaWithLinkedNavigationNodes(session)

            (categoryNodeCriteria + navigationNodeCriteria).distinctBy { it.token }.map { it.toLeanWire() }
        }
    }

    override fun getCriteriaWithAllLinkedNodes(
        keys: Set<NavigationCriteriaKey>,
    ): Map<NavigationCriteriaKey, Set<LeanCategoryNavigationLinkedCriteriaData>> {
        return getCriteriaWithAllLinkedNodesTemplate(
            transactor = transactor,
            getCriterias = { session, keys ->
                (
                    CategoryNavigationCriteriaQueries.listAllCriteriaWithLinkedNodes(session) +
                        CategoryNavigationCriteriaQueries.listAllCriteriaWithLinkedNavigationNodes(session)
                    )
                    .filter { it.criteriaKey in keys }
            },
            getAllCategoryTreeNodes = { session -> CategoryQueries.getAllActiveNodes(session) },
            getAllNavigationTreeNodes = { session -> NavigationQueries.getGetAllActiveNodes(session) },
            extractCriteriaData = { criteria ->
                val directlyLinkedPaths = criteria.linkedCategoryTreeNodes.mapToSet { it.pathIdentifier } +
                    criteria.linkedNavigationTreeNodes.map { it.pathIdentifier }
                LeanCategoryNavigationLinkedCriteriaData(
                    token = criteria.token.id,
                    navigationCriteriaKey = criteria.criteriaKey,
                    expectedValue = criteria.expectedValue,
                    linkedPathIdentifiers = directlyLinkedPaths,
                    isDefault = criteria.isDefault,
                )
            },
            getCategoryNodesGroupedByParents = ::getCategoryNodesGroupedByParents,
            getNavigationNodesGroupedByParent = ::getNavigationNodesGroupedByParent,
            getNavigationPathIdentifiersByBackingCategory = ::getNavigationPathIdentifiersByBackingCategory,
            keys = keys,
        )
    }

    /**
     * Builds a map of category nodes grouped by their parent path identifier.
     * @return Map<parentPathId, Set<childPathId>>
     */
    private fun getCategoryNodesGroupedByParents(
        session: ReadSession,
        allCategoryTreeNodes: List<DbCategoryTreeNode>,
    ): Map<String, Set<String>> {
        return allCategoryTreeNodes
            .groupBy(
                { it.parentNode?.pathIdentifier ?: ROOT_PATH_IDENTIFIER },
                { it.pathIdentifier },
            )
            .mapValues { it.value.toSet() }
    }

    /**
     * Builds a map of navigation nodes grouped by their parent path identifier.
     * @return Map<parentPathId, Set<childPathId>>
     */
    private fun getNavigationNodesGroupedByParent(
        session: ReadSession,
        allNavigationTreeNodes: List<DbNavigationTreeNode>,
    ): Map<String, Set<String>> {
        return allNavigationTreeNodes
            .map { dbNode ->
                val parentPathId = dbNode.parentCategoryNode?.pathIdentifier
                    ?: dbNode.parentNavigationNode?.pathIdentifier
                    ?: ROOT_PATH_IDENTIFIER
                parentPathId to dbNode.pathIdentifier
            }
            .groupBy({ it.first }, { it.second })
            .mapValues { it.value.toSet() }
    }

    /**
     * Builds a map of navigation path identifiers grouped by their backing category path identifier.
     * Maps each backing category path identifier to the set of navigation path identifiers that use it.
     * @return Map<backingCategoryPathId, Set<navigationPathIdentifiers>>
     */
    private fun getNavigationPathIdentifiersByBackingCategory(
        session: ReadSession,
        allNavigationTreeNodes: List<DbNavigationTreeNode>,
    ): Map<String, Set<String>> {
        return allNavigationTreeNodes
            .flatMap { dbNode ->
                dbNode.backingCategories.map { backingCategory ->
                    backingCategory.pathIdentifier to dbNode.pathIdentifier
                }
            }
            .groupBy({ it.first }, { it.second })
            .mapValues { it.value.toSet() }
    }
}
