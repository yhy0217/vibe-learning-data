package com.faire.carts.v2.cart_summary

import com.faire.address.Country
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ProtoOrderResult
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.DUTIES)
@Singleton
class CartSummaryRpcDestinationCountryProducer @Inject internal constructor() : Producer {
    @Produces
    fun produce(orderResult: ProtoOrderResult): Country? = orderResult.destinationCountry?.let { Country.fromIsoCode(it) }
}
