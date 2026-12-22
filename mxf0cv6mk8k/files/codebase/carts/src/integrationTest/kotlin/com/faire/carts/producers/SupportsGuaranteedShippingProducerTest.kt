package com.faire.carts.producers

import com.faire.address.Country.USA
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.proto.currency.CurrencyUnit.USD
import com.faire.proto.data.BrandShippingZone.GeographyShippingZone.ShippingRegion
import com.faire.proto.data.BrandShippingZone.ShippingRateCard
import com.faire.proto.data.BrandShippingZone.ShippingRateCard.ShippingRateTier
import com.faire.proto.data.BrandShippingZone.ShippingRateCard.WeightCondition
import com.faire.proto.data.StateOrProvince.USA_CA
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.measurements.MassUnit.POUNDS
import com.faire.test.asserts.containsExactly
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class SupportsGuaranteedShippingProducerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var supportsGuaranteedShippingProducer: SupportsGuaranteedShippingProducer

    @Test
    fun `producer returns true for brands with shipping zones`() {
        val brand1 = testSetupHelper.createBrand()
        val brand2 = testSetupHelper.createBrand()
        val brand3 = testSetupHelper.createBrand()

        // Create shipping regions (required for shipping zones)
        testSetupHelper.createShippingRegion(
            country = USA,
            stateOrProvince = USA_CA,
        )

        val shippingRateCard = ShippingRateCard(
            cardPricingType = ShippingRateCard.CardPricingType.FLAT_RATE_RULES,
            shippingRateTiers = listOf(
                ShippingRateTier(
                    pricingInfo = ShippingRateCard.PricingInfo(
                        pricingType = ShippingRateCard.RateTierPricingType.FLAT_RATE_TIER,
                        flatRatePricing = moneyOf(50_00L, USD),
                    ),
                    weightCondition = WeightCondition(minValue = 0f, massUnit = POUNDS),
                ),
            ),
        )

        // Create shipping zones for brand1 and brand2, but not brand3
        testSetupHelper.createBrandShippingZone(
            brandToken = brand1.token,
            shippingRateCard = shippingRateCard,
            shippingRegions = listOf(
                ShippingRegion(ISO3166Alpha3.USA, USA_CA),
            ),
            freeShippingThreshold = moneyOf(100_00L, USD),
        )

        testSetupHelper.createBrandShippingZone(
            brandToken = brand2.token,
            shippingRateCard = shippingRateCard,
            shippingRegions = listOf(
                ShippingRegion(ISO3166Alpha3.USA, USA_CA),
            ),
            freeShippingThreshold = moneyOf(150_00L, USD),
        )

        val brandTokens = setOf(brand1.token, brand2.token, brand3.token)
        val result = supportsGuaranteedShippingProducer.produces(brandTokens)

        assertThat(result).containsExactly(
            brand1.token to true,
            brand2.token to true,
            brand3.token to false,
        )
    }

    @Test
    fun `producer returns empty map for empty input`() {
        assertThat(supportsGuaranteedShippingProducer.produces(setOf())).isEmpty()
    }
}
