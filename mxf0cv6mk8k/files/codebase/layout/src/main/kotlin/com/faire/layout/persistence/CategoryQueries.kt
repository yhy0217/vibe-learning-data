package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.CategoryTreeNodeMetadata.CategoryGroup

internal object CategoryQueries {
    fun getAllActiveNodes(session: ReadSession): List<DbCategoryTreeNode> {
        return session.createYawnCriteria(DbCategoryTreeNodeTable) { row ->
            addEq(row.deleted, false)
            addEq(row.active, true)
        }.list()
    }

    /**
     * Bulk-loads images for the given nodes, avoiding the per-node lazy load of [DbCategoryTreeNode.images].
     * Chunked to keep each query's IN clause bounded, since the full active tree can have many nodes.
     */
    fun getImagesByNodeTokens(
        session: ReadSession,
        nodeTokens: Collection<Token<CATEGORY_TREE_NODE>>,
    ): Map<Token<CATEGORY_TREE_NODE>, Set<DbLayoutImage>> {
        if (nodeTokens.isEmpty()) return mapOf()
        return nodeTokens.chunked(500).flatMap { nodeTokensChunk ->
            session.createYawnCriteria(DbCategoryTreeNodeTable) { nodes ->
                join(nodes.images)
                addIn(nodes.token, nodeTokensChunk)
            }.list()
        }.associate { it.token to it.images }
    }

    fun getCategoryTreeNodesByTaxonomyTypeTokens(
        session: ReadSession,
        tokens: Collection<Token<TAXONOMY_TYPE>>,
    ): Map<Token<TAXONOMY_TYPE>, List<DbCategoryTreeNode>> {
        return session.createYawnCriteria(DbCategoryTreeNodeTaxonomyTypeTable) { row ->
            val categoryTreeNodes = join(row.categoryTreeNode)
            val taxonomyType = join(row.taxonomyType)
            addEq(row.deleted, false)
            addEq(categoryTreeNodes.deleted, false)
            addIn(taxonomyType.token, tokens)
        }.list()
            .groupBy { it.taxonomyType.token }
            .mapValues { entry -> entry.value.map { it.categoryTreeNode } }
    }

    fun isPathIdentifierInGroups(
        session: ReadSession,
        pathIdentifier: String,
        categoryGroups: Set<CategoryGroup>,
    ): Boolean {
        return session.createYawnCriteria(DbCategoryTreeNodeTable) { row ->
            val categoryTreeNodeMetadata = join(row.categoryTreeNodeMetadata)
            addEq(row.deleted, false)
            addEq(row.pathIdentifier, pathIdentifier)
            addIn(categoryTreeNodeMetadata.categoryGroup, categoryGroups)
        }.exists()
    }

    fun fetchTreeNodePathIdentifiersByProduct(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        treeLevel: Int,
    ): List<String> {
        return session.createYawnProjectedCriteria(DbCategoryTreeNodeProductTable) { row ->
            val categoryTreeNodes = join(row.categoryTreeNode)
            addEq(row.cid.productToken, productToken)
            addEq(row.deleted, false)
            addEq(categoryTreeNodes.treeLevel, treeLevel)
            addEq(categoryTreeNodes.deleted, false)

            project(row.cid.categoryTreeNodePathIdentifier)
        }.list()
    }
}
