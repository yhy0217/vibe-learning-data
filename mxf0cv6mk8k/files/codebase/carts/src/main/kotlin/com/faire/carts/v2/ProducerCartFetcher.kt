package com.faire.carts.v2

import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.producers.CartFetcherProducerGraph
import com.faire.carts.producers.CartInformationProducer.CartInformation
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ProducerCartFetcher @Inject internal constructor(
    private val cartFetcherProducerGraph: CartFetcherProducerGraph,
) : CartFetcher {
    override fun getCartInformation(
        retailer: CartRetailer,
        validatedGetCartRequest: ValidatedGetCartRequest,
        includeEmptyBrandCarts: Boolean,
    ): CartInformation {
        return cartFetcherProducerGraph.produces(
            cartRetailer = retailer,
            validatedGetCartRequest = validatedGetCartRequest,
            includeEmptyBrandCarts = includeEmptyBrandCarts,
        )
    }
}
