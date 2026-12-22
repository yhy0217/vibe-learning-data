package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.layout.persistence.ProductsQueries
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandTokenProducer @Inject constructor(
    private val transactor: Transactor,
) : Producer {
    @Produces
    fun produces(productToken: Token<PRODUCT>): Token<BRAND> {
        return transactor.callReplicaReadOnly { session ->
            ProductsQueries.findByToken(session, productToken).brandToken
        }
    }
}
