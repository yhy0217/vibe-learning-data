package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.product.CountType

private const val NO_CATEGORY_TREE_VALUE = 0
private const val NO_IDENTIFIER = ""

/**
 * Helper functions for querying the brand product count table.
 */
internal object BrandProductCountQueries : EntityQueries<DbBrandProductCount>(DbBrandProductCount::class.java) {

    fun getPublishedProductsCount(session: ReadSession, brandToken: Token<BRAND>): DbBrandProductCount? {
        return session.createYawnCriteria(DbBrandProductCountTable) { row ->
            addEq(row.cid.brandToken, brandToken)
            addEq(row.cid.countType, CountType.PUBLISHED)
            addEq(row.cid.categoryTreeTypeValue, NO_CATEGORY_TREE_VALUE)
            addEq(row.cid.categoryTreeUserGroupValue, NO_CATEGORY_TREE_VALUE)
            addEq(row.cid.identifier, NO_IDENTIFIER)
        }.uniqueResult()
    }
}
