package com.faire.layout.shipments

import com.faire.address.Country
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.inject.ActionScopedOptional
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestWarningAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.invariant.Invariant
import com.faire.core.observability.invariant.InvariantObservationMetric
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.layout.sessions.CurrentSessionInfo
import com.faire.layout.sessions.RetailerSessionInfo
import com.faire.proto.data.Address
import com.faire.proto.data.Brand
import com.faire.proto.data.BrandShippingZone
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingInformation
import com.faire.proto.data.Membership
import com.faire.proto.data.Retailer
import com.faire.proto.data.StateOrProvince
import com.faire.proto.retailers.free_shipping.DetailedFreeShippingReason
import com.faire.proto.retailers.free_shipping.InsiderBrandBenefits
import com.faire.retailers.insider.CoreInsiderBenefitService
import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitServiceRetailer
import com.faire.retailers.insider.CoreInsiderBenefitService.InsiderBenefitsFetcherBrand
import com.faire.shipments.ShippingAddressResolver
import com.faire.shipments.cost_prediction.BrandShippingZoneFetcher
import com.faire.shipments.data.fromAddress
import com.faire.shipping.proto.ShippingCostEstimateAddress
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@TagProductArea(ProductArea.SHIPPING)
@ExtendWith(TestMetricsExtension::class)
internal class LayoutFreeShippingServiceDataLoaderTest {
    private val shippingAddressResolver = mockk<ShippingAddressResolver>()
    private val brandShippingZoneFetcher = mockk<BrandShippingZoneFetcher>()
    private val insiderBenefitService = mockk<CoreInsiderBenefitService>()
    private val currentSessionInfoProvider = mockk<ActionScopedOptional<CurrentSessionInfo>>()

    // Real rather than a relaxed mock so the out-of-scope invariant below is actually observable.
    private val invariantFactory = mockk<Invariant.Factory> {
        every { create(any<Logger>()) } returns Invariant.createStandalone(logger)
    }
    private val dataLoader = LayoutFreeShippingServiceDataLoader(
        shippingAddressResolver,
        brandShippingZoneFetcher,
        insiderBenefitService,
        currentSessionInfoProvider,
        invariantFactory,
    )

    private val retailerToken = "r_retailer1".toToken<RETAILER>()
    private val brandToken1 = "b_brand1".toToken<BRAND>()
    private val brandToken2 = "b_brand2".toToken<BRAND>()

    private val retailer = Retailer(
        token = retailerToken.toString(),
        country = "USA",
        currency = "USD",
    )

    private val shipToAddress = Address(
        token = "a_shipto",
        country = "USA",
        stateOrProvince = StateOrProvince.USA_CA,
        postalCode = "94105",
    )

    @BeforeEach
    fun setUp() {
        every { shippingAddressResolver.resolveAddress(retailer) } returns shipToAddress
    }

    private val brand1 = Brand(
        token = brandToken1.toString(),
        shipsFromCountry = "USA",
        basedIn = "USA",
    )

    private val brand2 = Brand(
        token = brandToken2.toString(),
        shipsFromCountry = "CAN",
        basedIn = "CAN",
    )

    @Test
    fun `getFreeShippingThresholdMinAmount maps each zone's free shipping threshold`() {
        val threshold = FaireMoney(amountCents = 10000L, currency = "USD")
        every {
            brandShippingZoneFetcher.fetchBrandShippingZones(setOf(brandToken1, brandToken2), any())
        } returns mapOf(
            brandToken1 to BrandShippingZone(
                token = "bsz_1",
                freeShippingInformation = BrandShippingZone.FreeShippingInformation(minOrderAmount = threshold),
            ),
            brandToken2 to BrandShippingZone(token = "bsz_2"),
        )

        val result = dataLoader.getFreeShippingThresholdMinAmount(retailer, setOf(brandToken1, brandToken2))

        assertThat(result).isEqualTo(
            mapOf(
                brandToken1 to threshold,
                brandToken2 to null,
            ),
        )
    }

    @Test
    fun `getFreeShippingThresholdMinAmount looks up zones for the resolved ship-to address`() {
        every {
            brandShippingZoneFetcher.fetchBrandShippingZones(
                setOf(brandToken1),
                ShippingCostEstimateAddress.fromAddress(shipToAddress),
            )
        } returns mapOf(brandToken1 to BrandShippingZone(token = "bsz_1"))

        val result = dataLoader.getFreeShippingThresholdMinAmount(retailer, setOf(brandToken1))

        assertThat(result).containsOnlyKeys(brandToken1)
    }

    @Test
    fun `getFreeShippingThresholdMinAmount returns empty map when no zones found`() {
        every { brandShippingZoneFetcher.fetchBrandShippingZones(setOf(brandToken1), any()) } returns mapOf()

        val result = dataLoader.getFreeShippingThresholdMinAmount(retailer, setOf(brandToken1))

        assertThat(result).isEmpty()
    }

    @Test
    fun `getBrandInsiderBenefits delegates to insiderBenefitService with RetailerSessionInfo conversion`() {
        val retailerSessionInfo = createRetailerSessionInfo()
        val brands = setOf(brand1, brand2)
        val expectedBenefits = mapOf(
            brandToken1 to InsiderBrandBenefits(
                detailedFreeShippingReason = DetailedFreeShippingReason(
                    reason = FreeShippingInformation.FreeShippingReason.INSIDER_MEMBERSHIP_XB_SHIPPING,
                ),
            ),
        )

        every { currentSessionInfoProvider.getIfInScope() } returns retailerSessionInfo
        every {
            insiderBenefitService.getBenefitsByBrandExtended(
                retailer = any<InsiderBenefitServiceRetailer>(),
                brands = any<List<InsiderBenefitsFetcherBrand>>(),
                considerEligibleAsActive = false,
            )
        } returns expectedBenefits

        val result = dataLoader.getBrandInsiderBenefits(retailer, brands)

        assertThat(result).isEqualTo(expectedBenefits)
    }

