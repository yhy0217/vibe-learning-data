// WARN: backend-product-owners guarded. Reading existing product data to serve
// retailer traffic is allowed here; new product-domain writes, modeling, or entities
// belong in `catalogs` unless purely retailer-only. If added here, explain in the PR
// why it belongs in backend rather than catalogs.

package com.faire.product

import com.faire.catalogs.test.ReplicationBasedProductBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BackendConstructedProductLoader @Inject internal constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
) : ReplicationBasedProductBuilder.ConstructedProductLoader {
    override fun loadProduct(productToken: Token<PRODUCT>): Product {
        return transactor.callPrimaryReadOnly { session ->
            wireAdapter.toWire(ProductQueries.findByToken(session, productToken))
        }
    }
}
