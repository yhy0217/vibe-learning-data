package com.faire.carts.v2

import com.faire.carts.BrandCartV2Fixture
import com.faire.carts.CartsLocalizationModule
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.FakeCaffeineProviderModule
import com.faire.core.env.FakeEnvModule
import com.faire.core.event.NoopEventPublisherModule
import com.faire.core.executors.FaireExecutorsModule
import com.faire.core.localization.ActionScopedLocaleKeyModule
import com.faire.core.localization.StringTranslatorModule
import com.faire.core.localization.TestActionScopedCurrencyLocaleKeyModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.money.moneyOf
import com.faire.core.protos.ShippingWindow
import com.faire.core.time.TestClockModule
import com.faire.deadline.ActionScopedDeadlineModule
import com.faire.metrics.NoOpMetricsModule
import com.faire.persistence.FakeMysqlModule
import com.faire.proto.carts.ShipmentGroup
import com.faire.proto.data.GuaranteedShippingExplanation
import com.faire.settings.DefaultSettingsModule
import com.faire.shipments.cost.BrandAndShippingWindow
import com.faire.shipments.cost_prediction.BrandLowestTierFreeShippingPromoFetcher
import com.faire.shipments.cost_prediction.GmvUntilThresholdResult
import com.faire.tracer.TestTracerModule
import com.faire.vendor.amazon.dynamodb.FakeAmazonDynamoDbModule
import io.mockk.every
import io.mockk.mockk
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.joda.time.DateTimeZone.UTC
import org.junit.jupiter.api.Test

@MiskTest(startService = false)
@TagProductArea(ProductArea.CART)
internal class FreeShippingThresholdInformationMessageGeneratorTest {
    @MiskTestModule
    private val module = object : KAbstractModule() {
        override fun configure() {
            install(CartsLocalizationModule)
            install(FakeAmazonDynamoDbModule())
            install(DefaultSettingsModule())
            install(FakeEnvModule)
            install(ActionScopedLocaleKeyModule())
            install(StringTranslatorModule)
            install(FakeCaffeineProviderModule())
            install(FaireExecutorsModule())
            install(NoOpMetricsModule)
            install(FakeMysqlModule)
            install(TestTracerModule)
            install(ActionScopedDeadlineModule)
            install(NoopEventPublisherModule)
            install(TestClockModule())
            install(TestActionScopedCurrencyLocaleKeyModule())

            bind<BrandLowestTierFreeShippingPromoFetcher>().toInstance(
                mockk { every { hasLowerBrandPromoFreeShippingThanFreeShippingThreshold(any(), any()) } returns false },
            )
        }
    }

    @Inject
    private lateinit var generator: FreeShippingThresholdInformationMessageGenerator

    private val brandToken = Token.generate<BRAND>()
    private val preorderWindow = ShippingWindow(DateTime(2026, 12, 1, 0, 0, UTC), 14)

    @Test
    fun `per-shipment minimums show the free shipping message only on shipments above minimum`() {
        val shipmentGroups = applyMessages(
            brandAmountBelowMinimum = -25_00L,
            shipmentGroup(amountBelowMinimum = -25_00L, window = null),
            shipmentGroup(amountBelowMinimum = 50_00L, window = preorderWindow),
        )

        assertThat(shipmentGroups.map { it.freeShippingThresholdInformationMessage?.text })
            .containsExactly("$10 away from free shipping", null)
    }

    @Test
    fun `per-shipment minimums show the free shipping message on every shipment when all are above minimum`() {
        val shipmentGroups = applyMessages(
            brandAmountBelowMinimum = -25_00L,
            shipmentGroup(amountBelowMinimum = -25_00L, window = null),
            shipmentGroup(amountBelowMinimum = -5_00L, window = preorderWindow),
        )

        assertThat(shipmentGroups.map { it.freeShippingThresholdInformationMessage?.text })
            .containsExactly("$10 away from free shipping", "$10 away from free shipping")
    }

