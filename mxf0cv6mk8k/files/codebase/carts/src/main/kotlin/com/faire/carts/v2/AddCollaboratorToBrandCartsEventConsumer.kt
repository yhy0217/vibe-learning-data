package com.faire.carts.v2

import com.faire.carts.AddCollaboratorToBrandCartsEvent
import com.faire.core.event.SingleEventConsumer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART_COLLABORATION)
internal class AddCollaboratorToBrandCartsEventConsumer @Inject internal constructor(
    private val brandCartCollaborationService: BrandCartCollaborationService,
) : SingleEventConsumer<AddCollaboratorToBrandCartsEvent> {
    override fun consume(event: AddCollaboratorToBrandCartsEvent) {
        for (brandCartToken in event.brandCartTokens) {
            brandCartCollaborationService.addBrandCartCollaborator(
                userToken = event.userToken,
                brandCartToken = brandCartToken,
            )
        }
    }
}
