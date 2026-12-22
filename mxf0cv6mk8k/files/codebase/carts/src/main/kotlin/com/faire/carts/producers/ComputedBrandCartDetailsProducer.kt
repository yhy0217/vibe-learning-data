package com.faire.carts.producers

import com.faire.brand.promos.BrandCartPromoEligibilityResolver
import com.faire.carts.BrandCartDetails
import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.v2.CartRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_CART
import com.faire.common.TokenType.RETAILER
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.time.Clock
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.carts.BrandCart
import com.faire.proto.data.BrandPromoCollection
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime

@Singleton
internal class ComputedBrandCartDetailsProducer @Inject constructor(
    private val clock: Clock,
    private val promoEligibilityResolver: BrandCartPromoEligibilityResolver,
) : Producer {
    @Produces
    fun produces(
        validatedGetCartRequest: ValidatedGetCartRequest,
        cartRetailer: CartRetailer,
        brandCarts: List<BrandCart>,
        brandCatalogPromoCollectionsByBrandToken: Map<Token<BRAND>, List<BrandPromoCollection>>,
    ): Map<Token<BRAND_CART>, BrandCartDetails> {
        val now = clock.currentDateTime()

        return brandCarts.associate { brandCart ->
            val brandToken = brandCart.brandToken!!.toToken<BRAND>()
            val brandCartToken = brandCart.token!!.toToken<BRAND_CART>()
            val catalogPromos = brandCatalogPromoCollectionsByBrandToken[brandToken].orEmpty()

            val hasItemLevelSale = brandCart.items.any { cartItem ->
                cartItem.totalPromoPrice?.discountAmount?.amountCents?.let { it > 0 } ?: false
            }
            val startedCatalogPromos = catalogPromos.filter { promoEligibilityResolver.isStarted(it, now) }
            val hasBrandPromo = startedCatalogPromos.isNotEmpty()
            val promoMetadata = computePromoMetadata(
                catalogPromos = startedCatalogPromos,
                retailerToken = cartRetailer.token,
                now = now,
            )

            val computedBrandCartDetails = BrandCartDetails(
                brandCartToken = brandCartToken,
                cartToken = validatedGetCartRequest.cartToken,
                brandToken = brandToken,
                containsSale = hasItemLevelSale || hasBrandPromo,
                hasActiveTieredPromo = promoMetadata.hasActiveTieredPromo,
                hasOpenEndedPromo = promoMetadata.hasOpenEndedPromo,
                earliestPromoEndAt = promoMetadata.earliestPromoEndAt?.withMillisOfSecond(0),
                latestPromoEndAt = promoMetadata.latestPromoEndAt?.withMillisOfSecond(0),
                latestPromoStartAt = promoMetadata.latestPromoStartAt?.withMillisOfSecond(0),
                lastComputedAt = now,
            )
            brandCartToken to computedBrandCartDetails
        }
    }

    private fun computePromoMetadata(
        catalogPromos: List<BrandPromoCollection>,
        retailerToken: Token<RETAILER>,
        now: DateTime,
    ): PromoMetadata {
        val activeScopedTieredPromos = promoEligibilityResolver.resolveActiveScopedTieredPromos(
            catalogPromos = catalogPromos,
            retailerToken = retailerToken,
            now = now,
        )

        var hasOpenEndedPromo = false
        var earliestPromoEndAt: DateTime? = null
        var latestPromoEndAt: DateTime? = null
        var latestPromoStartAt: DateTime? = null

        for (activePromo in activeScopedTieredPromos) {
            val endAt = activePromo.endAt
            if (endAt == null) {
                hasOpenEndedPromo = true
            } else {
                if (earliestPromoEndAt == null || endAt.isBefore(earliestPromoEndAt)) {
                    earliestPromoEndAt = endAt
                }
                if (latestPromoEndAt == null || endAt.isAfter(latestPromoEndAt)) {
                    latestPromoEndAt = endAt
                }
            }
            val startAt = activePromo.promo.startAt?.toDateTime()
            if (startAt != null && (latestPromoStartAt == null || startAt.isAfter(latestPromoStartAt))) {
                latestPromoStartAt = startAt
            }
        }

        return PromoMetadata(
            hasActiveTieredPromo = activeScopedTieredPromos.isNotEmpty(),
            hasOpenEndedPromo = hasOpenEndedPromo,
            earliestPromoEndAt = earliestPromoEndAt,
            latestPromoEndAt = latestPromoEndAt,
            latestPromoStartAt = latestPromoStartAt,
        )
    }

    private data class PromoMetadata(
        val hasActiveTieredPromo: Boolean,
        val hasOpenEndedPromo: Boolean,
        val earliestPromoEndAt: DateTime?,
        val latestPromoEndAt: DateTime?,
        val latestPromoStartAt: DateTime?,
    )
}
