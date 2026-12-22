package com.faire.layout.retailer_assistant

import com.faire.brand.promos.FaireFundedPromo
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.Retailer
import com.faire.proto.layout.LayoutBrand
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private val FAIRE_FUNDED_PROMOS_TIMEOUT: Duration = Duration.ofMillis(300)

/**
 * Fetches the session's Faire-funded promo for each returned brand. A timeout or failure here leaves the free-shipping
 * offers unset.
 */
@Singleton
internal class RetailerAssistantFaireFundedPromosProducer @Inject constructor(
    private val freeShippingOffersResolver: RetailerAssistantFreeShippingOffersResolver,
) : Producer {
    override val timeout: Duration = FAIRE_FUNDED_PROMOS_TIMEOUT

    @Produces
    fun produces(retailer: Retailer?, returnedBrands: List<LayoutBrand>): Map<Token<BRAND>, FaireFundedPromo> {
        if (retailer == null || returnedBrands.isEmpty()) return mapOf()

        return freeShippingOffersResolver.faireFundedPromosByBrand(
            retailer = retailer,
            brandTokens = returnedBrands.mapToSet { it.token!!.toToken<BRAND>() },
        )
    }
}
