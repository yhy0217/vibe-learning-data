package com.faire.categories

import com.faire.category.CategoryTreeNodeData
import com.faire.category.navigation.NavigationTreeNodesProvider.Companion.ROOT_PATH_IDENTIFIER
import com.faire.common.Token
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.common.mapToSet
import com.faire.core.cache.WireAdapter
import com.faire.layout.persistence.CategoryQueries
import com.faire.layout.persistence.DbCategoryTreeNode
import com.faire.layout.persistence.DbCategoryTreeNodeMetadataTable
import com.faire.layout.persistence.DbCategoryTreeNode_DbLocalizedDataTable
import com.faire.layout.persistence.DbLayoutImage
import com.faire.localization.LocaleKey
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.CategoryTreeNodeMetadata
import com.faire.proto.data.NavigationTreeNode
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class LayoutNavigationTreeProviderUtils @Inject constructor(
    private val wireAdapter: WireAdapter,
) {
    fun getCategoryTreeNodesGroupedByParent(
        session: ReadSession,
        locale: LocaleKey,
    ): Map<CategoryTreeNodeData?, List<CategoryTreeNodeData>> {
        val localizedData = session.createYawnCriteria(DbCategoryTreeNode_DbLocalizedDataTable) { row ->
            val categoryTreeNodes = join(row.categoryTreeNode)
            addEq(row.cid.localeId, locale)
            addEq(categoryTreeNodes.active, true)
            addEq(categoryTreeNodes.deleted, false)
        }.set()

        val localizedDataByNodeToken = localizedData.associateBy { it.cid.categoryTreeNodeToken }

        // Bulk-loads images for every node in one query, instead of relying on a per-node lazy Hibernate
        // load of DbCategoryTreeNode.images (an N+1 query pattern for trees with many nodes).
        val imagesByToken = CategoryQueries.getImagesByNodeTokens(session, localizedDataByNodeToken.keys)

        val categoryTreeNodeDataByToken = categoryTreeNodesFromDb(session, localizedData, imagesByToken).toMutableMap()

        return localizedData
            .filter { localizedDatum ->
                localizedDatum.categoryTreeNode.parentNodeToken in localizedDataByNodeToken.keys ||
                    localizedDatum.categoryTreeNode.parentNodeToken == null
            }
            .groupBy(
                keySelector = { dbLocalizedData ->
                    val parentNodeToken = dbLocalizedData.categoryTreeNode.parentNodeToken
                    parentNodeToken?.let { categoryTreeNodeToken ->
                        categoryTreeNodeDataByToken.getOrPut(categoryTreeNodeToken) {
                            categoryTreeNodesFromDb(
                                session,
                                setOf(localizedDataByNodeToken.getValue(categoryTreeNodeToken)),
                                imagesByToken,
                            ).getValue(categoryTreeNodeToken)
                        }
                    }
                },
                valueTransform = { dbLocalizedData ->
                    val categoryTreeNodeToken = dbLocalizedData.categoryTreeNode.token
                    categoryTreeNodeDataByToken.getOrPut(categoryTreeNodeToken) {
                        categoryTreeNodesFromDb(
                            session,
                            setOf(dbLocalizedData),
                            imagesByToken,
                        ).getValue(categoryTreeNodeToken)
                    }
                },
            )
    }

    fun getCategoryTreeNodesGroupedByParentPathIdentifier(
        session: ReadSession,
        locale: LocaleKey,
    ): Map<String, List<CategoryTreeNodeData>> {
        val localizedData = session.createYawnCriteria(DbCategoryTreeNode_DbLocalizedDataTable) { row ->
            val categoryTreeNodes = join(row.categoryTreeNode)
            addEq(row.cid.localeId, locale)
            addEq(categoryTreeNodes.active, true)
            addEq(categoryTreeNodes.deleted, false)
        }.set()

        val localizedDataByNodeToken = localizedData.associateBy { it.cid.categoryTreeNodeToken }

        // Bulk-loads images for every node in one query, instead of relying on a per-node lazy Hibernate
        // load of DbCategoryTreeNode.images (an N+1 query pattern for trees with many nodes).
        val imagesByToken = CategoryQueries.getImagesByNodeTokens(session, localizedDataByNodeToken.keys)

        val categoryTreeNodeDataByToken = categoryTreeNodesFromDb(session, localizedData, imagesByToken).toMutableMap()

        return localizedData
            .filter { localizedDatum ->
                localizedDatum.categoryTreeNode.parentNodeToken in localizedDataByNodeToken.keys ||
                    localizedDatum.categoryTreeNode.parentNodeToken == null
            }
            .groupBy(
                { localizedDatum ->
                    localizedDatum.categoryTreeNode.parentNodeToken
                        ?.let { categoryTreeNodeDataByToken[it]?.pathIdentifier }
                        ?: ROOT_PATH_IDENTIFIER
                },
                { categoryTreeNodeDataByToken.getValue(it.categoryTreeNode.token) },
            )
    }

    private fun categoryTreeNodesFromDb(
        session: ReadSession,
        dbCategoryTreeNodeLocalizedDatas: Set<DbCategoryTreeNode.DbLocalizedData>,
        imagesByToken: Map<Token<CATEGORY_TREE_NODE>, Set<DbLayoutImage>>,
    ): Map<Token<CATEGORY_TREE_NODE>, CategoryTreeNodeData> {
        val nodeMetadataByToken = categoryTreeNodeMetadatasFromDb(
            session,
            dbCategoryTreeNodeLocalizedDatas.mapToSet { it.categoryTreeNode.token },
        )

        return dbCategoryTreeNodeLocalizedDatas.associateBy(
            keySelector = { it.categoryTreeNode.token },
            valueTransform = { dbCategoryTreeNodeLocalizedData ->
                val dbCategoryTreeNode = dbCategoryTreeNodeLocalizedData.categoryTreeNode
                CategoryTreeNodeData(
                    token = dbCategoryTreeNode.token.id,
                    urlId = dbCategoryTreeNode.urlId,
                    englishDisplayName = dbCategoryTreeNode.englishDisplayName,
                    uniqueDisplayName = dbCategoryTreeNodeLocalizedData.uniqueDisplayName,
                    name = dbCategoryTreeNodeLocalizedData.displayName,
                    pathIdentifier = dbCategoryTreeNode.pathIdentifier,
                    treeLevel = dbCategoryTreeNode.treeLevel,
                    active = dbCategoryTreeNode.active,
                    images = imagesByToken[dbCategoryTreeNode.token]?.map { wireAdapter.toWire(it) } ?: listOf(),
                    position = dbCategoryTreeNode.position,
                    categoryTreeNodeMetadata = nodeMetadataByToken[dbCategoryTreeNode.token],
                    nodeDataType = NavigationTreeNode.NodeDataType.CATEGORY,
                    // Default to Product for DbCategoryTreeNode
                    nodeContentType = NavigationTreeNode.NodeContentType.PRODUCT,
                )
            },
        )
    }

    private fun categoryTreeNodeMetadatasFromDb(
        session: ReadSession,
        categoryTreeNodeTokens: Set<Token<CATEGORY_TREE_NODE>>,
    ): Map<Token<CATEGORY_TREE_NODE>, CategoryTreeNodeMetadata> {
        val byToken = session.createYawnCriteria(DbCategoryTreeNodeMetadataTable) { row ->
            addIn(row.categoryTreeNodeToken, categoryTreeNodeTokens)
        }.set().associateBy { it.categoryTreeNodeToken }
        return categoryTreeNodeTokens.mapNotNull { categoryTreeNodeToken ->
            val dbCategoryTreeNodeMetadata = byToken[categoryTreeNodeToken]
            dbCategoryTreeNodeMetadata?.let {
                categoryTreeNodeToken to CategoryTreeNodeMetadata(
                    showVerticalTile = dbCategoryTreeNodeMetadata.showVerticalTile,
                    isAlcoholCategory = dbCategoryTreeNodeMetadata.isAlcoholCategory,
                    categoryGroup = dbCategoryTreeNodeMetadata.categoryGroup,
                )
            }
        }.toMap()
    }
}
