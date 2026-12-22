package com.faire.carts.producers

import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams.FetchAfterCartUpdateParams
import com.faire.carts.v2.BrandCartShipmentKey
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class EditedShipmentKeysProducer @Inject constructor() : Producer {
    @Produces
    fun produces(validatedGetCartRequest: ValidatedGetCartRequest): Map<Token<BRAND>, Set<BrandCartShipmentKey>> {
        val params = validatedGetCartRequest.retrievalParams as? FetchAfterCartUpdateParams ?: return mapOf()
        return params.editedShipmentKeysByBrand
    }
}
