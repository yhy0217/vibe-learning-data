package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.TAXONOMY_ATTRIBUTE
import com.faire.common.TokenType.TAXONOMY_TYPE
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.ProductAttributeValueSource.BRAND_TAG
import org.hibernate.sql.JoinType

internal object TaxonomyQueries {
    /**
     * Returns layout-replicated [DbTaxonomyType] entities associated with the given category
     * path identifiers. Uses the layout service's own replicated category tree entities.
     */
    fun getTypesByCategoryPathIdentifiers(
        session: ReadSession,
        categoryPathIdentifiers: List<String>,
    ): List<DbTaxonomyType> {
        return session.createYawnProjectedCriteria(DbCategoryTreeNodeTaxonomyTypeTable) { categoryTreeNodeTaxonomyTypes ->
            val categoryTreeNodes = join(categoryTreeNodeTaxonomyTypes.categoryTreeNode)
            addIn(categoryTreeNodes.pathIdentifier, categoryPathIdentifiers)
            addEq(categoryTreeNodes.deleted, false)
            addEq(categoryTreeNodes.active, true)
            addEq(categoryTreeNodeTaxonomyTypes.deleted, false)
            project(categoryTreeNodeTaxonomyTypes.taxonomyType)
        }.list()
    }

    fun getPathIdentifiersForTaxonomyTypes(
        session: ReadSession,
        taxonomyTypeTokens: Collection<Token<TAXONOMY_TYPE>>,
        treeLevel: Int,
    ): List<String> {
        if (taxonomyTypeTokens.isEmpty()) return listOf()
        return session.createYawnProjectedCriteria(DbCategoryTreeNodeTaxonomyTypeTable) { row ->
            val categoryTreeNode = join(row.categoryTreeNode)
            val taxonomyType = join(row.taxonomyType)
            addIn(taxonomyType.token, taxonomyTypeTokens)
            addEq(categoryTreeNode.deleted, false)
            addEq(categoryTreeNode.active, true)
            addEq(categoryTreeNode.treeLevel, treeLevel)
            addEq(row.deleted, false)
            project(categoryTreeNode.pathIdentifier)
        }.list().distinct().sorted()
    }

    /**
     * Returns the brand-tagged taxonomy attribute value rows of [productTokens], with their taxonomy attribute and
     * constrained value joined.
     *
     * Parity contract, mirroring `DbBackendProduct.getProductTaxonomyAttributeValues`: only non-deleted rows
     * whose source is [BRAND_TAG] are included, so GPT-tagged and admin exclusion rows are excluded here and
     * remain the caller's concern.
     *
     * The joined taxonomy records are deliberately *not* filtered on `deleted`: the monolith accessor this
     * replaces surfaces a value whose referenced attribute or constrained value was deleted afterwards, and
     * diverging here would change what a ported producer renders. That is also why this does not route
     * through `LayoutProductAttributeFetcher` — it inner-joins and applies both `deleted` filters, drops
     * free-form values entirely, and applies its own source-selection and admin-override rules.
     */
    fun getBrandTaggedProductTaxonomyAttributeValues(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): List<DbProductTaxonomyAttributeValue> {
        if (productTokens.isEmpty()) {
            return listOf()
        }

        return session.createYawnCriteria(DbProductTaxonomyAttributeValueTable) { productAttributeValue ->
            addIn(productAttributeValue.productToken, productTokens)
            addEq(productAttributeValue.deleted, false)
            addEq(productAttributeValue.source, BRAND_TAG)
            join(productAttributeValue.taxonomyAttribute, JoinType.LEFT_OUTER_JOIN)
            join(productAttributeValue.taxonomyAttributeValue, JoinType.LEFT_OUTER_JOIN)
        }.list()
    }

    /**
     * Returns the tokens of the taxonomy attributes that the brand-tagged attribute values of [productTokens]
     * reference, with the same row filters as [getBrandTaggedProductTaxonomyAttributeValues].
     *
     * Reads the token column on the value row without joining the attribute, so tokens are returned whether or not
     * their attribute row exists or was deleted afterwards.
     */
    fun getBrandTaggedTaxonomyAttributeTokens(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
    ): Set<Token<TAXONOMY_ATTRIBUTE>> {
        if (productTokens.isEmpty()) {
            return setOf()
        }

        return session.createYawnProjectedCriteria(DbProductTaxonomyAttributeValueTable) { productAttributeValue ->
            addIn(productAttributeValue.productToken, productTokens)
            addEq(productAttributeValue.deleted, false)
            addEq(productAttributeValue.source, BRAND_TAG)
            project(productAttributeValue.taxonomyAttributeToken)
        }.distinct().set()
    }

    fun getAttributesByToken(
        session: ReadSession,
        tokens: Collection<Token<TAXONOMY_ATTRIBUTE>>,
        eagerLoadAttributeValues: Boolean = false,
    ): Set<DbTaxonomyAttribute> {
        return session.createYawnCriteria(DbTaxonomyAttributeTable) { taxonomyAttribute ->
            addIn(taxonomyAttribute.token, tokens)
            addEq(taxonomyAttribute.deleted, false)
            if (eagerLoadAttributeValues) {
                join(taxonomyAttribute.taxonomyAttributeValues, JoinType.LEFT_OUTER_JOIN)
            }
        }.set()
    }
}
