package com.faire.catalogs.products

import com.faire.catalogs.persistence.entities.DbCatalogProductCreationSourceTable
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionCreationSourceTable
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductCreationSource
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.PRODUCTS_API)
internal class CatalogProductCreationSourceTestUtils @Inject constructor(
    private val transactor: Transactor,
) {

    fun countForProduct(productToken: String): Long {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbCatalogProductCreationSourceTable) { sources ->
                addEq(sources.productToken, productToken.toToken<PRODUCT>())
            }.rowCount()
        }
    }

    fun findForProduct(productToken: String): ProductCreationSource? {
        return transactor.callPrimaryReadOnly { session ->
            val dbSource = session.createYawnCriteria(DbCatalogProductCreationSourceTable) { sources ->
                addEq(sources.productToken, productToken.toToken<PRODUCT>())
                orderAsc(sources.id)
            }.uniqueResult()
            dbSource?.toProto()
        }
    }

    fun findForProductOption(productOptionToken: String): ProductCreationSource? {
        return transactor.callPrimaryReadOnly { session ->
            val dbSource = session.createYawnCriteria(DbCatalogProductOptionCreationSourceTable) { sources ->
                addEq(sources.productOptionToken, productOptionToken.toToken<PRODUCT_OPTION>())
            }.uniqueResult()
            dbSource?.toProto()
        }
    }
}
