package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Retailer
import com.faire.proto.layout.LayoutBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private val GUARANTEED_FREE_SHIPPING_THRESHOLDS_TIMEOUT: Duration = Duration.ofMillis(300)

/**
 * Fetches each returned brand's guaranteed free-shipping minimum order threshold for the retailer. A timeout or failure
 * here leaves the free-shipping offers unset.
 */
@Singleton
internal class RetailerAssistantGuaranteedFreeShippingThresholdsProducer @Inject constructor(
    private val freeShippingOffersResolver: RetailerAssistantFreeShippingOffersResolver,
) : Producer {
    override val timeout: Duration = GUARANTEED_FREE_SHIPPING_THRESHOLDS_TIMEOUT

    @Produces
    fun produces(retailer: Retailer?, returnedBrands: List<LayoutBrand>): Map<Token<BRAND>, FaireMoney?> {
        if (retailer == null || returnedBrands.isEmpty()) return mapOf()

        return freeShippingOffersResolver.guaranteedFreeShippingThresholdsByBrand(
            retailer = retailer,
            brandTokens = returnedBrands.mapToSet { it.token!!.toToken<BRAND>() },
        )
    }
}
