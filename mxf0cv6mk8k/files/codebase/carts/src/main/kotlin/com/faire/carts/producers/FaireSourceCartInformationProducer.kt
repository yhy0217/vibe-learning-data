package com.faire.carts.producers

import com.faire.carts.producers.CartInformationProducer.CartInformation
import com.faire.carts.v2.FaireSourceCartInformation
import com.faire.carts.v2.FaireSourceInsiderMessaging
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.FAIRE_SOURCE)
internal class FaireSourceCartInformationProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        cartInformation: CartInformation,
        insiderMessaging: FaireSourceInsiderMessaging,
    ): FaireSourceCartInformation {
        return FaireSourceCartInformation(
            cartInformation = cartInformation,
            insiderMessaging = insiderMessaging,
        )
    }
}
