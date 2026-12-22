package com.faire.layout.replication

import com.faire.address.Country
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SHIPPING_ZONE
import com.faire.core.cache.WireAdapter
import com.faire.core.jobqueue.JobRequiresOptInForTest.Category.LAYOUT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.layout.TestLayoutAppModule
import com.faire.layout.TestSetupHelper
import com.faire.layout.persistence.DbBrandShippingZone
import com.faire.layout.persistence.DbBrandShippingZoneTable
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.proto.currency.CurrencyUnit.USD
import com.faire.proto.data.Address
import com.faire.proto.data.BrandShippingZone.GeographyShippingZone.ShippingRegion
import com.faire.proto.data.BrandShippingZone.ShippingRateCard
import com.faire.proto.data.BrandShippingZone.ShippingRateCard.ShippingRateTier
import com.faire.proto.data.BrandShippingZone.ShippingRateCard.WeightCondition
import com.faire.proto.data.StateOrProvince
import com.faire.proto.measurements.MassUnit.POUNDS
import com.faire.shipments.BrandShippingZoneEvent
import com.faire.shipments.cost_prediction.BrandShippingZoneFetcher
import com.faire.test.DisableInjectorCache
import com.faire.test.RunJobs
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
@DisableInjectorCache
internal class BrandShippingZoneEventConsumerTest {
    @MiskTestModule
    val module = TestLayoutAppModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var wireAdapter: WireAdapter

    @Inject
    private lateinit var brandShippingZoneFetcher: BrandShippingZoneFetcher

    private lateinit var brandToken: Token<BRAND>
    private lateinit var shippingRateCard: ShippingRateCard
    private lateinit var shippingRegions: List<ShippingRegion>

    @BeforeEach
    fun setup() {
        brandToken = testSetupHelper.createBrand().token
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
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `replicates brand shipping zone creation`() {
        val event = createBrandShippingZone()

        transactor.callReplicaReadOnly { session ->
            assertBrandShippingZone(
                session = session,
                token = event.token,
                expectedShippingRegions = listOf(),
                expectedFreeShippingThreshold = 100_00L,
            )
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `replicates brand shipping zone creation with shipping regions`() {
        val event = createBrandShippingZone(shippingRegions = shippingRegions)

        transactor.callReplicaReadOnly { session ->
            assertBrandShippingZone(
                session = session,
                token = event.token,
                expectedShippingRegions = shippingRegions,
                expectedFreeShippingThreshold = 100_00L,
            )
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `replicates brand shipping zone threshold update`() {
        val event = createBrandShippingZone()
        testSetupHelper.updateBrandShippingZone(event.token) { it.copy(freeShippingThresholdMinor = 200_00L) }

        transactor.callReplicaReadOnly { session ->
            assertBrandShippingZone(
                session = session,
                token = event.token,
                expectedShippingRegions = listOf(),
                expectedFreeShippingThreshold = 200_00L,
            )
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `replicates brand shipping zone removing shipping regions`() {
        val event = createBrandShippingZone(shippingRegions = shippingRegions)
        testSetupHelper.updateBrandShippingZone(event.token) { it.copy(shippingRegions = listOf()) }

        transactor.callReplicaReadOnly { session ->
            assertBrandShippingZone(
                session = session,
                token = event.token,
                expectedShippingRegions = listOf(),
                expectedFreeShippingThreshold = 100_00L,
            )
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `replicates brand shipping zone deletion`() {
        val event = createBrandShippingZone()
        val deletedAt = clock.currentDateTime()
        testSetupHelper.updateBrandShippingZone(event.token) { it.copy(deletedAt = deletedAt) }

        transactor.callReplicaReadOnly { session ->
            val dbBrandShippingZone = getZone(session, event.token)
            assertThat(dbBrandShippingZone.brandToken).isEqualTo(brandToken)
            assertThat(dbBrandShippingZone.deletedAt).isEqualTo(deletedAt)
        }
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `fetcher returns guaranteed free shipping threshold for the matching region`() {
        testSetupHelper.createShippingRegion(country = Country.USA)
        createBrandShippingZone(
            shippingRegions = listOf(ShippingRegion(country = Country.USA.iso3166alpha3)),
            freeShippingThresholdMinor = 150_00L,
        )

        val minAmount = brandShippingZoneFetcher.getGuaranteedFreeShippingZoneMinAmount(
            brandToken = brandToken,
            shippingAddress = Address(country = "USA"),
        )

        assertThat(minAmount).isEqualToUSD(150_00L)
    }

    @Test
    @RunJobs(optInJobCategories = [LAYOUT])
    fun `fetcher returns null when no zone matches the shipping country`() {
        val minAmount = brandShippingZoneFetcher.getGuaranteedFreeShippingZoneMinAmount(
            brandToken = brandToken,
            shippingAddress = Address(country = "USA"),
        )

        assertThat(minAmount).isNull()
    }

    private fun createBrandShippingZone(
        shippingRegions: List<ShippingRegion> = listOf(),
        freeShippingThresholdMinor: Long = 100_00L,
    ): BrandShippingZoneEvent {
        return testSetupHelper.createBrandShippingZone(
            brandToken = brandToken,
            shippingRateCard = shippingRateCard,
            shippingRegions = shippingRegions,
            freeShippingThresholdMinor = freeShippingThresholdMinor,
        )
    }

    private fun getZone(session: ReadSession, token: Token<BRAND_SHIPPING_ZONE>): DbBrandShippingZone {
        return session.createYawnCriteria(DbBrandShippingZoneTable) { brandShippingZones ->
            addEq(brandShippingZones.token, token)
        }.uniqueResult()!!
    }

    private fun assertBrandShippingZone(
        session: ReadSession,
        token: Token<BRAND_SHIPPING_ZONE>,
        expectedShippingRegions: List<ShippingRegion>,
        expectedFreeShippingThreshold: Long,
    ) {
        with(getZone(session, token)) {
            assertThat(brandToken).isEqualTo(this@BrandShippingZoneEventConsumerTest.brandToken)
            assertThat(shippingRateCard).isEqualTo(this@BrandShippingZoneEventConsumerTest.shippingRateCard)
            assertThat(shippingRegions.map { wireAdapter.toWire(it) })
                .containsExactlyInAnyOrderElementsOf(expectedShippingRegions)
            assertThat(freeShippingThreshold).isEqualToUSD(expectedFreeShippingThreshold)
        }
    }
}
