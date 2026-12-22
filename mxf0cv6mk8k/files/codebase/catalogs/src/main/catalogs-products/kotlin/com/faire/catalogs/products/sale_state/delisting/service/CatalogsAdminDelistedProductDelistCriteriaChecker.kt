@file:TagProductArea(ProductArea.PRODUCT_DELISTING)

package com.faire.catalogs.products.sale_state.delisting.service

import com.faire.catalogs.persistence.delisting.queries.AdminDelistedProductQueries
import com.faire.catalogs.products.api.ProductDelistCriteriaChecker
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CatalogsAdminDelistedProductDelistCriteriaChecker @Inject constructor() : ProductDelistCriteriaChecker {
    override fun shouldBeDelisted(session: ReadSession, productToken: Token<PRODUCT>): Boolean {
        return AdminDelistedProductQueries.isProductDelisted(session, productToken)
    }
}
