package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.WireAdapter
import com.faire.layout.persistence.BrandQueries
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.layout.LayoutBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandProducer @Inject constructor(
    private val transactor: Transactor,
    private val wireAdapter: WireAdapter,
) : Producer {
    @Produces
    fun produces(brandToken: Token<BRAND>): LayoutBrand {
        return transactor.callReplicaReadOnly { session ->
            wireAdapter.toWire(BrandQueries.findByToken(session, brandToken))
        }
    }
}
