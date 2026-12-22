package com.faire.catalogs.test.product

import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.catalogs.test.ReplicationBasedProductBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.core.cache.WireAdapter
import com.faire.persistence.Transactor
import com.faire.proto.data.Product
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CatalogsConstructedProductLoader @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
    private val productFetcher: CatalogProductFetcher,
) : ReplicationBasedProductBuilder.ConstructedProductLoader {
    override fun loadProduct(productToken: Token<PRODUCT>): Product {
        return transactor.callPrimaryReadOnly { session ->
            wireAdapter.toWire(productFetcher.findByToken(session, productToken))
        }
    }
}
