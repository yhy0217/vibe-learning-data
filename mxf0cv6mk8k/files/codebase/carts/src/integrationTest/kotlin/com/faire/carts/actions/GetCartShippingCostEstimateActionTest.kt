package com.faire.carts.actions

import com.faire.address.AddressFixtures.USA_ADDRESS_SAN_FRANCISCO
import com.faire.address.Country
import com.faire.api.isIllegalArgumentException
import com.faire.brands.BrandEvent
import com.faire.carts.TestCartsAppModule
import com.faire.carts.TestSetupHelper
import com.faire.carts.retailers.RetailerUserTester
import com.faire.carts.test.ProductBuilder
import com.faire.carts.test.TestSetupProduct
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.core.protos.ShippingWindow
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.proto.data.BrandShippingZone.GeographyShippingZone.ShippingRegion
import com.faire.proto.data.BrandShippingZone.ShippingRateCard
import com.faire.proto.data.BrandShippingZone.ShippingRateCard.ShippingRateTier
import com.faire.proto.data.BrandShippingZone.ShippingRateCard.WeightCondition
import com.faire.proto.data.EstimatedShippingCostSource
import com.faire.proto.data.EstimatedShippingCostSource.GUARANTEED_FREE_SHIPPING_THRESHOLD
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.FreeShippingInformation.FreeShippingReason.GUARANTEED_BRAND_FREE_SHIPPING_THRESHOLD
import com.faire.proto.data.ShipWindow
import com.faire.proto.data.StateOrProvince.USA_CA
import com.faire.proto.measurements.MassUnit.POUNDS
import com.faire.shipments.BrandShippingZoneEvent
import com.faire.shipments.SimplifiedShippingCostModels
import com.faire.shipments.cost_prediction.CartsShippingCostTester
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.CART)
internal class GetCartShippingCostEstimateActionTest {
    @MiskTestModule
    val module = TestCartsAppModule()

    @Inject
    private lateinit var testSetupHelper: TestSetupHelper

    @Inject
    private lateinit var retailerUserTesterFactory: RetailerUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var shippingCostTester: CartsShippingCostTester

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    private lateinit var retailerUser: RetailerUserTester

    private lateinit var product: TestSetupProduct
    private lateinit var preorderProduct: TestSetupProduct
    private lateinit var preorderProduct2: TestSetupProduct
    private lateinit var brand: BrandEvent
    private lateinit var brand2: BrandEvent

    private lateinit var preorderShippingWindow: ShippingWindow

    private lateinit var shippingRateCard: ShippingRateCard
    private lateinit var shippingRegions: List<ShippingRegion>

