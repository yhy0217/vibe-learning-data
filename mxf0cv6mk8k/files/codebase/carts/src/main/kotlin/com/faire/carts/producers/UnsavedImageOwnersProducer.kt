package com.faire.carts.producers

import com.faire.carts.validators.ImageCustomizationOwnershipResolver
import com.faire.common.Token
import com.faire.common.TokenType.CART
import com.faire.common.TokenType.IMAGE
import com.faire.common.TokenType.USER
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ItemCustomization
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal data class UnsavedImageOwners(
    val ownerByImageToken: Map<Token<IMAGE>, Token<USER>>,
)

@Singleton
internal class UnsavedImageOwnersProducer @Inject internal constructor(
    private val imageCustomizationOwnershipResolver: ImageCustomizationOwnershipResolver,
) : Producer {
    @Produces
    fun produces(
        cartToken: Token<CART>,
        customizations: List<ItemCustomization>,
    ): UnsavedImageOwners = UnsavedImageOwners(
        ownerByImageToken = imageCustomizationOwnershipResolver.prefetchUnsavedImageOwners(
            cartToken = cartToken,
            customizations = customizations,
        ),
    )
}
