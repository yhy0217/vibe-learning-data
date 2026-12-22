package com.faire.shop_integration.faire.shipments

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SHIPPING_ZONE
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.currency.CurrencyUnit.USD
import com.faire.proto.data.BrandShippingZone.ShippingRateCard
import com.faire.proto.data.BrandShippingZone.ShippingRateCard.ShippingRateTier
import com.faire.proto.data.BrandShippingZone.ShippingRateCard.WeightCondition
import com.faire.proto.measurements.MassUnit.POUNDS
import com.faire.shipments.BrandShippingZoneEvent
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class BrandShippingZoneEventConsumerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    private lateinit var brandToken: Token<BRAND>

    @BeforeEach
    fun setup() {
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().completeIntegrationOnboarding().buildBrandTester()
        brandToken = brandsPosTester.brandToken
    }

    @Test
    fun `event consumer successfully replicates brand shipping zone creation`() {
        val zoneToken = Token.generate<BRAND_SHIPPING_ZONE>()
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
        val event = BrandShippingZoneEvent(
            version = 1L,
            token = zoneToken,
            brandToken = brandToken,
            name = "Test Zone",
            shippingRateCard = shippingRateCard,
            shippingRegions = listOf(),
            freeShippingThresholdCurrency = CurrencyUnit.USD,
            freeShippingThresholdMinor = 100_00L,
        )
        eventBus.simulatePublish(event)

        transactor.callPrimaryReadOnly { session ->
            val dbZone = session.createYawnCriteria(DbFaireBrandShippingZoneTable) { zones ->
                addEq(zones.token, zoneToken)
            }.uniqueResult()!!
            assertThat(dbZone.brandToken).isEqualTo(brandToken)
            assertThat(dbZone.shippingRateCard).isEqualTo(shippingRateCard)
            assertThat(dbZone.sourceVersion).isEqualTo(1L)
            assertThat(dbZone.deletedAt).isNull()
        }
    }

    @Test
    fun `event consumer successfully replicates brand shipping zone update`() {
        val zoneToken = Token.generate<BRAND_SHIPPING_ZONE>()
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
        val createEvent = BrandShippingZoneEvent(
            version = 1L,
            token = zoneToken,
            brandToken = brandToken,
            name = "Original",
            shippingRateCard = shippingRateCard,
            shippingRegions = listOf(),
            freeShippingThresholdCurrency = CurrencyUnit.USD,
            freeShippingThresholdMinor = 100_00L,
        )
        eventBus.simulatePublish(createEvent)

        val updatedRateCard = shippingRateCard.copy(
            shippingRateTiers = listOf(
                ShippingRateTier(
                    pricingInfo = ShippingRateCard.PricingInfo(
                        pricingType = ShippingRateCard.RateTierPricingType.FLAT_RATE_TIER,
                        flatRatePricing = moneyOf(75_00L, USD),
                    ),
                    weightCondition = WeightCondition(minValue = 0f, massUnit = POUNDS),
                ),
            ),
        )
        val updateEvent = createEvent.copy(
            version = 2L,
            shippingRateCard = updatedRateCard,
        )
        eventBus.simulatePublish(updateEvent)

        transactor.callPrimaryReadOnly { session ->
            val dbZone = session.createYawnCriteria(DbFaireBrandShippingZoneTable) { zones ->
                addEq(zones.token, zoneToken)
            }.uniqueResult()!!
            assertThat(dbZone.shippingRateCard).isEqualTo(updatedRateCard)
            assertThat(dbZone.sourceVersion).isEqualTo(2L)
        }
    }
}
