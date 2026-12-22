package com.faire.catalogs.category_tree.persistence.queries

import com.faire.catalogs.category_tree.persistence.entities.DbCatalogCategoryTreeNode
import com.faire.catalogs.category_tree.persistence.entities.DbCatalogCategoryTreeNodeProduct
import com.faire.catalogs.category_tree.persistence.entities.DbCatalogCategoryTreeNodeProductTable
import com.faire.catalogs.category_tree.persistence.entities.DbCatalogCategoryTreeNodeTaxonomyType
import com.faire.catalogs.category_tree.persistence.entities.DbCatalogCategoryTreeNodeTaxonomyTypeTable
import com.faire.catalogs.persistence.taxonomy.entities.DbCatalogTaxonomyType
import com.faire.common.Token
import com.faire.common.TokenType.CATEGORY_TREE_NODE
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.yawn.project.YawnProjection

object CatalogCategoryQueries {

    fun getTaxonomyTypesForCategoryPathIdentifiers(
        session: ReadSession,
        pathIdentifiers: List<String>,
    ): List<String> {
        return session.createYawnProjectedCriteria(DbCatalogCategoryTreeNodeTaxonomyTypeTable) { nodeTaxonomyTypes ->
            val categoryTreeNodes = join(nodeTaxonomyTypes.categoryTreeNode)
            val taxonomyType = join(nodeTaxonomyTypes.taxonomyType)
            addEq(nodeTaxonomyTypes.deleted, false)
            addEq(categoryTreeNodes.deleted, false)
            addEq(categoryTreeNodes.active, true)
            addEq(taxonomyType.deleted, false)
            addIn(categoryTreeNodes.pathIdentifier, pathIdentifiers)
            project(taxonomyType.name)
        }.list()
    }

    fun getCategoryTreeNodesForTaxonomyType(
        session: ReadSession,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>,
    ): List<DbCatalogCategoryTreeNode> {
        return getCategoryTreeNodesForTaxonomyTypes(
            session,
            listOf(taxonomyTypeToken),
        ).getOrElse(taxonomyTypeToken) { listOf() }
    }

    fun getCatalogCategoryTreeNodeTaxonomyTypeOrNull(
        session: ReadSession,
        categoryTreeNodeToken: Token<CATEGORY_TREE_NODE>,
        taxonomyTypeToken: Token<TAXONOMY_TYPE>,
    ): DbCatalogCategoryTreeNodeTaxonomyType? {
        return session.createYawnCriteria(DbCatalogCategoryTreeNodeTaxonomyTypeTable) { nodeTaxonomyTypes ->
            addEq(nodeTaxonomyTypes.categoryTreeNodeToken, categoryTreeNodeToken)
            addEq(nodeTaxonomyTypes.taxonomyTypeToken, taxonomyTypeToken)
        }.uniqueResult()
    }

    fun getCategoryPathIdentifiersForTaxonomyTypes(
        session: ReadSession,
        typeIds: Collection<Id<DbCatalogTaxonomyType>>,
        activeNodesOnly: Boolean = false,
    ): Map<Id<DbCatalogTaxonomyType>, List<String>> {
        return session.createYawnProjectedCriteria(DbCatalogCategoryTreeNodeTaxonomyTypeTable) { nodeTaxonomyTypes ->
            val categoryTreeNodes = join(nodeTaxonomyTypes.categoryTreeNode)
            val taxonomyType = join(nodeTaxonomyTypes.taxonomyType)
            addEq(nodeTaxonomyTypes.deleted, false)
            addEq(categoryTreeNodes.deleted, false)
            addIn(taxonomyType.id, typeIds)
            if (activeNodesOnly) {
                addEq(categoryTreeNodes.active, true)
            }
            project(
                CatalogTaxonomyTypeIdCategoryPathIdentifierProjection.create(
                    pathIdentifier = categoryTreeNodes.pathIdentifier,
                    typeId = taxonomyType.id,
                ),
            )
        }.list()
            .groupBy { it.typeId }
            .mapValues { (_, typeIdPathIdentifiers) -> typeIdPathIdentifiers.map { it.pathIdentifier } }
    }

    fun getCategoryTreeNodesForTaxonomyTypes(
        session: ReadSession,
        tokens: Collection<Token<TAXONOMY_TYPE>>,
    ): Map<Token<TAXONOMY_TYPE>, List<DbCatalogCategoryTreeNode>> {
        return session.createYawnCriteria(DbCatalogCategoryTreeNodeTaxonomyTypeTable) { nodeTaxonomyTypes ->
            val categoryTreeNodes = join(nodeTaxonomyTypes.categoryTreeNode)
            addEq(nodeTaxonomyTypes.deleted, false)
            addEq(categoryTreeNodes.deleted, false)
            addIn(nodeTaxonomyTypes.taxonomyTypeToken, tokens)
        }.list()
            .groupBy { it.taxonomyTypeToken }
            .mapValues { entry -> entry.value.map { it.categoryTreeNode!! } }
    }

    fun getCategoryTreeNodeProducts(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        includeDeleted: Boolean = false,
    ): List<DbCatalogCategoryTreeNodeProduct> {
        return session.createYawnCriteria(DbCatalogCategoryTreeNodeProductTable) { treeNodeProduct ->
            addEq(treeNodeProduct.productToken, productToken)
            if (!includeDeleted) {
                addEq(treeNodeProduct.deleted, false)
            }
        }.list()
    }
}

@YawnProjection
internal data class CatalogTaxonomyTypeIdCategoryPathIdentifier(
    val typeId: Id<DbCatalogTaxonomyType>,
    val pathIdentifier: String,
)
