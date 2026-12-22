package com.faire.catalogs.persistence.queries

import com.faire.catalogs.persistence.entities.DbCatalogProductOptionCreationSourceTable
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

internal object ProductOptionCreationSourceQueries {

    fun existsByProductOptionToken(
        session: ReadSession,
        productOptionToken: Token<PRODUCT_OPTION>,
    ): Boolean {
        return session.createYawnCriteria(DbCatalogProductOptionCreationSourceTable) { productOptionCreationSource ->
            addEq(productOptionCreationSource.productOptionToken, productOptionToken)
        }.exists()
    }
}
