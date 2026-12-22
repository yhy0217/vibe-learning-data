package com.faire.catalogs.test.brands

import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.persistence.createYawnCriteria
import com.faire.proto.data.Product

/**
 * Every product including potentially deleted ones with invalid structure - can throw exceptions!
 */
val BrandUserTester.allProducts: List<Product>
    get() {
        return transactor.callPrimaryReadOnly { session ->
            val dbProducts = session.createYawnCriteria(DbCatalogProductTable) { product ->
                addEq(product.brandToken, getBrandToken())
            }.list()

            val products = wireAdapter.toWire(dbProducts).associateBy { it.token }
            dbProducts.map { dbProduct ->
                products.getValue(dbProduct.token.id)
                    .copy(options = wireAdapter.toWire(dbProduct.optionsIncludingDeleted))
            }
        }
    }
