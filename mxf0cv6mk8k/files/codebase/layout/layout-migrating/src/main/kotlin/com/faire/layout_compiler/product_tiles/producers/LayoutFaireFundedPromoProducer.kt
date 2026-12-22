package com.faire.layout_compiler.product_tiles.producers

import com.faire.brand.promos.FaireFundedPromoService
import com.faire.brand.promos.fromBrand
import com.faire.brand.promos.fromRetailer
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.enrichment.products.ProductEnrichmentBatchSizes.FAIRE_FUNDED_PROMO_PRODUCER_BATCH_SIZE
import com.faire.enrichment.products.producers.FaireFundedPromoAndEuropeanLocalDiscount
import com.faire.producers.api.Batched
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.FaireFundedPromo.PromoType.EUROPE_LOCAL_DISCOUNT
import com.faire.proto.layout.LayoutBrand
import com.faire.proto.layout.LayoutRetailer
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Producer for Faire funded promos.
 */
@Singleton
class LayoutFaireFundedPromoProducer @Inject internal constructor(
    private val faireFundedPromoService: FaireFundedPromoService,
) : Producer {
    @Produces
    fun produces(
        @Batched(FAIRE_FUNDED_PROMO_PRODUCER_BATCH_SIZE) layoutBrands: List<LayoutBrand>,
        layoutRetailer: LayoutRetailer?,
    ): Map<Token<BRAND>, FaireFundedPromoAndEuropeanLocalDiscount> {
        if (layoutBrands.isEmpty()) return mapOf()

        val faireFundedPromoRetailer = layoutRetailer?.let {
            FaireFundedPromoService.FaireFundedPromoRetailer.fromRetailer(it)
        }
        val faireFundedBrands = layoutBrands.map { FaireFundedPromoService.FaireFundedPromoBrand.fromBrand(it) }
        val faireFundedPromos = faireFundedPromoService.getFaireFundedPromos(faireFundedBrands, faireFundedPromoRetailer)

        val europeanLocalDiscounts = faireFundedPromoService.getFaireFundedPromo(
            brands = faireFundedBrands,
            retailer = faireFundedPromoRetailer,
            type = EUROPE_LOCAL_DISCOUNT,
        )

        return faireFundedBrands.associate { brand ->
            brand.brandToken to FaireFundedPromoAndEuropeanLocalDiscount(
                faireFundedPromo = faireFundedPromos[brand.brandToken],
                europeanLocalDiscount = europeanLocalDiscounts[brand.brandToken],
            )
        }
    }
}
