package com.faire.carts.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.localization.StringTranslator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.badges.PromoLabel
import com.faire.proto.carts.BrandCart
import com.faire.proto.data.FaireIcon
import com.faire.relationship_statistics.CoreVolumeBasedDiscountService
import com.faire.relationship_statistics.CoreVolumeBasedDiscountService.BrandVolumeDiscountInfo
import com.faire.relationship_statistics.VolumeBasedDiscountTierEnum
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CheckoutSummaryBrandCartsProducer @Inject constructor(
    private val stringTranslator: StringTranslator,
    private val volumeBasedDiscountService: CoreVolumeBasedDiscountService,
) : Producer {
    @Produces
    fun produce(
        brandCarts: List<BrandCart>,
        brandVolumeDiscountInfoByBrandToken: Map<Token<BRAND>, BrandVolumeDiscountInfo?>,
    ): List<BrandCart> {
        return brandCarts.map { brandCart ->
            val brandToken = brandCart.brandToken!!.toToken<BRAND>()
            val volumeDiscountInfo = brandVolumeDiscountInfoByBrandToken[brandToken]
            val tier = if (volumeDiscountInfo != null) {
                volumeBasedDiscountService.getEffectiveVolumeBasedDiscountTier(
                    brandVolumeDiscountInfo = volumeDiscountInfo,
                    currentOrderVolume = 0L,
                )
            } else {
                VolumeBasedDiscountTierEnum.NONE
            }
            brandCart.newBuilder()
                .promoLabel(buildPromoLabel(tier))
                .build()
        }
    }

    private fun buildPromoLabel(tier: VolumeBasedDiscountTierEnum): PromoLabel? {
        if (tier == VolumeBasedDiscountTierEnum.NONE) return null
        return PromoLabel(
            text = stringTranslator.get("volume_pricing.search_suggestion.pricing", tier.discountPct()),
            icon = FaireIcon(type = FaireIcon.Type.VOLUME_BASED_DISCOUNT),
        )
    }
}
