package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.layout.persistence.BrandProductCountQueries
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandPublishedProductCountProducer @Inject constructor(
    private val transactor: Transactor,
) : Producer {
    @Produces
    fun produces(brandToken: Token<BRAND>): Long? {
        return transactor.callReplicaReadOnly { session ->
            BrandProductCountQueries.getPublishedProductsCount(session, brandToken)?.totalCount
        }
    }
}
