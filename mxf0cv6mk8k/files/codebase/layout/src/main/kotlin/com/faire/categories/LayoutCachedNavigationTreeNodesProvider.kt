package com.faire.categories

import com.faire.category.CategoryTreeNodeData
import com.faire.category.navigation.CachedNavigationTreeNodesProvider
import com.faire.category.navigation.CategoryTreeNodeCommon.CATEGORIES_USED_BY_HUB_PAGES_COMMON
import com.faire.category.navigation.NavigationCatNavFilterKey
import com.faire.category.navigation.NavigationTreeNodesProvider.Companion.ROOT_PATH_IDENTIFIER
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.core.cache.CaffeineProvider
import com.faire.core.cache.WireAdapter
import com.faire.layout.persistence.CategoryQueries
import com.faire.layout.persistence.DbLayoutImage
import com.faire.layout.persistence.DbNavigationTreeNode
import com.faire.layout.persistence.NavigationQueries
import com.faire.layout.persistence.NavigationTreeNodeQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.proto.data.CategoryTreeNodeMetadata
import com.faire.proto.data.NavigationTreeNode
import jakarta.inject.Inject
import jakarta.inject.Singleton
import kotlin.collections.plus

@Singleton
internal class LayoutCachedNavigationTreeNodesProvider @Inject constructor(
    caffeineProvider: CaffeineProvider,
    private val transactor: Transactor,
    private val layoutNavigationTreeProviderUtils: LayoutNavigationTreeProviderUtils,
    private val wireAdapter: WireAdapter,
) : CachedNavigationTreeNodesProvider(
    caffeineProvider,
) {
    override fun loadNavigationNodeBackingCategories(keys: Set<String>): Map<String, Set<String>> {
        val pathIdentifiersToBackingCategoryPathIds = transactor.callReplicaReadOnly { session ->
            val dbNodes = NavigationQueries.getNodesByPathIdentifiers(session, keys)
            dbNodes.associate { dbNode ->
                dbNode.pathIdentifier to dbNode.backingCategories.mapToSet { it.pathIdentifier }
            }
        }
        return keys.associateWith { pathIdentifiersToBackingCategoryPathIds.getOrElse(it) { setOf() } }
    }

    override fun loadNavigationNodeBrandTokens(keys: Set<String>): Map<String, Set<Token<BRAND>>> {
        val pathIdentifiersToBrandTokens = transactor.callReplicaReadOnly { session ->
            val dbNodes = NavigationQueries.getNodesByPathIdentifiers(session, keys)
            dbNodes.associate { dbNode ->
                dbNode.pathIdentifier to dbNode.curatedBrandTokens
            }
        }
        return keys.associateWith { pathIdentifiersToBrandTokens.getOrElse(it) { setOf() } }
    }

    override fun loadNavigationNodeKeywords(
        keys: Set<String>,
    ): Map<String, Set<String>> {
        val pathIdentifiersToKeywords = transactor.callReplicaReadOnly { session ->
            val dbNodes = NavigationQueries.getNodesByPathIdentifiers(session, keys)
            dbNodes.associate { dbNode ->
                dbNode.pathIdentifier to dbNode.keywords.toSet()
            }
        }
        return keys.associateWith { pathIdentifiersToKeywords.getOrElse(it) { setOf() } }
    }

    override fun loadNavigationTreeNodeFilters(
        keys: Set<String>,
    ): Map<String, List<NavigationCatNavFilterKey>> {
        val pathIdentifierToFilters = transactor.callReplicaReadOnly { session ->
            val dbNodes = NavigationQueries.getNodesByPathIdentifiers(session, keys)
            dbNodes.associate { dbNode ->
                dbNode.pathIdentifier to dbNode.filters.map { NavigationCatNavFilterKey.valueOf(it.name) }
            }
        }
        return keys.associateWith { pathIdentifierToFilters.getOrElse(it) { listOf() } }
    }

    override fun getNavigationTreeNodesGroupedByParentPathId(
        key: GeneralCategoriesCacheKey,
    ): Map<String, List<CategoryTreeNodeData>> {
        return transactor.callReplicaReadOnly { session ->
            val categoryTreeNodesByParent =
                layoutNavigationTreeProviderUtils.getCategoryTreeNodesGroupedByParentPathIdentifier(
                    session = session,
                    locale = key.localeKey,
                )
            val allActiveNavigationTreeNodes = NavigationQueries.getGetAllActiveNodes(session)
            val allActiveCategoryTreeNodes = CategoryQueries.getAllActiveNodes(session)
            val categoryPathIdentifierByToken = allActiveCategoryTreeNodes.associate { it.token to it.pathIdentifier }
            val navigationPathIdentifierByToken = allActiveNavigationTreeNodes.associate { it.token to it.pathIdentifier }

            // Bulk-loads localized names and images for every node in one query each, instead of relying on
            // per-node lazy Hibernate loads of DbNavigationTreeNode.localizedData / .images (an N+1 query pattern
            // for trees with many nodes).
            val bulkLocalizedDataByToken = NavigationTreeNodeQueries.findLocalizedDataByTokenAndLocaleOrNull(
                session = session,
                keys = allActiveNavigationTreeNodes.mapTo(mutableSetOf()) { it.token to key.localeKey },
            ).mapKeys { (tokenAndLocale, _) -> tokenAndLocale.first }
            val bulkImagesByToken = NavigationTreeNodeQueries.getImagesByNodeTokens(
                session = session,
                nodeTokens = allActiveNavigationTreeNodes.map { it.token },
            )

            val navigationTreeNodesByParent = allActiveNavigationTreeNodes
                .groupBy { dbNode ->
                    // Fast path: resolve via the maps above instead of the lazy parentCategoryNode/
                    // parentNavigationNode associations, avoiding a per-node query. Falls back to the lazy load
                    // only when the parent is missing from the active-only maps (e.g. deactivated), so an active
                    // child isn't wrongly promoted to root.
                    dbNode.parentCategoryNodeToken?.let {
                        categoryPathIdentifierByToken[it] ?: dbNode.parentCategoryNode?.pathIdentifier
                    }
                        ?: dbNode.parentNavigationNodeToken?.let {
                            navigationPathIdentifierByToken[it] ?: dbNode.parentNavigationNode?.pathIdentifier
                        }
                        ?: ROOT_PATH_IDENTIFIER
                }
                .mapValues { (_, dbNodes) ->
                    dbNodes.map { dbNode ->
                        categoryTreeNodeFromDb(
                            session = session,
                            dbNavigationTreeNode = dbNode,
                            localizedData = bulkLocalizedDataByToken[dbNode.token],
                            images = bulkImagesByToken[dbNode.token] ?: setOf(),
                        )
                    }
                }

            (navigationTreeNodesByParent.keys + categoryTreeNodesByParent.keys).associateWith { parent ->
                (navigationTreeNodesByParent[parent] ?: listOf()) + (categoryTreeNodesByParent[parent] ?: listOf())
            }
        }
    }

    override fun getNavigationNodePathsToParentPathIdentifiers(session: ReadSession): Map<String, String> {
        val navigationTreeNodes = NavigationQueries.getGetAllActiveNodes(session)
        val categoryTreeNodes = CategoryQueries.getAllActiveNodes(session)
        val categoryPathIdentifierByToken = categoryTreeNodes.associate { it.token to it.pathIdentifier }
        val navigationPathIdentifierByToken = navigationTreeNodes.associate { it.token to it.pathIdentifier }

        // Both branches below try the active-only map first, falling back to the lazy association only when the
        // parent is missing from it (e.g. deactivated), so an active child isn't wrongly promoted to root.
        return categoryTreeNodes.associate { dbNode ->
            dbNode.pathIdentifier to
                (
                    dbNode.parentNodeToken?.let {
                        categoryPathIdentifierByToken[it] ?: dbNode.parentNode?.pathIdentifier
                    } ?: ROOT_PATH_IDENTIFIER
                    )
        } + navigationTreeNodes.associate { dbNode ->
            dbNode.pathIdentifier to
                (
                    dbNode.parentCategoryNodeToken?.let {
                        categoryPathIdentifierByToken[it] ?: dbNode.parentCategoryNode?.pathIdentifier
                    }
                        ?: dbNode.parentNavigationNodeToken?.let {
                            navigationPathIdentifierByToken[it] ?: dbNode.parentNavigationNode?.pathIdentifier
                        }
                        ?: ROOT_PATH_IDENTIFIER
                    )
        }
    }

    private fun categoryTreeNodeFromDb(
        session: ReadSession,
        dbNavigationTreeNode: DbNavigationTreeNode,
        localizedData: DbNavigationTreeNode.DbLocalizedData?,
        images: Collection<DbLayoutImage>,
    ): CategoryTreeNodeData {
        return CategoryTreeNodeData(
            token = dbNavigationTreeNode.token.id,
            urlId = dbNavigationTreeNode.urlId,
            englishDisplayName = dbNavigationTreeNode.displayName,
            uniqueDisplayName = localizedData?.uniqueDisplayName ?: dbNavigationTreeNode.uniqueDisplayName,
            name = localizedData?.displayName ?: dbNavigationTreeNode.displayName,
            pathIdentifier = dbNavigationTreeNode.pathIdentifier,
            position = dbNavigationTreeNode.layoutOrder,
            active = dbNavigationTreeNode.active,
            images = images.map { wireAdapter.toWire(it) },
            treeLevel = dbNavigationTreeNode.pathIdentifier.split("|").size,
            nodeDataType = NavigationTreeNode.NodeDataType.NAVIGATION,
            nodeContentType = dbNavigationTreeNode.nodeContentType,
            featuredStatus = dbNavigationTreeNode.featuredStatus,
            // Redundant fields (brandTokens/redirectKeywords) are omitted from the navigation tree cache;
            // consumers that need them read via the dedicated per-path-identifier accessors instead.
            brandTokens = listOf(),
            redirectKeywords = listOf(),
            categoryTreeNodeMetadata = getCategoryTreeNodeMetadata(
                session = session,
                dbNavigationTreeNode = dbNavigationTreeNode,
            ),
        )
    }

    private fun getCategoryTreeNodeMetadata(
        session: ReadSession,
        dbNavigationTreeNode: DbNavigationTreeNode,
    ): CategoryTreeNodeMetadata? {
        // only C1s should be considered as HUBs
        return if (dbNavigationTreeNode.urlId in CATEGORIES_USED_BY_HUB_PAGES_COMMON
            && dbNavigationTreeNode.parentCategoryNodeToken == null
            && dbNavigationTreeNode.parentNavigationNodeToken == null
        ) {
            CategoryTreeNodeMetadata(categoryGroup = CategoryTreeNodeMetadata.CategoryGroup.HUB)
        } else {
            null
        }
    }
}
