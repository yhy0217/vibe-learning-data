package com.faire.catalogs.pricing_parity.mispricing

import com.faire.api.isBadRequest
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.pricing_parity.listMispricingIssues
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.CountryGroup
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.Product
import com.faire.proto.data.product.pricing.ListMispricingIssuesResponse
import com.faire.proto.iso3166.ISO3166Alpha3
import com.faire.scenario.TestScenarioRunner
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val USD = "USD"
private const val EUR = "EUR"

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class ListMispricingIssuesMarketFilterActionTest {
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

    private lateinit var brand: BrandEvent
    private lateinit var brandUserTester: BrandUserTester

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        brandUserTester = testScenario.brandUser
    }

    @Test
    fun `market filter returns only that market's options for a product with issues in two markets`() {
        val product = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(1L)
            .addVariations("Size", "S", "M")
            .build(brand)
        val optionTokens = product.options.map { it.token!! }
        val usdOption = optionTokens.first()
        val eurOption = optionTokens.last()
        createIssue(product, usdOption, USD)
        createIssue(product, eurOption, EUR)

        val unfiltered = brandUserTester.listMispricingIssues()
        val euOnly = brandUserTester.listMispricingIssues(countryGroup = CountryGroup.EUROPEAN_UNION)
        val franceOnly = brandUserTester.listMispricingIssues(country = ISO3166Alpha3.FRA)

        assertThat(unfiltered.optionTokens()).containsExactlyInAnyOrder(usdOption, eurOption)
        assertThat(euOnly.optionTokens()).containsExactly(eurOption)
        assertThat(euOnly.totalProductCount).isEqualTo(1)
        assertThat(franceOnly.optionTokens()).containsExactly(eurOption)
    }

    @Test
    fun `rejects request with both country and countryGroup`() {
        assertThatThrownBy {
            brandUserTester.listMispricingIssues(
                country = ISO3166Alpha3.USA,
                countryGroup = CountryGroup.EUROPEAN_UNION,
            )
        }.isBadRequest("At most one of country or countryGroup may be provided.")
    }

    @Test
    fun `rejects request for a market with no pricing currency`() {
        assertThatThrownBy {
            brandUserTester.listMispricingIssues(country = ISO3166Alpha3.JPN)
        }.isBadRequest("country or countryGroup is not a pricing market.")
    }

    private fun createIssue(product: Product, productOptionToken: String, currency: String) {
        transactor.callPrimary { session ->
            priceFactory.create(
                session = session,
                productOptionToken = productOptionToken.toToken<PRODUCT_OPTION>(),
                productToken = product.token!!.toToken<PRODUCT>(),
                brandToken = brand.token,
                referenceMsrp = FaireMoney(amountCents = 2999L, currency = currency),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = clock.currentDateTime(),
                status = ProductUniverseProductOptionPriceStatus.PENDING,
            )
        }
    }

    private fun ListMispricingIssuesResponse.optionTokens(): List<String?> =
        productsWithMispricingIssues.flatMap { it.productOptionsWithMispricingIssue }
            .map { it.productOption!!.token }
}
