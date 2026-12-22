package com.faire.catalogs.pricing_parity.mispricing

import com.faire.api.isBadRequest
import com.faire.api.isForbidden
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.getMispricingIssuesStats
import com.faire.catalogs.pricing_parity.mispricing.endpoint.GetMispricingIssuesStatsWebAction
import com.faire.catalogs.settings.PricingResolutionSettings.EGREGIOUS_RESOLUTION_DEADLINE_DAYS
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.catalogs.test.users.AnonymousUserTester
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.pricing.CorePricingResolutionSettings.BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.product.pricing.ListMispricingIssuesFilters.IssueType
import com.faire.proto.geo.GeoConstraint
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.scenario.TestScenarioRunner
import com.faire.settings.SettingsMutator
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class GetMispricingIssuesStatsWebActionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var priceFactory: DbCatalogProductUniverseProductOptionPrice.Factory

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var anonymousUserTesterFactory: AnonymousUserTester.Factory

    private lateinit var brand: BrandEvent
    private lateinit var brandUserTester: BrandUserTester

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        brandUserTester = testScenario.brandUser
        settingsMutator.writeSingleValue(EGREGIOUS_RESOLUTION_DEADLINE_DAYS, EGREGIOUS_RESOLUTION_DEADLINE_DAYS_VALUE)
        settingsMutator.writeSingleValue(BRAND_EGREGIOUS_PRICING_ENFORCEMENT_260525, true)
    }

    @Test
    fun `counts distinct products per editor status`() {
        val required = createProduct()
        val atRisk = createProduct()
        val inReview = createProduct()
        val declined = createProduct()
        val resolved = createProduct()
        createIssue(required, ProductUniverseProductOptionPriceStatus.PENDING, isEgregious = true)
        createIssue(atRisk, ProductUniverseProductOptionPriceStatus.PENDING, isEgregious = false)
        createIssue(inReview, ProductUniverseProductOptionPriceStatus.APPEALED)
        createIssue(declined, ProductUniverseProductOptionPriceStatus.REJECTED)
        createIssue(resolved, ProductUniverseProductOptionPriceStatus.RESOLVED)

        val response = brandUserTester.getMispricingIssuesStats(country = ISO3166Alpha3.USA)

        assertThat(response.requiredProductCount).isEqualTo(1L)
        assertThat(response.atRiskProductCount).isEqualTo(1L)
        assertThat(response.inReviewProductCount).isEqualTo(1L)
        assertThat(response.declinedProductCount).isEqualTo(1L)
        assertThat(response.resolvedProductCount).isEqualTo(1L)
    }

    @Test
    fun `counts an option under the status of its latest issue row`() {
        val product = createProduct()
        createIssue(
            product = product,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            capturedAt = clock.currentDateTime().minusDays(2),
        )
        createIssue(product, ProductUniverseProductOptionPriceStatus.RESOLVED)

        val response = brandUserTester.getMispricingIssuesStats(country = ISO3166Alpha3.USA)

        assertThat(response.atRiskProductCount).isEqualTo(0L)
        assertThat(response.resolvedProductCount).isEqualTo(1L)
    }

    @Test
    fun `counts a product once when several of its options have the same status`() {
        val product = createTwoOptionProduct(
            firstOptionUsdWholesaleCents = 5_00L,
            secondOptionUsdWholesaleCents = 5_00L,
        )
        product.options.forEach { option ->
            createIssue(product = product, status = ProductUniverseProductOptionPriceStatus.PENDING, option = option)
        }

        val response = brandUserTester.getMispricingIssuesStats(country = ISO3166Alpha3.USA)

        assertThat(response.atRiskProductCount).isEqualTo(1L)
    }

    @Test
    fun `ignores a low-margin option that has no issue row`() {
        val product = createTwoOptionProduct(
            firstOptionUsdWholesaleCents = 5_00L,
            secondOptionUsdWholesaleCents = 7_00L,
        )
        createIssue(
            product = product,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            option = product.optionWithUsdWholesaleCents(5_00L),
        )

        val response = brandUserTester.getMispricingIssuesStats(country = ISO3166Alpha3.USA)

        assertThat(response.lowMarginProductCount).isEqualTo(0L)
    }

    @Test
    fun `counts a low-margin option that has an issue row`() {
        val product = createTwoOptionProduct(
            firstOptionUsdWholesaleCents = 5_00L,
            secondOptionUsdWholesaleCents = 7_00L,
        )
        createIssue(
            product = product,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            option = product.optionWithUsdWholesaleCents(7_00L),
        )

        val response = brandUserTester.getMispricingIssuesStats(country = ISO3166Alpha3.USA)

        assertThat(response.lowMarginProductCount).isEqualTo(1L)
    }

    @Test
    fun `counts a product once when several of its listed options have low margins`() {
        val allLowProduct = createTwoOptionProduct(
            firstOptionUsdWholesaleCents = 6_00L,
            secondOptionUsdWholesaleCents = 7_00L,
        )
        allLowProduct.options.forEach { option ->
            createIssue(
                product = allLowProduct,
                status = ProductUniverseProductOptionPriceStatus.PENDING,
                option = option,
            )
        }
        val unlistedLowProduct = createTwoOptionProduct(
            firstOptionUsdWholesaleCents = 5_00L,
            secondOptionUsdWholesaleCents = 7_00L,
        )
        createIssue(
            product = unlistedLowProduct,
            status = ProductUniverseProductOptionPriceStatus.RESOLVED,
            option = unlistedLowProduct.optionWithUsdWholesaleCents(5_00L),
        )

        val response = brandUserTester.getMispricingIssuesStats(country = ISO3166Alpha3.USA)

        assertThat(response.lowMarginProductCount).isEqualTo(1L)
    }

    @Test
    fun `excludes another brand's issues and prices`() {
        val otherBrand = brandBuilderProvider.get().build()
        val otherBrandProduct = createProduct(usdWholesaleCents = 7_00L, productBrand = otherBrand)
        createIssue(
            product = otherBrandProduct,
            status = ProductUniverseProductOptionPriceStatus.PENDING,
            isEgregious = true,
            issueBrand = otherBrand,
        )

        val response = brandUserTester.getMispricingIssuesStats(country = ISO3166Alpha3.USA)

        assertThat(response.requiredProductCount).isEqualTo(0L)
        assertThat(response.atRiskProductCount).isEqualTo(0L)
        assertThat(response.lowMarginProductCount).isEqualTo(0L)
    }

    @Test
    fun `uses the generic threshold when isFoodAndBeverage is absent`() {
        createGenericThresholdProducts()

        val response = brandUserTester.getMispricingIssuesStats(country = ISO3166Alpha3.USA)

        assertThat(response.lowMarginThresholdPercent).isEqualTo(50)
        assertThat(response.lowMarginProductCount).isEqualTo(1L)
    }

    @Test
    fun `uses the generic threshold when isFoodAndBeverage is false`() {
        createGenericThresholdProducts()

        val response = brandUserTester.getMispricingIssuesStats(country = ISO3166Alpha3.USA, isFoodAndBeverage = false)

        assertThat(response.lowMarginThresholdPercent).isEqualTo(50)
        assertThat(response.lowMarginProductCount).isEqualTo(1L)
    }

    @Test
    fun `uses the food and beverage threshold when isFoodAndBeverage is true`() {
        val atThreshold = createProduct(usdWholesaleCents = 6_50L, usdRetailCents = 10_00L)
        val belowThreshold = createProduct(usdWholesaleCents = 6_56L, usdRetailCents = 10_00L)
        createIssue(atThreshold, ProductUniverseProductOptionPriceStatus.PENDING)
        createIssue(belowThreshold, ProductUniverseProductOptionPriceStatus.PENDING)

        val response = brandUserTester.getMispricingIssuesStats(country = ISO3166Alpha3.USA, isFoodAndBeverage = true)

        assertThat(response.lowMarginThresholdPercent).isEqualTo(35)
        assertThat(response.lowMarginProductCount).isEqualTo(1L)
    }

    @Test
    fun `reads saved prices for the requested market`() {
        val product = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .setPrices(
                price(country = ISO3166Alpha3.USA, currency = "USD", wholesaleCents = 4_00L, retailCents = 10_00L),
                price(country = ISO3166Alpha3.CAN, currency = "CAD", wholesaleCents = 7_00L, retailCents = 10_00L),
            )
            .build(brand)
        createIssue(product, ProductUniverseProductOptionPriceStatus.PENDING, currency = "USD")
        createIssue(product, ProductUniverseProductOptionPriceStatus.PENDING, currency = "CAD")

        assertThat(brandUserTester.getMispricingIssuesStats(country = ISO3166Alpha3.USA).lowMarginProductCount)
            .isEqualTo(0L)
        assertThat(brandUserTester.getMispricingIssuesStats(country = ISO3166Alpha3.CAN).lowMarginProductCount)
            .isEqualTo(1L)
    }

    @Test
    fun `requires exactly one of country or countryGroup`() {
        assertThatThrownBy { brandUserTester.getMispricingIssuesStats() }
            .isBadRequest("Exactly one of country or countryGroup is required.")
        assertThatThrownBy {
            brandUserTester.getMispricingIssuesStats(
                country = ISO3166Alpha3.USA,
                countryGroup = CountryGroup.EUROPEAN_UNION,
            )
        }.isBadRequest("Exactly one of country or countryGroup is required.")
    }

    @Test
    fun `rejects a market that has no price region`() {
        assertThatThrownBy { brandUserTester.getMispricingIssuesStats(country = ISO3166Alpha3.JPN) }
            .isBadRequest("country or countryGroup is not a pricing market.")
    }

    @Test
    fun `rejects sessions without a brand`() {
        val anonymousUser = anonymousUserTesterFactory.create()

        assertThatThrownBy {
            anonymousUser.action<GetMispricingIssuesStatsWebAction>().getMispricingIssuesStats(
                country = ISO3166Alpha3.USA,
                countryGroup = null,
                issueType = IssueType.OVERPRICED,
                isFoodAndBeverage = null,
            )
        }.isForbidden()
    }

    private fun createGenericThresholdProducts() {
        val atThreshold = createProduct(usdWholesaleCents = 5_00L, usdRetailCents = 10_00L)
        val belowThreshold = createProduct(usdWholesaleCents = 5_06L, usdRetailCents = 10_00L)
        createProduct(usdWholesaleCents = 7_00L, usdRetailCents = 10_00L)
        createIssue(atThreshold, ProductUniverseProductOptionPriceStatus.RESOLVED)
        createIssue(belowThreshold, ProductUniverseProductOptionPriceStatus.RESOLVED)
    }

    private fun createProduct(
        usdWholesaleCents: Long = 5_00L,
        usdRetailCents: Long = 10_00L,
        productBrand: BrandEvent = brand,
    ): Product = productBuilderProvider.get()
        .setUnitMultiplier(1L)
        .setProductAndOptionPrice(wholesalePriceUsdCents = usdWholesaleCents, retailPriceUsdCents = usdRetailCents)
        .build(productBrand)

    private fun createTwoOptionProduct(
        firstOptionUsdWholesaleCents: Long,
        secondOptionUsdWholesaleCents: Long,
    ): Product = productBuilderProvider.get()
        .setUnitMultiplier(1L)
        .addProductOptionVariant("Size", "S") {
            prices = listOf(usdPrice(wholesaleCents = firstOptionUsdWholesaleCents))
        }
        .addProductOptionVariant("Size", "M") {
            prices = listOf(usdPrice(wholesaleCents = secondOptionUsdWholesaleCents))
        }
        .build(brand)

    private fun Product.optionWithUsdWholesaleCents(wholesaleCents: Long): ProductOption =
        options.single { option ->
            option.prices.any { price ->
                price.wholesalePrice?.currency == "USD" && price.wholesalePrice?.amountCents == wholesaleCents
            }
        }

    private fun usdPrice(wholesaleCents: Long): ProductOption.Price =
        price(country = ISO3166Alpha3.USA, currency = "USD", wholesaleCents = wholesaleCents, retailCents = 10_00L)

    private fun price(country: ISO3166Alpha3, currency: String, wholesaleCents: Long, retailCents: Long): ProductOption.Price =
        ProductOption.Price(
            wholesalePrice = FaireMoney(amountCents = wholesaleCents, currency = currency),
            retailPrice = FaireMoney(amountCents = retailCents, currency = currency),
            geoConstraint = GeoConstraint(country = country),
        )

    private fun createIssue(
        product: Product,
        status: ProductUniverseProductOptionPriceStatus,
        isEgregious: Boolean? = null,
        capturedAt: DateTime = clock.currentDateTime(),
        option: ProductOption = product.options.single(),
        issueBrand: BrandEvent = brand,
        currency: String = "USD",
    ) {
        transactor.callPrimary { session ->
            priceFactory.create(
                session = session,
                productOptionToken = option.token!!.toToken(),
                productToken = product.token!!.toToken(),
                brandToken = issueBrand.token,
                referenceMsrp = FaireMoney(amountCents = 29_99L, currency = currency),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = capturedAt,
                status = status,
                isEgregious = isEgregious,
            )
        }
    }
}

private const val EGREGIOUS_RESOLUTION_DEADLINE_DAYS_VALUE = 10L