    @Test
    fun `a shipment above minimum shows the free shipping message while the brand cart is below minimum`() {
        val shipmentGroups = applyMessages(
            brandAmountBelowMinimum = 10_00L,
            shipmentGroup(amountBelowMinimum = -5_00L, window = preorderWindow),
        )

        assertThat(shipmentGroups.single().freeShippingThresholdInformationMessage?.text)
            .isEqualTo("$10 away from free shipping")
    }

    @Test
    fun `shipments without per-shipment minimums follow the brand cart minimum`() {
        val shipmentGroups = applyMessages(
            brandAmountBelowMinimum = 10_00L,
            shipmentGroup(amountBelowMinimum = null, window = preorderWindow),
        )

        assertThat(shipmentGroups.single().freeShippingThresholdInformationMessage).isNull()
    }

    @Test
    fun `brand-level free shipping message follows the featured shipment`() {
        val featuredWindow = ShippingWindow(DateTime(2026, 12, 1, 0, 0, UTC), 14)
        val otherWindow = ShippingWindow(DateTime(2026, 12, 15, 0, 0, UTC), 14)
        val featuredShipment = shipmentGroup(
            amountBelowMinimum = -25_00L,
            window = featuredWindow,
            identifier = "featured",
        )
        val otherShipment = shipmentGroup(
            amountBelowMinimum = -5_00L,
            window = otherWindow,
            identifier = "other",
        )
        val brandCartV2 = BrandCartV2Fixture.create(
            brandToken = brandToken,
            amountBelowMinimum = moneyOf(-25_00L, USD),
        ).copy(
            featuredShipmentGroupIdentifier = "featured",
            shipmentGroups = listOf(otherShipment, featuredShipment),
        )

        val result = generator.applyCartInformationMessage(
            brandCartV2 = brandCartV2,
            brandPromoCollections = listOf(),
            faireFundedPromo = null,
            applicableBenefitsByBrand = mapOf(),
            freeShippingThresholdByShippingWindow = mapOf(
                BrandAndShippingWindow(brandToken, featuredWindow) to
                    GmvUntilThresholdResult(
                        gmvUntilThreshold = moneyOf(25_00L, USD),
                        isAboveFreeShippingThreshold = false,
                    ),
                BrandAndShippingWindow(brandToken, otherWindow) to
                    GmvUntilThresholdResult(
                        gmvUntilThreshold = moneyOf(5_00L, USD),
                        isAboveFreeShippingThreshold = false,
                    ),
            ),
            gmvUntilFreeShippingThreshold = null,
            useCombinedShipmentWindows = true,
        )

        assertThat(result.freeShippingThresholdInformationMessage?.text)
            .isEqualTo("$25 away from free shipping")
        assertThat(result.shipmentGroups.map { it.freeShippingThresholdInformationMessage?.text })
            .containsExactly("$5 away from free shipping", "$25 away from free shipping")
    }

    @Test
    fun `brand-level free shipping message keeps the brand explainer when the toggle is off`() {
        val featuredWindow = ShippingWindow(DateTime(2026, 12, 1, 0, 0, UTC), 14)
        val featuredShipment = shipmentGroup(
            amountBelowMinimum = -25_00L,
            window = featuredWindow,
            identifier = "featured",
        )
        val brandCartV2 = BrandCartV2Fixture.create(
            brandToken = brandToken,
            amountBelowMinimum = moneyOf(-25_00L, USD),
        ).copy(
            featuredShipmentGroupIdentifier = "featured",
            shipmentGroups = listOf(featuredShipment),
        )

        val result = generator.applyCartInformationMessage(
            brandCartV2 = brandCartV2,
            brandPromoCollections = listOf(),
            faireFundedPromo = null,
            applicableBenefitsByBrand = mapOf(),
            freeShippingThresholdByShippingWindow = mapOf(
                BrandAndShippingWindow(brandToken, featuredWindow) to
                    GmvUntilThresholdResult(
                        gmvUntilThreshold = moneyOf(25_00L, USD),
                        isAboveFreeShippingThreshold = false,
                    ),
            ),
            gmvUntilFreeShippingThreshold = GuaranteedShippingExplanation.GMVUntilFreeShippingExplanation(
                gmvUntilFreeShippingThreshold = moneyOf(15_00L, USD),
                freeShippingThresholdMinAmount = moneyOf(100_00L, USD),
            ),
            useCombinedShipmentWindows = false,
        )

        assertThat(result.freeShippingThresholdInformationMessage?.text)
            .isEqualTo("$15 away from free shipping")
    }

