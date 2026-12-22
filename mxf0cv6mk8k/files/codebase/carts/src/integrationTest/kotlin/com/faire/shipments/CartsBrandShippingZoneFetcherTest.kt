package com.faire.shipments

import com.faire.address.Country
import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.persistence.BrandShippingZoneQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SHIPPING_ZONE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.proto.currency.CurrencyUnit.USD
import com.faire.proto.data.BrandShippingZone.GeographyShippingZone.ShippingRegion
import com.faire.proto.data.BrandShippingZone.ShippingRateCard
import com.faire.proto.data.BrandShippingZone.ShippingRateCard.ShippingRateTier
import com.faire.proto.data.BrandShippingZone.ShippingRateCard.WeightCondition
import com.faire.proto.data.StateOrProvince
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.proto.measurements.MassUnit.POUNDS
import com.faire.shipping.proto.ShippingCostEstimateAddress
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private val SHIPPING_RATE_CARD = ShippingRateCard(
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

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class CartsBrandShippingZoneFetcherTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var fetcher: CartsBrandShippingZoneFetcher

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var supportedShippingRegionFetcher: SupportedShippingRegionFetcher

    private lateinit var brand: BrandEvent
    private lateinit var secondBrand: BrandEvent

    @BeforeEach
    fun setup() {
        brand = testSetupHelper.createBrand()
        secondBrand = testSetupHelper.createBrand()

        for ((country, stateOrProvince) in listOf(
            Country.USA to StateOrProvince.USA_CA,
            Country.USA to StateOrProvince.USA_NY,
            Country.USA to null,
            Country.CAN to StateOrProvince.CAN_ON,
            Country.CAN to null,
        )) {
            testSetupHelper.createShippingRegion(country = country, stateOrProvince = stateOrProvince)
        }
    }

    @Test
    fun `prefers a state match over a country-level zone`() {
        val countryLevelZone = createZone(brand.token, listOf(usaRegion(stateOrProvince = null)))
        val stateZone = createZone(brand.token, listOf(usaRegion(StateOrProvince.USA_CA)))

        val result = fetch(setOf(brand.token))

        assertThat(result.keys).containsExactly(brand.token)
        assertThat(result.getValue(brand.token).token).isEqualTo(stateZone.token.id)
        assertThat(result.getValue(brand.token).token).isNotEqualTo(countryLevelZone.token.id)
    }

    @Test
    fun `picks the higher token among same-state zones`() {
        val firstStateZone = createZone(brand.token, listOf(usaRegion(StateOrProvince.USA_CA)))
        val secondStateZone = createZone(brand.token, listOf(usaRegion(StateOrProvince.USA_CA)))
        val winner = listOf(firstStateZone, secondStateZone).maxBy { it.token.id }

        val result = fetch(setOf(brand.token))

        assertThat(result.getValue(brand.token).token).isEqualTo(winner.token.id)
    }

    @Test
    fun `returns a zone once when it matches multiple regions in the requested country`() {
        val multiRegionZone = createZone(
            brand.token,
            listOf(
                usaRegion(StateOrProvince.USA_CA),
                usaRegion(StateOrProvince.USA_NY),
                ShippingRegion(country = Country.CAN.iso3166alpha3, stateOrProvince = StateOrProvince.CAN_ON),
            ),
        )

        val result = fetch(setOf(brand.token))

        assertThat(result.getValue(brand.token).token).isEqualTo(multiRegionZone.token.id)
        transactor.callReplicaReadOnly { session ->
            val zones = BrandShippingZoneQueries.getShippingZonesByBrandCountry(
                session = session,
                brandToken = setOf(brand.token),
                country = Country.USA,
            ).getValue(brand.token)
            assertThat(zones).hasSize(1)
            assertThat(zones.single().token).isEqualTo(multiRegionZone.token)
            assertThat(
                zones.single().shippingRegions
                    .filter { it.country == Country.USA }
                    .map { it.stateOrProvince },
            ).containsExactlyInAnyOrder(StateOrProvince.USA_CA, StateOrProvince.USA_NY)
        }
    }

    @Test
    fun `falls back to a zone covering every supported region when the address has no state`() {
        val usaRegions = supportedShippingRegionFetcher.getSupportedShippingRegions()
            .filter { it.country == ISO3166Alpha3.USA }
            .toList()
        assertThat(usaRegions).isNotEmpty()

        val alreadyCreatedStates = setOf(StateOrProvince.USA_CA, StateOrProvince.USA_NY)
        for (region in usaRegions) {
            val stateOrProvince = region.stateOrProvince
            if (stateOrProvince != null && stateOrProvince !in alreadyCreatedStates) {
                testSetupHelper.createShippingRegion(
                    country = Country.USA,
                    stateOrProvince = stateOrProvince,
                )
            }
        }

        val coverageZone = createZone(brand.token, usaRegions)

        val result = fetcher.fetchBrandShippingZones(
            brandTokens = setOf(brand.token),
            shippingAddress = ShippingCostEstimateAddress(country = ISO3166Alpha3.USA),
        )

        assertThat(result.getValue(brand.token).token).isEqualTo(coverageZone.token.id)
        transactor.callReplicaReadOnly { session ->
            val zones = BrandShippingZoneQueries.getShippingZonesByBrandCountry(
                session = session,
                brandToken = setOf(brand.token),
                country = Country.USA,
            ).getValue(brand.token)
            assertThat(zones).hasSize(1)
            assertThat(zones.single().shippingRegions.map { it.stateOrProvince })
                .containsExactlyInAnyOrderElementsOf(usaRegions.map { it.stateOrProvince })
        }
    }

    @Test
    fun `falls back to a same-country country-level zone after a state miss`() {
        val countryLevelZone = createZone(brand.token, listOf(usaRegion(stateOrProvince = null)))

        val result = fetch(setOf(brand.token))

        assertThat(result.getValue(brand.token).token).isEqualTo(countryLevelZone.token.id)
    }

    @Test
    fun `does not match null-state regions from another country`() {
        createZone(
            brand.token,
            listOf(ShippingRegion(country = Country.CAN.iso3166alpha3, stateOrProvince = null)),
        )

        val result = fetch(setOf(brand.token))

        assertThat(result).isEmpty()
    }

    @Test
    fun `returns empty when no zone matches the requested state`() {
        createZone(brand.token, listOf(usaRegion(StateOrProvince.USA_NY)))

        val result = fetch(setOf(brand.token))

        assertThat(result).isEmpty()
    }

    @Test
    fun `does not return a deleted zone`() {
        val stateZone = createZone(brand.token, listOf(usaRegion(StateOrProvince.USA_CA)))
        testSetupHelper.updateBrandShippingZone(stateZone.token) { event ->
            event.copy(deletedAt = clock.currentDateTime())
        }

        val result = fetch(setOf(brand.token))

        assertThat(result).isEmpty()
    }

    @Test
    fun `selects independently for each brand`() {
        val firstBrandStateZone = createZone(brand.token, listOf(usaRegion(StateOrProvince.USA_CA)))
        val secondBrandCountryZone = createZone(secondBrand.token, listOf(usaRegion(stateOrProvince = null)))

        val result = fetch(setOf(brand.token, secondBrand.token))

        assertThat(result.getValue(brand.token).token).isEqualTo(firstBrandStateZone.token.id)
        assertThat(result.getValue(secondBrand.token).token).isEqualTo(secondBrandCountryZone.token.id)
    }

    private fun fetch(brandTokens: Set<Token<BRAND>>) = fetcher.fetchBrandShippingZones(
        brandTokens = brandTokens,
        shippingAddress = ShippingCostEstimateAddress(
            country = ISO3166Alpha3.USA,
            stateOrProvince = StateOrProvince.USA_CA,
        ),
    )

    private fun createZone(
        brandToken: Token<BRAND>,
        shippingRegions: List<ShippingRegion>,
        brandShippingZoneToken: Token<BRAND_SHIPPING_ZONE> = Token.generate(),
    ): BrandShippingZoneEvent {
        return testSetupHelper.createBrandShippingZone(
            brandShippingZoneToken = brandShippingZoneToken,
            brandToken = brandToken,
            shippingRateCard = SHIPPING_RATE_CARD,
            shippingRegions = shippingRegions,
            freeShippingThreshold = moneyOf(100_00L, USD),
        )
    }

    private fun usaRegion(stateOrProvince: StateOrProvince?): ShippingRegion {
        return ShippingRegion(
            country = Country.USA.iso3166alpha3,
            stateOrProvince = stateOrProvince,
        )
    }
}