    @BeforeEach
    fun setup() {
        val taxonomyType = testSetupHelper.createTaxonomyType("Test Taxonomy Type")

        brand = testSetupHelper.createBrand()
        brand2 = testSetupHelper.createBrand()

        product = productBuilderProvider.get()
            .setUnitMultiplier(1)
            .setPricesByWholesale(100_00)
            .setTaxonomyTypeToken(taxonomyType.token)
            .build(brand)

        preorderShippingWindow = ShippingWindow(
            start = clock.currentDateTime().plusDays(1),
            durationDays = 7,
        )
        preorderProduct = productBuilderProvider.get()
            .setUnitMultiplier(1)
            .setPricesByWholesale(100_00)
            .setTaxonomyTypeToken(taxonomyType.token)
            .makePreorderable(
                expectedShipDate = preorderShippingWindow.start,
                expectedShipWindowDays = preorderShippingWindow.durationDays,
            )
            .build(brand)

        preorderProduct2 = productBuilderProvider.get()
            .setUnitMultiplier(1)
            .setPricesByWholesale(100_00)
            .setTaxonomyTypeToken(taxonomyType.token)
            .makePreorderable(
                expectedShipDate = preorderShippingWindow.start,
                expectedShipWindowDays = preorderShippingWindow.durationDays,
            )
            .build(brand2)

        retailerUser = retailerUserTesterFactory.create(
            shippingAddress = USA_ADDRESS_SAN_FRANCISCO.copy(stateOrProvince = USA_CA),
        )

        // Shipping regions are first created in ShippingProfileService and always exist/are created before a shipping zone
        shippingRegions = listOf(
            ShippingRegion(
                country = Country.USA.iso3166alpha3,
                stateOrProvince = USA_CA,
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

        shippingRateCard = ShippingRateCard(
            cardPricingType = ShippingRateCard.CardPricingType.FLAT_RATE_RULES,
        )

        shippingCostTester.setupShippingCosts(listOf(brand.token.id, brand2.token.id), listOf(Country.USA))
    }

    @Test
    @RunJobs
    fun `get shipping cost estimate for brand in cart returns estimate for each shipping window for a brand`() {
        createFlatRateGuaranteedShippingForBrand(brand2.token, shippingRegions, moneyOf(50_00L, USD))

        shippingCostTester.predictValueForSpecificModel(
            modelName = SimplifiedShippingCostModels.live.modelFilenamePrefix,
            predictedValue = 3000.0,
        )

        retailerUser.addToCart(product)

        shippingCostTester.predictValueForSpecificModel(
            modelName = SimplifiedShippingCostModels.live.modelFilenamePrefix,
            predictedValue = 4500.0,
        )

        retailerUser.addToCart(preorderProduct, preorderProduct2)

        val response = retailerUser.getCartShippingCostEstimate(
            cartToken = retailerUser.cartToken,
            brandTokens = listOf(brand.token, brand2.token),
        )

        assertThat(response.shippingCostEstimateResults).isNotEmpty()
        with(response.shippingCostEstimateResults.single { it.shippingWindow == null && it.brandToken == brand.token.id }) {
            assertThat(shippingCostResult?.estimatedCost?.expectedCost).isEqualToUSD(30_00L)
            assertThat(shippingCostResult?.estimatedCost?.source).isEqualTo(EstimatedShippingCostSource.MODEL_GENERATED)
            assertThat(shippingCostResult?.estimatedCost?.brandToken).isEqualTo(brand.token.id)
        }

        val preOrderShipWindow = ShipWindow(
            startDate = preorderShippingWindow.start.millis,
            windowDays = preorderShippingWindow.durationDays.toLong(),
        )
        with(response.shippingCostEstimateResults.single { it.shippingWindow == preOrderShipWindow && it.brandToken == brand.token.id }) {
            assertThat(shippingCostResult?.estimatedCost?.expectedCost).isEqualToUSD(45_00L)
            assertThat(shippingCostResult?.estimatedCost?.source).isEqualTo(EstimatedShippingCostSource.MODEL_GENERATED)
            assertThat(shippingCostResult?.estimatedCost?.brandToken).isEqualTo(brand.token.id)
        }

        with(response.shippingCostEstimateResults.single { it.shippingWindow == preOrderShipWindow && it.brandToken == brand2.token.id }) {
            assertThat(shippingCostResult?.estimatedCost?.expectedCost).isEqualToUSD(50_00L)
            assertThat(shippingCostResult?.estimatedCost?.source).isEqualTo(EstimatedShippingCostSource.GUARANTEED_FLAT_RATE)
            assertThat(shippingCostResult?.estimatedCost?.brandToken).isEqualTo(brand2.token.id)
        }
    }

    @Test
    @RunJobs
    fun `return free shipping reason if guaranteed free shipping threshold is met`() {
        createFlatRateGuaranteedShippingForBrand(
            brandToken = brand2.token,
            shippingRegions = shippingRegions,
            flatRatePricing = moneyOf(50_00L, USD),
            freeShippingThreshold = moneyOf(120_00L, USD),
        )

        retailerUser.addToCart(preorderProduct2, cases = 1L)

        var response = retailerUser.getCartShippingCostEstimate(
            cartToken = retailerUser.cartToken,
            brandTokens = listOf(brand2.token),
        )

        with(response.shippingCostEstimateResults.single()) {
            assertThat(shippingCostResult?.estimatedCost?.expectedCost).isEqualToUSD(50_00L)
            assertThat(shippingCostResult?.estimatedCost?.source).isEqualTo(EstimatedShippingCostSource.GUARANTEED_FLAT_RATE)
            assertThat(shippingCostResult?.freeShippingInformation?.reason).isNull()
            assertThat(shippingCostResult?.estimatedCost?.brandToken).isEqualTo(brand2.token.id)
        }

        retailerUser.addToCart(preorderProduct2, cases = 2L)

        response = retailerUser.getCartShippingCostEstimate(
            cartToken = retailerUser.cartToken,
            brandTokens = listOf(brand2.token),
        )

        with(response.shippingCostEstimateResults.single()) {
            assertThat(shippingCostResult?.estimatedCost?.expectedCost).isEqualToUSD(0L)
            assertThat(shippingCostResult?.estimatedCost?.source).isEqualTo(GUARANTEED_FREE_SHIPPING_THRESHOLD)
            assertThat(shippingCostResult?.freeShippingInformation?.reason).isEqualTo(GUARANTEED_BRAND_FREE_SHIPPING_THRESHOLD)
            assertThat(shippingCostResult?.estimatedCost?.brandToken).isEqualTo(brand2.token.id)
        }
    }

    @Test
    fun `return estimate with isDeferred=true if cart items hash does not match`() {
        shippingCostTester.predictValueForSpecificModel(
            modelName = SimplifiedShippingCostModels.live.modelFilenamePrefix,
            predictedValue = 3000.0,
        )

        retailerUser.addToCart(product)

        jobPublisher.processJobs()

        var response = retailerUser.getCartShippingCostEstimate(
            cartToken = retailerUser.cartToken,
            brandTokens = listOf(brand.token),
        )

        assertThat(response.shippingCostEstimateResults).isNotEmpty()
        with(response.shippingCostEstimateResults.single { it.shippingWindow == null && it.brandToken == brand.token.id }) {
            assertThat(shippingCostResult?.estimatedCost?.expectedCost).isEqualToUSD(30_00L)
            assertThat(shippingCostResult?.estimatedCost?.source).isEqualTo(EstimatedShippingCostSource.MODEL_GENERATED)
            assertThat(shippingCostResult?.estimatedCost?.brandToken).isEqualTo(brand.token.id)
        }

        shippingCostTester.predictValueForSpecificModel(
            modelName = SimplifiedShippingCostModels.live.modelFilenamePrefix,
            predictedValue = 4500.0,
        )

        // do not process jobs to simulate situation where we try fetching shipping cost estimate before the job has run
        retailerUser.addToCart(product, cases = 2L)

        response = retailerUser.getCartShippingCostEstimate(
            cartToken = retailerUser.cartToken,
            brandTokens = listOf(brand.token),
        )

        assertThat(response.shippingCostEstimateResults).isNotEmpty()
        with(response.shippingCostEstimateResults.single { it.shippingWindow == null && it.brandToken == brand.token.id }) {
            assertThat(shippingCostResult?.estimatedCost?.expectedCost).isNull()
            assertThat(shippingCostResult?.estimatedCost?.source).isNull()
            assertThat(shippingCostResult?.estimatedCost?.brandToken).isEqualTo(brand.token.id)
            assertThat(shippingCostResult?.estimatedCost?.isDeferred).isTrue()
        }
    }

    @Test
    @RunJobs
    fun `if missing cart token, throw exception`() {
        assertThatThrownBy {
            retailerUser.getCartShippingCostEstimate(
                cartToken = null,
                brandTokens = listOf(),
            )
        }.isIllegalArgumentException()
    }

    @Test
    @RunJobs
    fun `if no brand tokens passed, return empty response`() {
        shippingCostTester.predictValueForSpecificModel(
            modelName = SimplifiedShippingCostModels.live.modelFilenamePrefix,
            predictedValue = 3000.0,
        )

        retailerUser.addToCart(product)

        val response = retailerUser.getCartShippingCostEstimate(
            cartToken = retailerUser.cartToken,
            brandTokens = listOf(),
        )

        assertThat(response.shippingCostEstimateResults).isEmpty()
    }

    private fun createFlatRateGuaranteedShippingForBrand(
        brandToken: Token<BRAND>,
        shippingRegions: List<ShippingRegion> = listOf(),
        flatRatePricing: FaireMoney,
        freeShippingThreshold: FaireMoney? = null,
    ): BrandShippingZoneEvent {
        return testSetupHelper.createBrandShippingZone(
            brandToken = brandToken,
            shippingRateCard = shippingRateCard.copy(
                shippingRateTiers = listOf(
                    ShippingRateTier(
                        pricingInfo = ShippingRateCard.PricingInfo(
                            pricingType = ShippingRateCard.RateTierPricingType.FLAT_RATE_TIER,
                            flatRatePricing = flatRatePricing,
                        ),
                        weightCondition = WeightCondition(minValue = 0f, massUnit = POUNDS),
                    ),
                ),
            ),
            shippingRegions = shippingRegions,
            freeShippingThreshold = freeShippingThreshold,
        )
    }
}
