package com.faire.catalogs.tax

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.tax.DbCatalogProductOptionTaxProfile
import com.faire.catalogs.products.createProductTaxProfile
import com.faire.catalogs.products.tax.ProductOptionTaxProfileEvent
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.ReducedTaxRate
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.test.RunJobs
import com.google.common.hash.HashCode
import com.google.common.hash.Hashing
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.PRODUCTS_API)
internal class ProductOptionTaxProfileEventEmissionTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var productOptionTaxProfileFactory: DbCatalogProductOptionTaxProfile.Factory

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    @RunJobs
    fun `create product option tax profile emits replication event`() {
        val product = productBuilderProvider.get().build(brand)
        val optionToken = product.options.single().token!!

        val expectedReducedRates = listOf(ReducedTaxRate.AUT_10_VAT, ReducedTaxRate.BEL_0_VAT)
        val reducedRatesString = Hashing.sha256().hashString(
            expectedReducedRates.sorted().joinToString(";"),
            Charsets.UTF_8,
        ).toString()
        // tax profiles are always replicated even if catalogs is source of truth for products.
        serviceEventFixture.createProductTaxProfile(
            reducedRatesHash = reducedRatesString,
            reducedRates = expectedReducedRates,
        )

        // directly create the entity since catalogs does not yet have plumbing to create it.
        transactor.callPrimary { session ->
            productOptionTaxProfileFactory.create(
                session = session,
                dbProductOption = ProductOptionQueries.findByToken(session, optionToken),
                reduceRatesSha256Hash = HashCode.fromString(reducedRatesString).asBytes(),
            )
        }

        with(eventBus.takeEvents<ProductOptionTaxProfileEvent>().single()) {
            assertThat(productOptionToken).isEqualTo(optionToken.toToken<PRODUCT_OPTION>())
            assertThat(brandToken).isEqualTo(brand.token)
            assertThat(reducedRatesSha256Hash).isEqualTo(reducedRatesString)
        }
    }
}
