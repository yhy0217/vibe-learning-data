package com.faire.catalogs.products.category

import com.faire.catalogs.category_tree.persistence.entities.DbCatalogCategoryTreeNodeProduct
import com.faire.catalogs.category_tree.persistence.entities.DbCatalogCategoryTreeNodeProductTable
import com.faire.catalogs.category_tree.persistence.queries.CategoryTreeNodeProductQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

@Suppress("UnusedReceiverParameter")
internal fun CategoryTreeNodeProductQueries.findAllForProduct(
    session: ReadSession,
    productToken: Token<PRODUCT>,
    includeDeleted: Boolean = false,
): List<DbCatalogCategoryTreeNodeProduct> {
    return session.createYawnCriteria(DbCatalogCategoryTreeNodeProductTable) { ctnp ->
        addEq(ctnp.productToken, productToken)
        if (!includeDeleted) {
            addEq(ctnp.deleted, false)
        }
    }.list()
}
