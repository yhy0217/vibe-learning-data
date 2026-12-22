package com.faire.carts.producers

import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.producers.BrandCartsProducer.ShouldIncludeEmptyBrandCarts
import com.faire.carts.v2.CartRetailer
import com.faire.carts.v2.FaireSourceCartInformation
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.Produces

@TagProductArea(ProductArea.FAIRE_SOURCE)
@ProducerGraph
@CartFetcherExecutor
@Dependency(CartFetcherProducerGraph::class)
@Dependency(FaireSourceCartInformationProducer::class)
@Dependency(FaireSourceInsiderInformationMessageProducer::class)
internal interface FaireSourceCartFetcherProducerGraph : Producer {
    @Produces
    fun produces(
        cartRetailer: CartRetailer,
        validatedGetCartRequest: ValidatedGetCartRequest,
        @ShouldIncludeEmptyBrandCarts includeEmptyBrandCarts: Boolean = false,
    ): FaireSourceCartInformation
}
