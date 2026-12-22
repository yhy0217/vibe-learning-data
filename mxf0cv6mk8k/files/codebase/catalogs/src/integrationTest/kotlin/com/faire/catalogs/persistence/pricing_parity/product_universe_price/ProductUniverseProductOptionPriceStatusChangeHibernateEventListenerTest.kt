package com.faire.catalogs.persistence.pricing_parity.product_universe_price

import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionPriceTable
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPriceTable
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.products.submitBatchProductUpdate
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.product.addOrUpdatePrice
import com.faire.product.buildUsaPrice
import com.faire.product.updateSingleOption
import com.faire.proto.data.FaireMoney
import com.faire.proto.data.ProductOption
import com.faire.proto.product.SubmitProductBatchUpdateRequest
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.money.CurrencyUnit
import org.joda.money.CurrencyUnit.USD
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val REFERENCE_MSRP_CENTS = 60_00L

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRICING_PARITY)
internal class ProductUniverseProductOptionPriceStatusChangeHibernateEventListenerTest {

    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var factory: DbCatalogProductUniverseProductOptionPrice.Factory

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    @RunJobs
    fun `updating retail price to within tolerance via single product update resolves pending rows`() {
        val product = productBuilderProvider.get().build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()

        createPricingIssue(optionToken, productToken, referenceMsrpCents = REFERENCE_MSRP_CENTS)

        brandUser.updateProduct(
            product.updateSingleOption {
                addOrUpdatePrice(buildUsaPrice(wholesalePriceMinor = 30_00L, retailPriceMinor = REFERENCE_MSRP_CENTS))
            },
        )

        assertStatus(optionToken, ProductUniverseProductOptionPriceStatus.RESOLVED)
    }

    @Test
    @RunJobs
    fun `updating retail price to outside tolerance via single product update leaves pending rows unresolved`() {
        val product = productBuilderProvider.get().build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()

        createPricingIssue(optionToken, productToken, referenceMsrpCents = REFERENCE_MSRP_CENTS)

        // Set retail price far from referenceMsrp (100% off — clearly out of tolerance)
        brandUser.updateProduct(
            product.updateSingleOption {
                addOrUpdatePrice(buildUsaPrice(wholesalePriceMinor = 30_00L, retailPriceMinor = REFERENCE_MSRP_CENTS * 2))
            },
        )

        assertStatus(optionToken, ProductUniverseProductOptionPriceStatus.PENDING)
    }

    @Test
    @RunJobs
    fun `updating retail price to outside tolerance via single product update reopens resolved rows`() {
        val product = productBuilderProvider.get().build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()

        createPricingIssue(
            optionToken = optionToken,
            productToken = productToken,
            referenceMsrpCents = REFERENCE_MSRP_CENTS,
            status = ProductUniverseProductOptionPriceStatus.RESOLVED,
            isEgregious = true,
        )

        brandUser.updateProduct(
            product.updateSingleOption {
                addOrUpdatePrice(buildUsaPrice(wholesalePriceMinor = 30_00L, retailPriceMinor = REFERENCE_MSRP_CENTS * 2))
            },
        )

        assertStatus(optionToken, ProductUniverseProductOptionPriceStatus.PENDING)
    }

    @Test
    @RunJobs
    fun `updating retail price to within tolerance via batch update resolves pending rows`() {
        val product = productBuilderProvider.get().build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()

        createPricingIssue(optionToken, productToken, referenceMsrpCents = REFERENCE_MSRP_CENTS)

        brandUser.submitBatchProductUpdate(
            SubmitProductBatchUpdateRequest.ProductUpdate(
                token = product.token,
                options = listOf(
                    SubmitProductBatchUpdateRequest.ProductOptionUpdate(
                        token = product.options.single().token,
                        prices = listOf(
                            ProductOption.Price(
                                wholesalePrice = moneyOf(30_00L, USD),
                                retailPrice = moneyOf(REFERENCE_MSRP_CENTS, USD),
                                geoConstraint = USA_GEOCONSTRAINT,
                            ),
                        ),
                        patchPrices = true,
                    ),
                ),
            ),
        )

        assertStatus(optionToken, ProductUniverseProductOptionPriceStatus.RESOLVED)
    }

