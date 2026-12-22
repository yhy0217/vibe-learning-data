package com.faire.carts.producers

import com.faire.carts.v2.BrandCartCollaboratorUtils
import com.faire.carts.v2.CartRetailer
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class ShouldReturnCollaboratorsInfoProducer @Inject internal constructor(
    private val brandCartCollaboratorUtils: BrandCartCollaboratorUtils,
) : Producer {
    @Produces
    fun produces(cartRetailer: CartRetailer): Boolean {
        return brandCartCollaboratorUtils.shouldReturnCollaboratorsInfo(cartRetailer.token)
    }
}
