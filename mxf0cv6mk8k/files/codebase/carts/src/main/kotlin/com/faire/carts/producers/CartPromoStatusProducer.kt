package com.faire.carts.producers

import com.faire.brand.promos.BrandCartPromoEligibilityResolver
import com.faire.brand.promos.CartPromoStatus
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.BrandPromoCollection
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.CART)
internal class CartPromoStatusProducer @Inject constructor(
    private val clock: Clock,
    private val promoEligibilityResolver: BrandCartPromoEligibilityResolver,
) : Producer {
    @Produces
    fun produces(
        brandTokens: Set<Token<BRAND>>,
        brandPromoCollectionsByBrandToken: Map<Token<BRAND>, List<BrandPromoCollection>>,
        cartRetailer: CartRetailer,
    ): Map<Token<BRAND>, CartPromoStatus> {
        val now = clock.currentDateTime()
        return buildMap {
            for (brandToken in brandTokens) {
                promoEligibilityResolver.resolvePromoStatus(
                    catalogPromos = brandPromoCollectionsByBrandToken[brandToken].orEmpty(),
                    retailerToken = cartRetailer.token,
                    now = now,
                )?.let { status ->
                    put(brandToken, status)
                }
            }
        }
    }

    companion object {
        const val ENDING_SOON_MAX_DAYS = BrandCartPromoEligibilityResolver.ENDING_SOON_MAX_DAYS
        const val NEW_MAX_DAYS = BrandCartPromoEligibilityResolver.NEW_MAX_DAYS
    }
}
