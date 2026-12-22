package com.faire.layout.retailer_assistant

import com.faire.core.session.CurrentUser
import com.faire.layout.retailer_assistant.RetailerAssistantFreeShippingOffersResolver.RetailerContext
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.BatchFetchRetailerAssistantProductsAndBrandsRequest
import com.faire.proto.data.Retailer
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import java.time.Duration

private val FREE_SHIPPING_RETAILER_CONTEXT_TIMEOUT: Duration = Duration.ofMillis(300)

/**
 * Reads the retailer-level free-shipping facts: international eligibility, first-order free shipping, Insider
 * membership state and the request platform. A timeout or failure here leaves the free-shipping offers unset.
 */
@Singleton
internal class RetailerAssistantFreeShippingRetailerContextProducer @Inject constructor(
    private val freeShippingOffersResolver: RetailerAssistantFreeShippingOffersResolver,
) : Producer {
    override val timeout: Duration = FREE_SHIPPING_RETAILER_CONTEXT_TIMEOUT

    @Produces
    fun produces(
        request: BatchFetchRetailerAssistantProductsAndBrandsRequest,
        @CurrentUser currency: CurrencyUnit,
        retailer: Retailer?,
    ): RetailerContext? {
        if (request.includeBrands == false) return null

        return retailer?.let { freeShippingOffersResolver.retailerContext(it, currency) }
    }
}
