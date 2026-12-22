package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.layout.persistence.BrandSizeChartQueries
import com.faire.persistence.Transactor
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Image
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class BrandSizeChartProducer @Inject constructor(
    private val transactor: Transactor,
) : Producer {
    @Produces
    fun produces(brandToken: Token<BRAND>): Image? {
        return transactor.callReplicaReadOnly { session ->
            BrandSizeChartQueries.getUrlForBrand(session, brandToken)?.let { Image(url = it) }
        }
    }
}
