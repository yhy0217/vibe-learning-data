package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.product_detail_page.ProductPageStateQueries
import com.faire.proto.data.ProductLeadTimeConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProductLeadTimeOverrideProducer @Inject constructor(
    private val transactor: Transactor,
) : Producer {
    @Produces
    fun produces(
        productToken: Token<PRODUCT>,
    ): ProductLeadTimeConfig? {
        return transactor.callReplicaReadOnly { session ->
            ProductPageStateQueries.findLeadTimeOverrides(session, setOf(productToken))[productToken]
        }
    }
}
