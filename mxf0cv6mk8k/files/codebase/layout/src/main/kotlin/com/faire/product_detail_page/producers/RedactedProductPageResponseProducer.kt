package com.faire.product_detail_page.producers

import com.faire.core.session.SessionData
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.producers.api.RunOnRequestThread
import com.faire.product_detail_page.ProductOptionPricesRedactor
import com.faire.product_detail_page.producers.qualifiers.UgcTranslationRedactedProductPageResponse
import com.faire.proto.data.ProductPageResponse
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Terminal node of [LayoutProductPageResponseProducerGraph] that redacts per-country option prices after
 * [LayoutProductPageResponseProducer] and [ProductUgcTranslationRedactorProducer] run, so sibling producers
 * such as [ProductMaxOptionPriceProducer] and `SuggestedOrdersProductViewProducer` still read the unredacted
 * `option.prices` from [ProductOptionsProducer].
 */
@Singleton
@RunOnRequestThread
internal class RedactedProductPageResponseProducer @Inject constructor() : Producer {
    @Produces
    fun produce(
        @UgcTranslationRedactedProductPageResponse response: ProductPageResponse,
        sessionData: SessionData?,
    ): ProductPageResponse {
        return ProductOptionPricesRedactor.redact(response, sessionData)
    }
}
