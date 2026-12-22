package com.faire.carts.v2

import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.producers.CartInformationProducer.CartInformation
import com.faire.carts.producers.FaireSourceCartFetcherProducerGraph
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class FaireSourceCartFetcher @Inject internal constructor(
    private val faireSourceCartFetcherProducerGraph: FaireSourceCartFetcherProducerGraph,
) {
    fun getFaireSourceCartInformation(
        retailer: CartRetailer,
        validatedGetCartRequest: ValidatedGetCartRequest,
    ): FaireSourceCartInformation {
        return faireSourceCartFetcherProducerGraph.produces(
            cartRetailer = retailer,
            validatedGetCartRequest = validatedGetCartRequest,
        )
    }
}

internal data class FaireSourceCartInformation(
    val cartInformation: CartInformation,
    val insiderMessaging: FaireSourceInsiderMessaging,
)
