package com.faire.carts.producers

import com.faire.carts.UpdateCartResultAndLoggingData
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.Produces
import org.joda.money.CurrencyUnit

@TagProductArea(ProductArea.CART)
@ProducerGraph
@CartUpdateExecutor
@Dependency(CartUpdatePreloadGraph::class)
@Dependency(CartUpdateWriteProducer::class)
internal interface CartUpdateWriteGraph : Producer {
    @Produces
    fun produces(
        request: CartUpdateRequest,
        currencyUnit: CurrencyUnit,
    ): UpdateCartResultAndLoggingData
}
