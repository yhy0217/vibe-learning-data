package com.faire.catalogs.brand_product_tags.persistence.queries

import com.faire.catalogs.persistence.entities.DbCatalogBrandProductTagRelation
import com.faire.catalogs.persistence.entities.DbCatalogBrandProductTagRelationTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_PRODUCT_TAG
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.yawn.project.YawnProjections

object CatalogsBrandProductTagRelationQueries {
    fun findBrandProductTagRelation(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        brandProductTagToken: Token<BRAND_PRODUCT_TAG>,
        includeDeleted: Boolean = false,
    ): DbCatalogBrandProductTagRelation? {
        return session.createYawnCriteria(DbCatalogBrandProductTagRelationTable) { relations ->
            addEq(relations.cid.productToken, productToken)
            addEq(relations.cid.brandProductTagToken, brandProductTagToken)
            if (!includeDeleted) {
                addEq(relations.deleted, false)
            }
        }.uniqueResult()
    }

    fun existBrandProductTagRelationsByTag(
        session: ReadSession,
        brandProductTagToken: Token<BRAND_PRODUCT_TAG>,
        includeDeleted: Boolean = false,
    ): Boolean {
        return session.createYawnCriteria(DbCatalogBrandProductTagRelationTable) { relations ->
            addEq(relations.cid.brandProductTagToken, brandProductTagToken)
            if (!includeDeleted) {
                addEq(relations.deleted, false)
            }
        }.exists()
    }

    /**
     * Returns the tokens of the brand product tags associated with [productToken], or an empty list if it
     * has none. See [findAllBrandProductTagTokensByProductTokens] to resolve several products in one query.
     */
    fun findAllBrandProductTagTokensByProductToken(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        includeDeleted: Boolean = false,
    ): List<Token<BRAND_PRODUCT_TAG>> {
        return findAllBrandProductTagTokensByProductTokens(session, listOf(productToken), includeDeleted)[productToken]
            .orEmpty()
    }

    /**
     * Returns the tokens of the brand product tags associated with each of [productTokens].
     *
     * A product with no tag associations is absent from the returned map rather than mapped to an empty
     * list. Soft-deleted associations are excluded unless [includeDeleted] is true, and associations whose
     * brand product tag row no longer exists are always excluded (inner join on the tag). The tag tokens for
     * a given product are in no particular order.
     */
    fun findAllBrandProductTagTokensByProductTokens(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
        includeDeleted: Boolean = false,
    ): Map<Token<PRODUCT>, List<Token<BRAND_PRODUCT_TAG>>> {
        if (productTokens.isEmpty()) return mapOf()

        return session.createYawnProjectedCriteria(DbCatalogBrandProductTagRelationTable) { tagRelations ->
            addIn(tagRelations.cid.productToken, productTokens)
            if (!includeDeleted) {
                addEq(tagRelations.deleted, false)
            }
            val tags = join(tagRelations.brandProductTag)
            project(YawnProjections.pair(tagRelations.cid.productToken, tags.token))
        }.list()
            .groupBy(keySelector = { it.first }, valueTransform = { it.second })
    }
}
