package com.faire.product_detail_page.producers

import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.orders.brand_orders.CoreBrandOrderSetting
import com.faire.relationship_statistics.CoreVolumeBasedDiscountService
import com.faire.relationship_statistics.VolumeBasedDiscountTierEnum
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.PRODUCT_PAGE)
internal class VolumePricingDataProducerTest {

    private val settings = mockk<Settings>()
    private val volumeBasedDiscountService = mockk<CoreVolumeBasedDiscountService>()
    private val producer = VolumePricingDataProducer(
        settings = settings,
        volumeBasedDiscountService = volumeBasedDiscountService,
    )

    private val brandToken = "b_brand".toToken<BRAND>()
    private val retailerToken = "r_retailer".toToken<RETAILER>()
    private val retailerSessionData = mockk<RetailerSessionData>()

    @Test
    fun `produces reports no volume pricing when the session has no retailer`() {
        val sessionData = mockk<SessionData>()
        every { sessionData.retailerToken } returns null

        val result = producer.produces(sessionData = sessionData, brandToken = brandToken)

        assertThat(result.hasVolumePricing).isFalse()
    }

    @Test
    fun `produces reports no volume pricing when volume based discounts are disabled for the retailer`() {
        stubSettings(enabled = false, volumePricingDisabled = false)

        val result = producer.produces(sessionData = retailerSessionData, brandToken = brandToken)

        assertThat(result.hasVolumePricing).isFalse()
    }

    @Test
    fun `produces reports no volume pricing when volume pricing is explicitly disabled`() {
        stubSettings(enabled = true, volumePricingDisabled = true)

        val result = producer.produces(sessionData = retailerSessionData, brandToken = brandToken)

        assertThat(result.hasVolumePricing).isFalse()
    }

    @Test
    fun `produces reports no volume pricing when the retailer has no effective discount tier`() {
        stubSettings(enabled = true, volumePricingDisabled = false)
        stubTier(VolumeBasedDiscountTierEnum.NONE)

        val result = producer.produces(sessionData = retailerSessionData, brandToken = brandToken)

        assertThat(result.hasVolumePricing).isFalse()
    }

    @Test
    fun `produces reports volume pricing when the retailer has an effective discount tier`() {
        stubSettings(enabled = true, volumePricingDisabled = false)
        stubTier(VolumeBasedDiscountTierEnum.BRONZE)

        val result = producer.produces(sessionData = retailerSessionData, brandToken = brandToken)

        assertThat(result.hasVolumePricing).isTrue()
    }

    private fun stubSettings(enabled: Boolean, volumePricingDisabled: Boolean) {
        every { retailerSessionData.retailerToken } returns retailerToken
        every {
            settings.get(retailerSessionData, CoreBrandOrderSetting.ENABLE_VOLUME_BASED_DISCOUNTS_250207)
        } returns enabled
        every {
            settings.get(retailerSessionData, CoreBrandOrderSetting.VOLUME_PRICING_DISABLED_251021)
        } returns volumePricingDisabled
    }

    private fun stubTier(tier: VolumeBasedDiscountTierEnum) {
        every {
            volumeBasedDiscountService.getEffectiveVolumeBasedDiscountTier(
                retailerToken = retailerToken,
                brandToken = brandToken,
                currentOrderVolume = 0,
            )
        } returns tier
    }
}
