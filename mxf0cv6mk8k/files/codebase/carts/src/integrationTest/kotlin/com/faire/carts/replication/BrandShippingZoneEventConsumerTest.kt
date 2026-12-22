package com.faire.carts.replication

import com.faire.address.Country
import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.DbBrandShippingZone
import com.faire.carts.persistence.DbBrandShippingZoneTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.cache.WireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.currency.CurrencyUnit.USD
import com.faire.proto.data.BrandShippingZone.GeographyShippingZone.ShippingRegion
import com.faire.proto.data.BrandShippingZone.ShippingRateCard
import com.faire.proto.data.BrandShippingZone.ShippingRateCard.ShippingRateTier
import com.faire.proto.data.BrandShippingZone.ShippingRateCard.WeightCondition
import com.faire.proto.data.StateOrProvince
import com.faire.proto.measurements.MassUnit.POUNDS
import com.faire.shipments.BrandShippingZoneEvent
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class BrandShippingZoneEventConsumerTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var wireAdapter: WireAdapter

    private lateinit var brand: BrandEvent
    private lateinit var shippingRateCard: ShippingRateCard
    private lateinit var shippingRegions: List<ShippingRegion>

    @BeforeEach
    fun setup() {
        brand = testSetupHelper.createBrand()
        shippingRateCard = ShippingRateCard(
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

        // Shipping regions are first created in ShippingProfileService and always exist/are created before a shipping zone
        shippingRegions = listOf(
            ShippingRegion(
                country = Country.USA.iso3166alpha3,
                stateOrProvince = StateOrProvince.USA_CA,
            ),
            ShippingRegion(
                country = Country.LUX.iso3166alpha3,
            ),
        )
        for (shippingRegion in shippingRegions) {
            testSetupHelper.createShippingRegion(
                country = Country.fromIsoCode(shippingRegion.country!!)!!,
                stateOrProvince = shippingRegion.stateOrProvince,
            )
        }
    }

    @Test
    fun `event consumer successfully replicates brand shipping zone creation`() {
        val brandShippingZoneEvent = createBrandShippingZone(brand.token)

        transactor.callReplicaReadOnly { session ->
            val dbBrandShippingZone = session.createYawnCriteria(DbBrandShippingZoneTable) { brandShippingZones ->
                addEq(brandShippingZones.token, brandShippingZoneEvent.token)
            }.uniqueResult()!!
            assertBrandShippingZone(
                session = session,
                dbBrandShippingZone = dbBrandShippingZone,
                expectedBrandToken = brand.token,
                expectedShippingRateCard = shippingRateCard,
                expectedShippingRegions = listOf(),
                expectedFreeShippingThreshold = 100_00L,
            )
        }
    }

    @Test
    fun `event consumer successfully replicates brand shipping zone creation with shipping regions`() {
        val brandShippingZoneEvent = createBrandShippingZone(brand.token, shippingRegions = shippingRegions)

        transactor.callReplicaReadOnly { session ->
            val dbBrandShippingZone = session.createYawnCriteria(DbBrandShippingZoneTable) { brandShippingZones ->
                addEq(brandShippingZones.token, brandShippingZoneEvent.token)
            }.uniqueResult()!!
            assertBrandShippingZone(
                session = session,
                dbBrandShippingZone = dbBrandShippingZone,
                expectedBrandToken = brand.token,
                expectedShippingRateCard = shippingRateCard,
                expectedShippingRegions = shippingRegions,
                expectedFreeShippingThreshold = 100_00L,
            )
        }
    }

    @Test
    fun `event consumer successfully replicates brand shipping zone update`() {
        val brandShippingZoneEvent = createBrandShippingZone(brand.token)
        testSetupHelper.updateBrandShippingZone(brandShippingZoneEvent.token) { event ->
            event.copy(freeShippingThresholdMinor = 200_00L)
        }

        transactor.callReplicaReadOnly { session ->
            val dbBrandShippingZone = session.createYawnCriteria(DbBrandShippingZoneTable) { brandShippingZones ->
                addEq(brandShippingZones.token, brandShippingZoneEvent.token)
            }.uniqueResult()!!
            assertBrandShippingZone(
                session = session,
                dbBrandShippingZone = dbBrandShippingZone,
                expectedBrandToken = brand.token,
                expectedShippingRateCard = shippingRateCard,
                expectedShippingRegions = listOf(),
                expectedFreeShippingThreshold = 200_00L,
            )
        }
    }

    @Test
    fun `event consumer successfully replicates brand shipping zone update for shipping regions`() {
        val newShippingRegion = ShippingRegion(
            country = Country.CAN.iso3166alpha3,
            stateOrProvince = StateOrProvince.CAN_ON,
        )
        testSetupHelper.createShippingRegion(
            country = Country.CAN,
            stateOrProvince = StateOrProvince.CAN_ON,
        )

        val brandShippingZoneEvent = createBrandShippingZone(brand.token, shippingRegions = shippingRegions)
        testSetupHelper.updateBrandShippingZone(brandShippingZoneEvent.token) { event ->
            event.copy(shippingRegions = listOf(newShippingRegion))
        }

        transactor.callReplicaReadOnly { session ->
            val dbBrandShippingZone = session.createYawnCriteria(DbBrandShippingZoneTable) { brandShippingZones ->
                addEq(brandShippingZones.token, brandShippingZoneEvent.token)
            }.uniqueResult()!!
            assertBrandShippingZone(
                session = session,
                dbBrandShippingZone = dbBrandShippingZone,
                expectedBrandToken = brand.token,
                expectedShippingRateCard = shippingRateCard,
                expectedShippingRegions = listOf(newShippingRegion),
                expectedFreeShippingThreshold = 100_00L,
            )
        }
    }

    @Test
    fun `event consumer successfully replicates brand shipping zone removing shipping regions`() {
        val brandShippingZoneEvent = createBrandShippingZone(brand.token, shippingRegions = shippingRegions)
        testSetupHelper.updateBrandShippingZone(brandShippingZoneEvent.token) { event ->
            event.copy(shippingRegions = listOf())
        }

        transactor.callReplicaReadOnly { session ->
            val dbBrandShippingZone = session.createYawnCriteria(DbBrandShippingZoneTable) { brandShippingZones ->
                addEq(brandShippingZones.token, brandShippingZoneEvent.token)
            }.uniqueResult()!!
            assertBrandShippingZone(
                session = session,
                dbBrandShippingZone = dbBrandShippingZone,
                expectedBrandToken = brand.token,
                expectedShippingRateCard = shippingRateCard,
                expectedShippingRegions = listOf(),
                expectedFreeShippingThreshold = 100_00L,
            )
        }
    }

    @Test
    fun `event consumer successfully replicates brand shipping zone deletion`() {
        val brandShippingZoneEvent = createBrandShippingZone(brand.token)
        val deletedAt = clock.currentDateTime()
        testSetupHelper.updateBrandShippingZone(brandShippingZoneEvent.token) { event ->
            event.copy(deletedAt = deletedAt)
        }

        transactor.callReplicaReadOnly { session ->
            val dbBrandShippingZone = session.createYawnCriteria(DbBrandShippingZoneTable) { brandShippingZones ->
                addEq(brandShippingZones.token, brandShippingZoneEvent.token)
            }.uniqueResult()!!
            assertThat(dbBrandShippingZone.brandToken).isEqualTo(brand.token)
            assertThat(dbBrandShippingZone.deletedAt).isEqualTo(deletedAt)
        }
    }

    private fun createBrandShippingZone(
        brandToken: Token<BRAND>,
        shippingRegions: List<ShippingRegion> = listOf(),
    ): BrandShippingZoneEvent {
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
        return testSetupHelper.createBrandShippingZone(
            brandToken = brandToken,
            shippingRateCard = shippingRateCard,
            shippingRegions = shippingRegions,
            freeShippingThreshold = moneyOf(100_00L, USD),
        )
    }

    private fun assertBrandShippingZone(
        session: ReadSession,
        dbBrandShippingZone: DbBrandShippingZone,
        expectedBrandToken: Token<BRAND>,
        expectedShippingRateCard: ShippingRateCard,
        expectedShippingRegions: List<ShippingRegion>,
        expectedFreeShippingThreshold: Long,
    ) {
        with(dbBrandShippingZone) {
            assertThat(brandToken).isEqualTo(expectedBrandToken)
            assertThat(shippingRateCard).isEqualTo(expectedShippingRateCard)
            assertThat(shippingRegions.map { wireAdapter.toWire(it) })
                .containsExactlyInAnyOrderElementsOf(expectedShippingRegions)
            assertThat(freeShippingThreshold).isEqualToUSD(expectedFreeShippingThreshold)
        }
    }
}
