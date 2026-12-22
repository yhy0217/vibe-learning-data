package com.faire.product_detail_page.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.orders.brand_orders.CoreBrandOrderSetting
import com.faire.orders.brand_orders.CoreBrandOrderSetting.VOLUME_PRICING_DISABLED_251021
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.relationship_statistics.CoreVolumeBasedDiscountService
import com.faire.relationship_statistics.VolumeBasedDiscountTierEnum
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class VolumePricingDataProducer @Inject constructor(
    private val settings: Settings,
    private val volumeBasedDiscountService: CoreVolumeBasedDiscountService,
) : Producer {
    @Produces
    fun produces(
        sessionData: SessionData,
        brandToken: Token<BRAND>,
    ): VolumePricingData {
        val settingIdentifier = RetailerSessionData.fromSessionData(sessionData)
        val hasVolumePricing = settingIdentifier?.let { retailerSessionData ->
            if (!settings.get(settingIdentifier, CoreBrandOrderSetting.ENABLE_VOLUME_BASED_DISCOUNTS_250207) ||
                settings.get(settingIdentifier, VOLUME_PRICING_DISABLED_251021)
            ) {
                false
            } else {
                volumeBasedDiscountService.getEffectiveVolumeBasedDiscountTier(
                    retailerToken = retailerSessionData.retailerToken,
                    brandToken = brandToken,
                    currentOrderVolume = 0,
                ) != VolumeBasedDiscountTierEnum.NONE
            }
        }

        return VolumePricingData(hasVolumePricing = hasVolumePricing ?: false)
    }

    data class VolumePricingData(
        val hasVolumePricing: Boolean,
    )
}
