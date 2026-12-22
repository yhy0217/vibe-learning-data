package com.faire.brand_product_tags

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_PRODUCT_TAG
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.product.DbBackendBrandProductTagRelation
import com.faire.product.DbBackendBrandProductTagRelationEntityQueryScope
import com.faire.product.DbBackendBrandProductTagRelationTable
import com.faire.product.DbBackendBrandProductTagRelationTableDefType

object BackendBrandProductTagRelationQueries {
    private fun DbBackendBrandProductTagRelationEntityQueryScope.filterDeleted(
        relations: DbBackendBrandProductTagRelationTableDefType,
        includeDeleted: Boolean,
    ) {
        if (!includeDeleted) {
            addEq(relations.deleted, false)
        }
    }
    fun findBrandProductTagRelation(
        session: ReadSession,
        productToken: Token<PRODUCT>,
        brandProductTagToken: Token<BRAND_PRODUCT_TAG>,
        includeDeleted: Boolean = false,
    ): DbBackendBrandProductTagRelation? {
        return session.createYawnCriteria(DbBackendBrandProductTagRelationTable) { relations ->
            addEq(relations.cid.productToken, productToken)
            addEq(relations.cid.brandProductTagToken, brandProductTagToken)
            filterDeleted(relations, includeDeleted)
        }.uniqueResult()
    }

    fun findBrandProductTagRelationsForProducts(
        session: ReadSession,
        productTokens: List<Token<PRODUCT>>,
        includeDeleted: Boolean = false,
    ): Map<Token<PRODUCT>, List<DbBackendBrandProductTagRelation>> {
        return session.createYawnCriteria(DbBackendBrandProductTagRelationTable) { relations ->
            addIn(relations.cid.productToken, productTokens)
            filterDeleted(relations, includeDeleted)
        }.list()
            .groupBy { it.cid.productToken }
    }
}