    @Test
    @RunJobs
    fun `currency-only change triggers resolution of matching pending row`() {
        val product = productBuilderProvider.get().build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()

        // Establish a USD price at REFERENCE_MSRP_CENTS
        brandUser.updateProduct(
            product.updateSingleOption {
                addOrUpdatePrice(buildUsaPrice(wholesalePriceMinor = REFERENCE_MSRP_CENTS / 2, retailPriceMinor = REFERENCE_MSRP_CENTS))
            },
        )

        // Create a EUR pending row — the USD price above should not resolve it
        createPricingIssue(optionToken, productToken, referenceMsrpCents = REFERENCE_MSRP_CENTS, currency = "EUR")

        // Change only the currency (USD → EUR), keeping retailPriceCents unchanged at REFERENCE_MSRP_CENTS
        transactor.callPrimary { session ->
            val priceRow = session.createYawnCriteria(DbCatalogProductOptionPriceTable) { table ->
                addEq(table.productOption, optionToken)
                addEq(table.currency, USD)
            }.uniqueResult()!!
            priceRow.updateAndActivate(
                wholesalePriceMinor = REFERENCE_MSRP_CENTS / 2,
                retailPriceMinor = REFERENCE_MSRP_CENTS,
                currency = CurrencyUnit.EUR,
            )
            session.update(priceRow)
        }

        assertStatus(optionToken, ProductUniverseProductOptionPriceStatus.RESOLVED)
    }

    @Test
    @RunJobs
    fun `does not resolve pending row when currencies differ`() {
        val product = productBuilderProvider.get().build(brand)
        val productToken = product.token!!.toToken<PRODUCT>()
        val optionToken = product.options.single().token!!.toToken<PRODUCT_OPTION>()

        // Pending row is in EUR, product price is in USD
        createPricingIssue(
            optionToken = optionToken,
            productToken = productToken,
            referenceMsrpCents = REFERENCE_MSRP_CENTS,
            currency = "EUR",
        )

        brandUser.updateProduct(
            product.updateSingleOption {
                addOrUpdatePrice(buildUsaPrice(wholesalePriceMinor = 30_00L, retailPriceMinor = REFERENCE_MSRP_CENTS))
            },
        )

        assertStatus(optionToken, ProductUniverseProductOptionPriceStatus.PENDING)
    }

    private fun createPricingIssue(
        optionToken: Token<PRODUCT_OPTION>,
        productToken: Token<PRODUCT>,
        referenceMsrpCents: Long,
        currency: String = "USD",
        status: ProductUniverseProductOptionPriceStatus = ProductUniverseProductOptionPriceStatus.PENDING,
        isEgregious: Boolean? = null,
    ) {
        transactor.callPrimary { session ->
            factory.create(
                session = session,
                productOptionToken = optionToken,
                productToken = productToken,
                brandToken = brand.token,
                referenceMsrp = FaireMoney(amountCents = referenceMsrpCents, currency = currency),
                source = ProductUniverseProductOptionPriceSource.BRAND_WEBSITE,
                pageOptionToken = null,
                canonicalCrawlToken = null,
                capturedAt = clock.currentDateTime(),
                status = status,
                isEgregious = isEgregious,
                readyForActionsAt = if (isEgregious == true) clock.currentDateTime() else null,
            )
        }
    }

    private fun assertStatus(
        optionToken: Token<PRODUCT_OPTION>,
        expectedStatus: ProductUniverseProductOptionPriceStatus,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val row = session.createYawnCriteria(DbCatalogProductUniverseProductOptionPriceTable) { table ->
                addEq(table.productOptionToken, optionToken)
            }.uniqueResult()!!
            assertThat(row.status).isEqualTo(expectedStatus)
        }
    }
}
