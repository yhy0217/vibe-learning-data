package com.faire.catalogs.brand.actions

import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductDormantStatus
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.products.getRecentlyOosProductOptions
import com.faire.catalogs.products.settings.CatalogsProductsSetting.EXCLUDE_DORMANT_FROM_OOS_NUDGES_260927
import com.faire.catalogs.proto.GetRecentlyOosProductOptionsResponse
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.dataimport.ImportedEntityWriteEnforcer
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.proto.data.Product.State.FOR_SALE
import com.faire.proto.data.ProductVariation
import com.faire.settings.SettingsMutator
import com.faire.test.RunJobs
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.INVENTORY)
internal class GetRecentlyOosProductOptionsActionTest {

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
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var importedEntityWriteEnforcer: ImportedEntityWriteEnforcer

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester

    @BeforeEach
    fun setup() {
        brand = brandBuilderProvider.get().build()
        brandUser = brandUserTesterFactory.signUp(brand)
    }

    @Test
    @RunJobs
    fun `returns most recent OOS product and correct count`() {
        val product1 = createProduct("Product 1")
        val product2 = createProduct("Product 2")
        val product3 = createProduct("Product 3")

        val product1OptionToken = product1.options.single().token!!.toToken<PRODUCT_OPTION>()
        val product2OptionToken = product2.options.single().token!!.toToken<PRODUCT_OPTION>()
        val product3OptionToken = product3.options.single().token!!.toToken<PRODUCT_OPTION>()

        val now = clock.currentDateTime()

        // Make product1 go OOS 10 days ago
        clock.setNow(now.minusDays(10))
        pauseSalesForOption(product1OptionToken)

        // Make product2 go OOS 7 days ago
        clock.setNow(now.minusDays(7))
        pauseSalesForOption(product2OptionToken)

        // Make product3 go OOS 3 days ago (most recent)
        clock.setNow(now.minusDays(3))
        pauseSalesForOption(product3OptionToken)

        // Reset clock to now
        clock.setNow(now)

        val response = brandUser.getRecentlyOosProductOptions()

        // Should return the most recent (product3) and count of 3
        assertThat(response.recentlyOosProductOptionsCount).isEqualTo(3)
        assertThat(response.mostRecentOosProductOption).isNotNull()
        with(response.mostRecentOosProductOption!!) {
            assertThat(productToken).isEqualTo(product3.token)
            assertThat(productName).isEqualTo("Product 3")
            assertThat(productOptionToken).isEqualTo(product3OptionToken.id)
            assertThat(productOptionName).isEqualTo("Red")
            assertThat(lastBecameUnpurchasableAt).isNotNull()
        }
    }

    private fun createProduct(name: String): Product {
        return productBuilderProvider.get()
            .setName(name)
            .addProductOption(
                productVariants = listOf(ProductVariation("Color", "Red")),
            ) {
                lifecycleState(Product.LifecycleState.PUBLISHED)
                state(FOR_SALE)
            }
            .build(brand)
    }

    private fun pauseSalesForOption(optionToken: Token<PRODUCT_OPTION>) {
        transactor.callPrimary { session ->
            val dbOption = ProductOptionQueries.findByToken(session, optionToken)
            dbOption.states.setSalesPaused(clock, backorderedDate = null)
            dbOption.setAvailability(false)
        }
    }

    @Test
    @RunJobs
    fun `excludes dormant-eligible options from both the count and the most recent option`() {
        val dormant = createProduct("Dormant")
        val withoutRow = createProduct("No dormant row")
        val notDormant = createProduct("Not dormant")
        makeRecentlyOos(dormant, daysAgo = 1)
        makeRecentlyOos(withoutRow, daysAgo = 2)
        makeRecentlyOos(notDormant, daysAgo = 3)
        saveDormantStatus(dormant, isDormantEligible = true)
        saveDormantStatus(notDormant, isDormantEligible = false)

        val response = brandUser.getRecentlyOosProductOptions()

        assertThat(response.recentlyOosProductOptionsCount).isEqualTo(2)
        assertThat(response.mostRecentOosProductOption!!.productToken).isEqualTo(withoutRow.token)
    }

    @Test
    @RunJobs
    fun `returns the empty banner when every recently OOS option is dormant-eligible`() {
        val first = createProduct("Dormant 1")
        val second = createProduct("Dormant 2")
        makeRecentlyOos(first, daysAgo = 1)
        makeRecentlyOos(second, daysAgo = 2)
        saveDormantStatus(first, isDormantEligible = true)
        saveDormantStatus(second, isDormantEligible = true)

        assertResponseBannerIsEmpty(brandUser.getRecentlyOosProductOptions())
    }

    @Test
    @RunJobs
    fun `counts dormant-eligible options when the dormant gate is off`() {
        settingsMutator.writeSingleValue(EXCLUDE_DORMANT_FROM_OOS_NUDGES_260927, false)
        val dormant = createProduct("Dormant")
        val withoutRow = createProduct("No dormant row")
        makeRecentlyOos(dormant, daysAgo = 1)
        makeRecentlyOos(withoutRow, daysAgo = 2)
        saveDormantStatus(dormant, isDormantEligible = true)

        val response = brandUser.getRecentlyOosProductOptions()

        assertThat(response.recentlyOosProductOptionsCount).isEqualTo(2)
        assertThat(response.mostRecentOosProductOption!!.productToken).isEqualTo(dormant.token)
    }

    private fun makeRecentlyOos(product: Product, daysAgo: Int) {
        val now = clock.currentDateTime()
        clock.setNow(now.minusDays(daysAgo))
        pauseSalesForOption(product.options.single().token!!.toToken())
        clock.setNow(now)
    }

    private fun saveDormantStatus(product: Product, isDormantEligible: Boolean) {
        importedEntityWriteEnforcer.allowImportedEntityWrites {
            transactor.callPrimary { session ->
                session.save(
                    DbCatalogProductDormantStatus(
                        productToken = product.token!!.toToken<PRODUCT>(),
                        isDormantEligible = isDormantEligible,
                        computedAt = clock.currentDateTime(),
                    ),
                )
            }
        }
    }

    private fun assertResponseBannerIsEmpty(response: GetRecentlyOosProductOptionsResponse) {
        assertThat(response.mostRecentOosProductOption).isNull()
        assertThat(response.recentlyOosProductOptionsCount).isEqualTo(0)
    }
}
