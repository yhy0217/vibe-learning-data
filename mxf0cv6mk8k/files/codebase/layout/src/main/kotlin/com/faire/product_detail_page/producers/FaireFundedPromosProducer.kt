package com.faire.product_detail_page.producers

import com.faire.brand.promos.FaireFundedPromo
import com.faire.brand.promos.FaireFundedPromoService
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.FaireFundedPromo.PromoType
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class FaireFundedPromosProducer @Inject constructor(
    private val faireFundedPromoService: FaireFundedPromoService,
) : Producer {
    @Produces
    fun produces(brandToken: Token<BRAND>): Result {
        val faireFundedPromos = faireFundedPromoService.getFaireFundedPromosForCurrentSession(setOf(brandToken))

        val europeanLocalDiscountPromos = faireFundedPromoService.getFaireFundedPromoForCurrentSession(
            brandTokens = setOf(brandToken),
            type = PromoType.EUROPE_LOCAL_DISCOUNT,
        )

        return Result(faireFundedPromos, europeanLocalDiscountPromos)
    }

    data class Result(
        val faireFundedPromos: Map<Token<BRAND>, FaireFundedPromo>,
        val europeanLocalDiscountPromos: Map<Token<BRAND>, FaireFundedPromo>,
    )
}
