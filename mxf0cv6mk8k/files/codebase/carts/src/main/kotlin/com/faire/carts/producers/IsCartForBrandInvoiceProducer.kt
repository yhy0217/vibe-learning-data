package com.faire.carts.producers

import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.v2.BrandInvoiceCartChecker
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class IsCartForBrandInvoiceProducer @Inject internal constructor(
    private val brandInvoiceCartChecker: BrandInvoiceCartChecker,
) : Producer {
    @Produces
    fun produces(validatedGetCartRequest: ValidatedGetCartRequest): Boolean {
        return brandInvoiceCartChecker.isCartForBrandInvoice(validatedGetCartRequest.cartToken)
    }
}