    @Test
    fun `getBrandInsiderBenefits returns empty map when CurrentSessionInfo not in scope`() {
        val brands = setOf(brand1, brand2)

        every { currentSessionInfoProvider.getIfInScope() } returns null

        val result = dataLoader.getBrandInsiderBenefits(retailer, brands)

        assertThat(result).isEmpty()
        // Returning empty here is silent and fast, so the invariant is the only way to see it.
        assertThatMetric(InvariantObservationMetric)
            .withLabels(
                InvariantObservationMetric.Labels.REPORTING_AREA withValue ProductArea.SHIPPING.name,
                InvariantObservationMetric.Labels.KEY withValue "layout-free-shipping-insider-benefits-out-of-scope",
            )
            .hasCountOf(1)
        TestWarningAppender.removeEntriesContaining { entry ->
            entry.metadata[LogMetadataKeys.SLOW_LOG_KEY] == "layout-free-shipping-insider-benefits-out-of-scope"
        }
    }

    @Test
    fun `getBrandInsiderBenefits returns empty map when CurrentSessionInfo is not RetailerSessionInfo`() {
        val brands = setOf(brand1, brand2)
        val otherSessionInfo = mockk<CurrentSessionInfo>()

        every { currentSessionInfoProvider.getIfInScope() } returns otherSessionInfo

        val result = dataLoader.getBrandInsiderBenefits(retailer, brands)

        assertThat(result).isEmpty()
    }

    @Test
    fun `getBrandInsiderBenefits handles empty brand set`() {
        val retailerSessionInfo = createRetailerSessionInfo()
        val brands = setOf<Brand>()

        every { currentSessionInfoProvider.getIfInScope() } returns retailerSessionInfo
        every {
            insiderBenefitService.getBenefitsByBrandExtended(
                retailer = any<InsiderBenefitServiceRetailer>(),
                brands = listOf(),
                considerEligibleAsActive = false,
            )
        } returns mapOf()

        val result = dataLoader.getBrandInsiderBenefits(retailer, brands)

        assertThat(result).isEmpty()
    }

    @Test
    fun `getBrandInsiderBenefits converts RetailerSessionInfo to InsiderBenefitServiceRetailer correctly`() {
        val retailerSessionInfo = mockk<RetailerSessionInfo>()
        every { retailerSessionInfo.retailerToken } returns retailerToken
        every { retailerSessionInfo.stateForInsider } returns "TRIALING"
        every { retailerSessionInfo.latestMembershipState } returns Membership.State.TRIALING
        every { retailerSessionInfo.latestMembershipVersion } returns 5L
        every { retailerSessionInfo.latestMembershipFreeShippingAll } returns false
        every { retailerSessionInfo.country } returns Country.CAN
        every { retailerSessionInfo.shippingCountry } returns Country.USA
        val expectedBenefits = mapOf(brandToken1 to InsiderBrandBenefits())

        every { currentSessionInfoProvider.getIfInScope() } returns retailerSessionInfo
        every {
            insiderBenefitService.getBenefitsByBrandExtended(
                retailer = match<InsiderBenefitServiceRetailer> {
                    it.token == retailerToken &&
                        it.country == Country.CAN.iso3166alpha3.name &&
                        it.shippingCountry == Country.USA.iso3166alpha3.name
                },
                brands = any<List<InsiderBenefitsFetcherBrand>>(),
                considerEligibleAsActive = false,
            )
        } returns expectedBenefits

        val result = dataLoader.getBrandInsiderBenefits(retailer, setOf(brand1))

        assertThat(result).isEqualTo(expectedBenefits)
    }

    @Test
    fun `getBrandInsiderBenefits handles null shippingCountry`() {
        val retailerSessionInfo = mockk<RetailerSessionInfo>()
        every { retailerSessionInfo.retailerToken } returns retailerToken
        every { retailerSessionInfo.stateForInsider } returns "ACTIVE"
        every { retailerSessionInfo.latestMembershipState } returns Membership.State.ACTIVE
        every { retailerSessionInfo.latestMembershipVersion } returns 1L
        every { retailerSessionInfo.latestMembershipFreeShippingAll } returns true
        every { retailerSessionInfo.country } returns Country.USA
        every { retailerSessionInfo.shippingCountry } returns null
        val expectedBenefits = mapOf(brandToken1 to InsiderBrandBenefits())

        every { currentSessionInfoProvider.getIfInScope() } returns retailerSessionInfo
        every {
            insiderBenefitService.getBenefitsByBrandExtended(
                retailer = match<InsiderBenefitServiceRetailer> {
                    it.country == Country.USA.iso3166alpha3.name && it.shippingCountry == null
                },
                brands = any<List<InsiderBenefitsFetcherBrand>>(),
                considerEligibleAsActive = false,
            )
        } returns expectedBenefits

        val result = dataLoader.getBrandInsiderBenefits(retailer, setOf(brand1))

        assertThat(result).isEqualTo(expectedBenefits)
    }

    private fun createRetailerSessionInfo(): RetailerSessionInfo {
        val sessionInfo = mockk<RetailerSessionInfo>()
        every { sessionInfo.retailerToken } returns retailerToken
        every { sessionInfo.stateForInsider } returns "ACTIVE"
        every { sessionInfo.latestMembershipState } returns Membership.State.ACTIVE
        every { sessionInfo.latestMembershipVersion } returns 1L
        every { sessionInfo.latestMembershipFreeShippingAll } returns true
        every { sessionInfo.country } returns Country.USA
        every { sessionInfo.shippingCountry } returns null
        return sessionInfo
    }
}