    @Test
    fun `brand-level free shipping message is unset when the featured shipment is below minimum`() {
        val featuredWindow = ShippingWindow(DateTime(2026, 12, 1, 0, 0, UTC), 14)
        val brandCartV2 = BrandCartV2Fixture.create(
            brandToken = brandToken,
            amountBelowMinimum = moneyOf(10_00L, USD),
        ).copy(
            featuredShipmentGroupIdentifier = "featured",
            shipmentGroups = listOf(
                shipmentGroup(
                    amountBelowMinimum = 10_00L,
                    window = featuredWindow,
                    identifier = "featured",
                ),
            ),
        )

        val result = generator.applyCartInformationMessage(
            brandCartV2 = brandCartV2,
            brandPromoCollections = listOf(),
            faireFundedPromo = null,
            applicableBenefitsByBrand = mapOf(),
            freeShippingThresholdByShippingWindow = mapOf(
                BrandAndShippingWindow(brandToken, featuredWindow) to
                    GmvUntilThresholdResult(
                        gmvUntilThreshold = moneyOf(25_00L, USD),
                        isAboveFreeShippingThreshold = false,
                    ),
            ),
            gmvUntilFreeShippingThreshold = GuaranteedShippingExplanation.GMVUntilFreeShippingExplanation(
                gmvUntilFreeShippingThreshold = moneyOf(15_00L, USD),
                freeShippingThresholdMinAmount = moneyOf(100_00L, USD),
            ),
            useCombinedShipmentWindows = true,
        )

        assertThat(result.freeShippingThresholdInformationMessage).isNull()
        assertThat(result.shipmentGroups.single().freeShippingThresholdInformationMessage).isNull()
    }

    private fun applyMessages(brandAmountBelowMinimum: Long, vararg shipmentGroups: ShipmentGroup): List<ShipmentGroup> {
        val brandCartV2 = BrandCartV2Fixture.create(
            brandToken = brandToken,
            amountBelowMinimum = moneyOf(brandAmountBelowMinimum, USD),
        ).copy(shipmentGroups = shipmentGroups.toList())
        return generator.applyCartInformationMessage(
            brandCartV2 = brandCartV2,
            brandPromoCollections = listOf(),
            faireFundedPromo = null,
            applicableBenefitsByBrand = mapOf(),
            freeShippingThresholdByShippingWindow = listOf(null, preorderWindow).associate { window ->
                BrandAndShippingWindow(brandToken, window) to
                    GmvUntilThresholdResult(gmvUntilThreshold = moneyOf(10_00L, USD), isAboveFreeShippingThreshold = false)
            },
            gmvUntilFreeShippingThreshold = null,
            useCombinedShipmentWindows = true,
        ).shipmentGroups
    }

    private fun shipmentGroup(
        amountBelowMinimum: Long?,
        window: ShippingWindow?,
        identifier: String? = null,
    ): ShipmentGroup {
        return ShipmentGroup(
            expectedShipDate = window?.start?.millis,
            expectedShipWindowDays = window?.durationDays?.toLong(),
            amountBelowMinimum = amountBelowMinimum?.let { moneyOf(it, USD) },
            identifier = identifier,
        )
    }
}
