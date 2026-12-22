package com.faire.catalogs.pricing_parity.mispricing
import com.faire.address.Country
import com.faire.address.PriceGeoConstraints.CAN_PRICE_GEOCONSTRAINT
import com.faire.address.PriceGeoConstraints.USA_PRICE_GEOCONSTRAINT
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.ProductUniverseProductOptionPriceTestHelper
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPriceTable
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceIssueType
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.pricing_parity.mispricing.service.SeedMispricingDataService
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.test_scenario.BrandWithProductTestScenario
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.geo.PriceGeoConstraint
import com.faire.scenario.TestScenarioRunner
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.CAD
import org.joda.money.CurrencyUnit.USD
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import com.faire.proto.currency.CurrencyUnit as ProtoCurrencyUnit

private const val PENDING_PRICE_LOOKBACK_DAYS_DEFAULT = 30

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class SeedMispricingDataServiceTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var testScenarioFactory: BrandWithProductTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var seedMispricingDataService: SeedMispricingDataService

    @Inject
    private lateinit var pricingIssueTestHelper: ProductUniverseProductOptionPriceTestHelper

    @Inject
    private lateinit var dbProductOptionPriceFactory: DbCatalogProductOptionPrice.Factory

    private lateinit var brand: BrandEvent
    private lateinit var product: Product

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        product = testScenario.product
    }

    @Test
    fun `seeds option that has only a shop-currency price`() {
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()

        val response = seedMispricingDataService.buildSeedPreview(brand.token)

        assertThat(response.recordsCreated).isEqualTo(1)
        assertThat(response.productOptionTokens).containsExactly(optionToken.id)
        assertThat(seededOptionTokens()).containsExactly(optionToken)
        with(seededIssueDetails().single()) {
            assertThat(status).isEqualTo(ProductUniverseProductOptionPriceStatus.PENDING)
            assertThat(isEgregious).isFalse()
            assertThat(readyForActionsAt).isEqualTo(clock.currentDateTime())
            assertThat(currency).isEqualTo(USD)
        }
    }

    @Test
    fun `seeds CAD shop-currency brand using CAD retail not USD`() {
        val cadBrand = brandBuilderProvider.get()
            .setBasedIn(Country.CAN)
            .setShopCurrency(ProtoCurrencyUnit.CAD)
            .build()
        val cadProduct = productBuilderProvider.get()
            .setUnitMultiplier(1L)
            .build(cadBrand)
        val optionToken = cadProduct.options.single().token!!.toToken<PRODUCT_OPTION>()
        softDeleteAllPrices(optionToken)
        addPriceToOption(
            optionToken = optionToken,
            priceGeoConstraint = CAN_PRICE_GEOCONSTRAINT,
            wholesalePriceMinor = 12_00L,
            retailPriceMinor = 24_00L,
            currency = CAD,
        )
        addPriceToOption(
            optionToken = optionToken,
            priceGeoConstraint = USA_PRICE_GEOCONSTRAINT,
            wholesalePriceMinor = 10_00L,
            retailPriceMinor = 20_00L,
            currency = USD,
        )

        val response = seedMispricingDataService.buildSeedPreview(cadBrand.token)

        assertThat(response.recordsCreated).isEqualTo(1)
        assertThat(response.productOptionTokens).containsExactly(optionToken.id)
        with(seededIssueDetails(cadBrand.token).single()) {
            assertThat(currency).isEqualTo(CAD)
            assertThat(issueType).isEqualTo(ProductUniverseProductOptionPriceIssueType.OVERPRICED)
            assertThat(referenceMsrpMinor).isEqualTo(12_00L)
        }
    }

    @Test
    fun `defaults to overpriced reference below retail and OVERPRICED issue type`() {
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        val retailMinor = shopCurrencyRetailMinor(optionToken, USD)

        seedMispricingDataService.buildSeedPreview(brand.token)

        with(seededIssueDetails().single()) {
            assertThat(issueType).isEqualTo(ProductUniverseProductOptionPriceIssueType.OVERPRICED)
            assertThat(referenceMsrpMinor).isEqualTo(retailMinor / 2)
            assertThat(currency).isEqualTo(USD)
        }
    }

    @Test
    fun `underpriced mode seeds reference above retail and UNDERPRICED issue type`() {
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        val retailMinor = shopCurrencyRetailMinor(optionToken, USD)

        seedMispricingDataService.buildSeedPreview(
            brandToken = brand.token,
            issueType = ProductUniverseProductOptionPriceIssueType.UNDERPRICED,
        )

        with(seededIssueDetails().single()) {
            assertThat(issueType).isEqualTo(ProductUniverseProductOptionPriceIssueType.UNDERPRICED)
            assertThat(referenceMsrpMinor).isEqualTo(retailMinor * 2)
            assertThat(currency).isEqualTo(USD)
        }
    }

    @Test
    fun `seeds requested status and egregious count`() {
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()

        val response = seedMispricingDataService.buildSeedPreview(
            brandToken = brand.token,
            status = ProductUniverseProductOptionPriceStatus.REJECTED,
            count = 1,
            egregiousCount = 1,
        )

        assertThat(response.recordsCreated).isEqualTo(1)
        assertThat(response.productOptionTokens).containsExactly(optionToken.id)
        with(seededIssueDetails().single()) {
            assertThat(productOptionToken).isEqualTo(optionToken)
            assertThat(status).isEqualTo(ProductUniverseProductOptionPriceStatus.REJECTED)
            assertThat(isEgregious).isTrue()
            assertThat(readyForActionsAt).isEqualTo(clock.currentDateTime())
        }
    }

    @Test
    fun `seeds only requested number of egregious issues`() {
        createAdditionalUsdProducts(2)

        val response = seedMispricingDataService.buildSeedPreview(
            brandToken = brand.token,
            count = 3,
            egregiousCount = 2,
        )

        assertThat(response.recordsCreated).isEqualTo(3)
        val seededIssueDetails = seededIssueDetails()
        assertThat(seededIssueDetails.count { it.isEgregious == true }).isEqualTo(2)
        assertThat(seededIssueDetails.count { it.isEgregious == false }).isEqualTo(1)
    }

    @Test
    fun `seeds requested ready for actions timestamp`() {
        val readyForActionsAt = clock.currentDateTime().plusDays(3)

        val response = seedMispricingDataService.buildSeedPreview(
            brandToken = brand.token,
            readyForActionsAt = readyForActionsAt,
        )

        assertThat(response.recordsCreated).isEqualTo(1)
        assertThat(seededIssueDetails().single().readyForActionsAt).isEqualTo(readyForActionsAt)
    }

    @Test
    fun `seeds a sourceUrl with the expected format`() {
        seedMispricingDataService.buildSeedPreview(brand.token)

        val sourceUrl = seededIssueDetails().single().sourceUrl
        assertThat(sourceUrl).isNotNull()
        assertThat(sourceUrl).startsWith("https://example.com/product/")
    }

    @Test
    fun `seeds rows with AMAZON source when requested`() {
        seedMispricingDataService.buildSeedPreview(
            brandToken = brand.token,
            source = ProductUniverseProductOptionPriceSource.AMAZON,
        )

        assertThat(seededIssueDetails().single().source).isEqualTo(ProductUniverseProductOptionPriceSource.AMAZON)
    }

    @Test
    fun `seeds Amazon sourceUrl with expected format`() {
        seedMispricingDataService.buildSeedPreview(
            brandToken = brand.token,
            source = ProductUniverseProductOptionPriceSource.AMAZON,
        )

        val sourceUrl = seededIssueDetails().single().sourceUrl
        assertThat(sourceUrl).isNotNull()
        assertThat(sourceUrl).startsWith("https://www.amazon.com/dp/B0")
    }

    @Test
    fun `seeds rows with SHOPIFY_INTEGRATION source when requested`() {
        seedMispricingDataService.buildSeedPreview(
            brandToken = brand.token,
            source = ProductUniverseProductOptionPriceSource.SHOPIFY_INTEGRATION,
        )

        with(seededIssueDetails().single()) {
            assertThat(source).isEqualTo(ProductUniverseProductOptionPriceSource.SHOPIFY_INTEGRATION)
            assertThat(sourceUrl).startsWith("https://example.myshopify.com/products/")
        }
    }

    @Test
    fun `seeds requested count of eligible options`() {
        createAdditionalUsdProducts(2)

        val response = seedMispricingDataService.buildSeedPreview(
            brandToken = brand.token,
            count = 2,
        )

        assertThat(response.recordsCreated).isEqualTo(2)
        assertThat(response.productOptionTokens).hasSize(2)
        assertThat(seededOptionTokens()).hasSize(2)
    }

    @Test
    fun `seeds option that has a shop-currency price alongside other currencies`() {
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        addPriceToOption(
            optionToken = optionToken,
            priceGeoConstraint = CAN_PRICE_GEOCONSTRAINT,
            wholesalePriceMinor = 12_00L,
            retailPriceMinor = 24_00L,
            currency = CAD,
        )

        val response = seedMispricingDataService.buildSeedPreview(brand.token)

        assertThat(response.recordsCreated).isEqualTo(1)
        assertThat(response.productOptionTokens).containsExactly(optionToken.id)
        assertThat(seededOptionTokens()).containsExactly(optionToken)
        assertThat(seededIssueDetails().single().currency).isEqualTo(USD)
    }

    @Test
    fun `filters out option whose only active price is not the shop currency`() {
        val cadOnlyProduct = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(1L)
            .build(brand)
        val cadOnlyOptionToken = cadOnlyProduct.options.single().token!!.toToken<PRODUCT_OPTION>()
        softDeleteAllPrices(cadOnlyOptionToken)
        addPriceToOption(
            optionToken = cadOnlyOptionToken,
            priceGeoConstraint = CAN_PRICE_GEOCONSTRAINT,
            wholesalePriceMinor = 12_00L,
            retailPriceMinor = 24_00L,
            currency = CAD,
        )

        val shopCurrencyOptionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()

        val response = seedMispricingDataService.buildSeedPreview(brand.token)

        assertThat(response.recordsCreated).isEqualTo(1)
        assertThat(response.productOptionTokens).containsExactly(shopCurrencyOptionToken.id)
        assertThat(seededOptionTokens()).containsExactly(shopCurrencyOptionToken)
    }

    @Test
    fun `filters out option whose shop-currency price is soft-deleted`() {
        val softDeletedProduct = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(1L)
            .build(brand)
        val softDeletedOptionToken = softDeletedProduct.options.single().token!!.toToken<PRODUCT_OPTION>()
        softDeleteAllPrices(softDeletedOptionToken)

        val shopCurrencyOptionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()

        val response = seedMispricingDataService.buildSeedPreview(brand.token)

        assertThat(response.recordsCreated).isEqualTo(1)
        assertThat(response.productOptionTokens).containsExactly(shopCurrencyOptionToken.id)
        assertThat(seededOptionTokens()).containsExactly(shopCurrencyOptionToken)
    }

    @Test
    fun `skips options with existing issues by default`() {
        val secondProduct = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(1L)
            .build(brand)
        val seededOptionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        val otherOptionToken = secondProduct.options.single().token!!.toToken<PRODUCT_OPTION>()
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            productToken = product.token!!.toToken<PRODUCT>(),
            productOptionTokens = listOf(seededOptionToken),
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
        )

        val response = seedMispricingDataService.buildSeedPreview(
            brandToken = brand.token,
            count = 2,
        )

        assertThat(response.recordsCreated).isEqualTo(1)
        assertThat(response.productOptionTokens).containsExactly(otherOptionToken.id)
    }

    @Test
    fun `still seeds options with existing issues when skip flag is disabled`() {
        createAdditionalUsdProducts(1)
        val seededOptionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            productToken = product.token!!.toToken<PRODUCT>(),
            productOptionTokens = listOf(seededOptionToken),
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
        )

        val response = seedMispricingDataService.buildSeedPreview(
            brandToken = brand.token,
            count = 2,
            skipOptionsWithExistingIssues = false,
        )

        assertThat(response.recordsCreated).isEqualTo(2)
    }

    @Test
    fun `existing issue status criteria only excludes matching statuses`() {
        val secondProduct = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(1L)
            .build(brand)
        val optionWithResolvedIssue = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        val otherOptionToken = secondProduct.options.single().token!!.toToken<PRODUCT_OPTION>()
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            productToken = product.token!!.toToken<PRODUCT>(),
            productOptionTokens = listOf(optionWithResolvedIssue),
            capturedAt = clock.currentDateTime(),
            status = ProductUniverseProductOptionPriceStatus.RESOLVED,
        )

        val response = seedMispricingDataService.buildSeedPreview(
            brandToken = brand.token,
            count = 2,
            existingIssueStatusCriteria = setOf(ProductUniverseProductOptionPriceStatus.PENDING),
        )

        assertThat(response.recordsCreated).isEqualTo(2)
        assertThat(response.productOptionTokens).contains(optionWithResolvedIssue.id, otherOptionToken.id)
    }

    @Test
    fun `issues outside lookback window do not exclude options`() {
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()
        pricingIssueTestHelper.createPricingIssueTokens(
            brandToken = brand.token,
            productToken = product.token!!.toToken<PRODUCT>(),
            productOptionTokens = listOf(optionToken),
            capturedAt = clock.currentDateTime().minusDays(PENDING_PRICE_LOOKBACK_DAYS_DEFAULT + 1),
            status = ProductUniverseProductOptionPriceStatus.PENDING,
        )

        val response = seedMispricingDataService.buildSeedPreview(
            brandToken = brand.token,
            count = 1,
        )

        assertThat(response.recordsCreated).isEqualTo(1)
        assertThat(response.productOptionTokens).containsExactly(optionToken.id)
    }

    private fun addPriceToOption(
        optionToken: Token<PRODUCT_OPTION>,
        priceGeoConstraint: PriceGeoConstraint,
        wholesalePriceMinor: Long,
        retailPriceMinor: Long,
        currency: CurrencyUnit,
    ) {
        transactor.callPrimary { session ->
            val dbOption = ProductOptionQueries.findByToken(session, optionToken)
            dbProductOptionPriceFactory.create(
                session = session,
                dbProductOption = dbOption,
                priceGeoConstraint = priceGeoConstraint,
                wholesalePriceMinor = wholesalePriceMinor,
                retailPriceMinor = retailPriceMinor,
                currency = currency,
            )
        }
    }

    private fun softDeleteAllPrices(optionToken: Token<PRODUCT_OPTION>) {
        transactor.callPrimary { session ->
            val dbOption = ProductOptionQueries.findByToken(session, optionToken)
            dbOption.prices.forEach { it.deleted = true }
        }
    }

    private fun createAdditionalUsdProducts(count: Int) {
        repeat(count) {
            productBuilderProvider.get()
                .setPricesByWholesale(10_00L)
                .setUnitMultiplier(1L)
                .build(brand)
        }
    }

    private fun seededIssueDetails(
        brandToken: Token<BRAND> = brand.token,
    ): List<SeededIssueDetails> {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbCatalogProductUniverseProductOptionPriceTable) { issues ->
                addEq(issues.brandToken, brandToken)
            }.list().map { dbIssue ->
                SeededIssueDetails(
                    productOptionToken = dbIssue.productOptionToken,
                    status = dbIssue.status,
                    isEgregious = dbIssue.isEgregious,
                    readyForActionsAt = dbIssue.readyForActionsAt,
                    sourceUrl = dbIssue.sourceUrl,
                    source = dbIssue.source,
                    issueType = dbIssue.issueType,
                    referenceMsrpMinor = dbIssue.referenceMsrp.amountCents,
                    currency = CurrencyUnit.of(dbIssue.referenceMsrp.currency!!),
                )
            }
        }
    }

    private fun shopCurrencyRetailMinor(
        optionToken: Token<PRODUCT_OPTION>,
        shopCurrency: CurrencyUnit,
    ): Long {
        return transactor.callPrimaryReadOnly { session ->
            ProductOptionQueries.findByToken(session, optionToken).prices
                .single { it.currency == shopCurrency && !it.deleted }
                .retailPriceCents!!
        }
    }

    private fun seededOptionTokens(): List<Token<PRODUCT_OPTION>> {
        return seededIssueDetails().map { it.productOptionToken }
    }
}

private data class SeededIssueDetails(
    val productOptionToken: Token<PRODUCT_OPTION>,
    val status: ProductUniverseProductOptionPriceStatus,
    val isEgregious: Boolean?,
    val readyForActionsAt: DateTime?,
    val sourceUrl: String?,
    val source: ProductUniverseProductOptionPriceSource?,
    val issueType: ProductUniverseProductOptionPriceIssueType,
    val referenceMsrpMinor: Long?,
    val currency: CurrencyUnit,
)
