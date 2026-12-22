package com.faire.carts.v2

import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.producers.CartInformationProducer.CartInformation

internal interface CartFetcher {
    fun getCartInformation(
        retailer: CartRetailer,
        validatedGetCartRequest: ValidatedGetCartRequest,
        includeEmptyBrandCarts: Boolean,
    ): CartInformation
}
