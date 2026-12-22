@file:TagProductArea(ProductArea.PRODUCTS_API)

package com.faire.product_catalogs

import com.faire.api.ApiException.Companion.badRequest
import com.faire.api.ApiException.Companion.notFound
import com.faire.brand.DbBrandReferenceById
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.faire.product.ProductQueries
import com.faire.product_catalogs.persistence.DbProductCatalog
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.ProductCatalog
import com.faire.proto.data.ProductCatalog.State.DELETED
import com.faire.proto.data.ProductCatalog.State.PUBLISHED
import com.faire.proto.data.ProductCatalog.State.UNPUBLISHED
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductCatalogManager @Inject constructor(
    private val dbProductCatalogFactory: DbProductCatalog.Factory,
) {

    fun create(
        session: WriteSession,
        productCatalog: ProductCatalog,
        dbBrand: DbBrandReferenceById,
    ): DbProductCatalog {
        val dbProductCatalog = dbProductCatalogFactory.create(session, productCatalog, dbBrand)
        return update(session, dbProductCatalog, productCatalog)
    }

    fun update(
        session: WriteSession,
        dbProductCatalog: DbProductCatalog,
        productCatalog: ProductCatalog,
    ): DbProductCatalog {
        dbProductCatalog.name = productCatalog.name ?: throw badRequest("Name is required")
        dbProductCatalog.state = if (productCatalog.published == true) PUBLISHED else UNPUBLISHED

        val productTokens = productCatalog.products.map { it.token!!.toToken<PRODUCT>() }

        if (productTokens.distinct().size != productTokens.size) {
            throw badRequest("Cannot have duplicate products in catalog")
        }
        val newProducts = ProductQueries.findByTokens(session, productTokens).sortedBy {
            productTokens.indexOf(it.token)
        }

        for (product in newProducts) {
            if (product.brandToken != dbProductCatalog.brand.token ||
                product.states.lifecycleState == LifecycleState.SOFT_DELETED
            ) {
                throw notFound(entityToken = product.token, message = "No product with token ${product.token} found")
            }
        }

        dbProductCatalog.products.clear()
        dbProductCatalog.products.addAll(newProducts)

        return session.update(dbProductCatalog)
    }

    fun delete(session: WriteSession, dbCatalog: DbProductCatalog) {
        dbCatalog.state = DELETED
        session.update(dbCatalog)
    }
}
