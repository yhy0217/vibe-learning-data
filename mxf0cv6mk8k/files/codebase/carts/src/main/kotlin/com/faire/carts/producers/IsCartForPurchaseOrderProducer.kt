package com.faire.carts.producers

import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.v2.PurchaseOrderCartChecker
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class IsCartForPurchaseOrderProducer @Inject internal constructor(
    private val purchaseOrderCartChecker: PurchaseOrderCartChecker,
) : Producer {
    @Produces
    fun produces(validatedGetCartRequest: ValidatedGetCartRequest): Boolean {
        return purchaseOrderCartChecker.isCartForPurchaseOrder(validatedGetCartRequest.cartToken)
    }
}
