package com.faire.catalogs.products

import com.faire.address.Country
import com.faire.address.GeoConstraints.EU_GEOCONSTRAINT
import com.faire.address.GeoConstraints.GBR_GEOCONSTRAINT
import com.faire.address.GeoConstraints.USA_GEOCONSTRAINT
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.persistence.entities.DbCatalogProductTable
import com.faire.catalogs.product_change_history.FakeProductChangeSourceContext
import com.faire.catalogs.product_change_history.FakeProductChangeSourceContextModule
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.TokenType.PRODUCT
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.isEqualToGBP
import com.faire.core.money.isEqualToUSD
import com.faire.core.money.moneyOf
import com.faire.money.BrandProductsCurrencyChangeEvent
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.product.buildEuropePrice
import com.faire.product.buildUkPrice
import com.faire.product.buildUsaPrice
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductTesterPrice
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.faire.scenario.TestScenarioRunner
import com.faire.test.RunJobs
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.BRAND_ONBOARDING)
internal class CatalogsBrandProductsCurrencyChangeEventConsumerTest {
    @MiskTestModule
    private val module = Modules.override(TestCatalogsAppModule).with(FakeProductChangeSourceContextModule)

    @Inject
    private lateinit var productChangeSourceContext: FakeProductChangeSourceContext

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var brandOnboardingAdminChangeShopCurrencyTestScenario:
        BrandOnboardingAdminChangeShopCurrencyTestScenario.Factory

    @Inject
    private lateinit var transactor: Transactor

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var productWithOnlyEURPrice: Product
    private lateinit var productWithEURAndUSDPrices: Product
    private lateinit var productWithOnlyUSDPrice: Product
    private lateinit var productWithEURAndGBPPrices: Product
    private lateinit var productWithOnlyEURTesterPrice: Product
    private lateinit var productWithOnlyEURCustomizationCharge: Product
    private lateinit var productWithOnlyDeletedEURTesterPrice: Product
    private lateinit var productWithOnlyDeletedEURCustomizationCharge: Product

    @BeforeEach
    fun setup() {
        productChangeSourceContext.reset()
        val scenario = testScenarioRunner.setup(brandOnboardingAdminChangeShopCurrencyTestScenario)
        productWithOnlyEURPrice = scenario.productWithOnlyEURPrice
        productWithOnlyUSDPrice = scenario.productWithOnlyUSDPrice
        productWithEURAndUSDPrices = scenario.productWithEURAndUSDPrices
        productWithEURAndGBPPrices = scenario.productWithEURAndGBPPrices
        productWithOnlyEURTesterPrice = scenario.productWithOnlyEURTesterPrice
        productWithOnlyEURCustomizationCharge = scenario.productWithOnlyEURCustomizationCharge
        productWithOnlyDeletedEURTesterPrice = scenario.productWithOnlyDeletedEURTesterPrice
        productWithOnlyDeletedEURCustomizationCharge = scenario.productWithOnlyDeletedEURCustomizationCharge
        brandUser = scenario.brandUser
        brand = scenario.brand
    }

    @Test
    @RunJobs
    fun `change shop currency to USD converts only prices missing USD`() {
        eventBus.simulatePublish(
            BrandProductsCurrencyChangeEvent(
                brandToken = brand.token,
                targetCurrency = CurrencyUnit.USD,
            ),
        )
        // USD price should have been added
        val productOptionWithOnlyEURPrice = brandUser.getProduct(productWithOnlyEURPrice.token!!).options.single()
        assertThat(productOptionWithOnlyEURPrice.prices).hasSize(2)
        val usaPriceOfOnlyEURPriceProductOption = productOptionWithOnlyEURPrice.prices.firstOrNull {
            it.geoConstraint == USA_GEOCONSTRAINT
        }
        assertThat(usaPriceOfOnlyEURPriceProductOption?.wholesalePrice!!).isEqualToUSD(12_50)
        assertThat(usaPriceOfOnlyEURPriceProductOption.retailPrice!!).isEqualToUSD(25_00)

        // no new prices added
        val productOptionWithOnlyUSDPrice = brandUser.getProduct(productWithOnlyUSDPrice.token!!).options.single()
        assertThat(productOptionWithOnlyUSDPrice.prices).hasSize(1)

        // no new prices added
        val productOptionWithEURAndUSDPrice = brandUser.getProduct(productWithEURAndUSDPrices.token!!).options
            .single()
        assertThat(productOptionWithEURAndUSDPrice.prices).hasSize(2)

        // USD price added since we're switching to USD
        val productOptionWithEURAndGBPPrice = brandUser.getProduct(productWithEURAndGBPPrices.token!!).options
            .single()
        assertThat(productOptionWithEURAndGBPPrice.prices).hasSize(3)
        val usaPriceOfEURAndGBPPriceProductOption = productOptionWithEURAndGBPPrice.prices.firstOrNull {
            it.geoConstraint == USA_GEOCONSTRAINT
        }
        assertThat(usaPriceOfEURAndGBPPriceProductOption?.wholesalePrice!!).isEqualToUSD(12_50)
        assertThat(usaPriceOfOnlyEURPriceProductOption.retailPrice!!).isEqualToUSD(25_00)
    }

    @Test
    @RunJobs
    fun `change shop currency to GBP changes only prices missing GBP`() {
        // change based in and currency to match the new location in GBR
        eventBus.simulatePublish(
            brand.copy(
                basedInCountry = Country.GBR,
            ),
        )

        eventBus.simulatePublish(
            BrandProductsCurrencyChangeEvent(
                brandToken = brand.token,
                targetCurrency = CurrencyUnit.GBP,
            ),
        )

        // GBP price should have been added
        val productOptionWithOnlyEURPrice = brandUser.getProduct(productWithOnlyEURPrice.token!!).options.single()
        assertThat(productOptionWithOnlyEURPrice.prices).hasSize(2)
        val gbrPriceOfOnlyEURPriceProductOption = productOptionWithOnlyEURPrice.prices.firstOrNull {
            it.geoConstraint == GBR_GEOCONSTRAINT
        }
        assertThat(gbrPriceOfOnlyEURPriceProductOption?.wholesalePrice!!).isEqualToGBP(8_70)
        assertThat(gbrPriceOfOnlyEURPriceProductOption.retailPrice!!).isEqualToGBP(17_40)

        // no new prices added
        val productOptionWithOnlyUSDPrice = brandUser.getProduct(productWithOnlyUSDPrice.token!!).options.single()
        assertThat(productOptionWithOnlyUSDPrice.prices).hasSize(1)

        // GBP Prices added
        val productOptionWithEURAndUSDPrice = brandUser.getProduct(productWithEURAndUSDPrices.token!!).options
            .single()
        assertThat(productOptionWithEURAndUSDPrice.prices).hasSize(3)
        val gbrPriceOfEURAndUSDPriceProductOption = productOptionWithEURAndUSDPrice.prices.firstOrNull {
            it.geoConstraint == GBR_GEOCONSTRAINT
        }
        assertThat(gbrPriceOfEURAndUSDPriceProductOption?.wholesalePrice!!).isEqualToGBP(8_70)
        assertThat(gbrPriceOfEURAndUSDPriceProductOption.retailPrice!!).isEqualToGBP(17_40)

        // no new prices added since the target currency is GBP and it already has a GBP price.
        val productOptionWithEURAndGBPPrice = brandUser.getProduct(productWithEURAndGBPPrices.token!!).options
            .single()
        assertThat(productOptionWithEURAndGBPPrice.prices).hasSize(2)
    }

    @Test
    @RunJobs
    fun `change shop currency to GBP changes testers and customizations missing GBP`() {
        // change based in and shop currency to match the new location in GBR
        eventBus.simulatePublish(
            brand.copy(
                basedInCountry = Country.GBR,
            ),
        )
        eventBus.simulatePublish(
            BrandProductsCurrencyChangeEvent(
                brandToken = brand.token,
                targetCurrency = CurrencyUnit.GBP,
            ),
        )

        // GBP tester price should have been added
        val productWithOnlyEURTester = brandUser.getProduct(productWithOnlyEURTesterPrice.token!!)
        assertThat(productWithOnlyEURTester.testerPrices).hasSize(2)
        val gbpTesterPrice = productWithOnlyEURTester.testerPrices.firstOrNull { price ->
            price.geoConstraint == GBR_GEOCONSTRAINT
        }
        assertThat(gbpTesterPrice?.testerPrice).isEqualToGBP(8_70L)

        // GBP customization price should have been added
        val productWithOnlyEURCustomization = brandUser.getProduct(productWithOnlyEURCustomizationCharge.token!!)
        val customization = productWithOnlyEURCustomization.customizations.single()

        assertThat(customization.additionalCharges).hasSize(2)

        val gbpCharge = customization.additionalCharges.firstOrNull { price ->
            price.geoConstraint == GBR_GEOCONSTRAINT
        }
        assertThat(gbpCharge?.additionalCharge).isEqualToGBP(8_70L)
    }

    @Test
    @RunJobs
    fun `change shop currency to GBP doesn't change deleted testers`() {
        // change based in and shop currency to match the new location in GBR
        eventBus.simulatePublish(
            brand.copy(
                basedInCountry = Country.GBR,
            ),
        )
        eventBus.simulatePublish(
            BrandProductsCurrencyChangeEvent(
                brandToken = brand.token,
                targetCurrency = CurrencyUnit.GBP,
            ),
        )

        // Query the database to read soft-deleted tester prices
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = session.createYawnCriteria(DbCatalogProductTable) { product ->
                addEq(product.token, productWithOnlyDeletedEURTesterPrice.token!!.toToken<PRODUCT>())
            }.uniqueResult()!!

            // deleted price should remain unchanged
            val postChangeTester = dbProduct
                .allTesterPrices
                .single() // If the deleted prices are not modified, there should only be one tester price for this product

            assertThat(postChangeTester.deleted).isTrue()
            assertThat(postChangeTester.testerPrice.currency).isEqualTo("EUR")
        }
    }

    @Test
    @RunJobs
    fun `change shop currency to GBP doesn't change deleted customizations`() {
        // change based in and shop currency to match the new location in GBR
        eventBus.simulatePublish(
            brand.copy(
                basedInCountry = Country.GBR,
            ),
        )
        eventBus.simulatePublish(
            BrandProductsCurrencyChangeEvent(
                brandToken = brand.token,
                targetCurrency = CurrencyUnit.GBP,
            ),
        )

        // Query the database to read soft-deleted charges
        transactor.callPrimaryReadOnly { session ->
            val dbProduct = session.createYawnCriteria(DbCatalogProductTable) { product ->
                addEq(product.token, productWithOnlyDeletedEURCustomizationCharge.token!!.toToken<PRODUCT>())
            }.uniqueResult()!!

            // deleted charge should remain unchanged
            val postChangeCharge = dbProduct
                .getCustomizationsIncludingInactive()
                .single()
                .allAdditionalChargeAmounts
                .single() // If the deleted charges are not modified, there should only be one charge for this product

            assertThat(postChangeCharge.deleted).isTrue()
            assertThat(postChangeCharge.chargeAmount.currency).isEqualTo("EUR")
        }
    }

    @Test
    @RunJobs
    fun `change shop currency converts from the provided source currency when the brand already has the target currency`() {
        eventBus.simulatePublish(
            brand.copy(
                basedInCountry = Country.GBR,
                shopCurrency = CurrencyUnit.GBP.name,
            ),
        )

        eventBus.simulatePublish(
            BrandProductsCurrencyChangeEvent(
                brandToken = brand.token,
                targetCurrency = CurrencyUnit.GBP,
                sourceCurrency = CurrencyUnit.EUR,
            ),
        )

        val productOptionWithOnlyEURPrice = brandUser.getProduct(productWithOnlyEURPrice.token!!).options.single()
        assertThat(productOptionWithOnlyEURPrice.prices).hasSize(2)
        val gbrPriceOfOnlyEURPriceProductOption = productOptionWithOnlyEURPrice.prices.firstOrNull {
            it.geoConstraint == GBR_GEOCONSTRAINT
        }
        assertThat(gbrPriceOfOnlyEURPriceProductOption?.wholesalePrice!!).isEqualToGBP(8_70)
        assertThat(gbrPriceOfOnlyEURPriceProductOption.retailPrice!!).isEqualToGBP(17_40)

        val gbpTesterPrice = brandUser.getProduct(productWithOnlyEURTesterPrice.token!!).testerPrices.firstOrNull {
            it.geoConstraint == GBR_GEOCONSTRAINT
        }
        assertThat(gbpTesterPrice?.testerPrice).isEqualToGBP(8_70L)

        val gbpCharge = brandUser.getProduct(productWithOnlyEURCustomizationCharge.token!!)
            .customizations
            .single()
            .additionalCharges
            .firstOrNull { it.geoConstraint == GBR_GEOCONSTRAINT }
        assertThat(gbpCharge?.additionalCharge).isEqualToGBP(8_70L)
    }

    @Test
    @RunJobs
    fun `change shop currency sets the change source to BRAND_SHOP_CURRENCY_CHANGED_SOURCE`() {
        productChangeSourceContext.reset()

        eventBus.simulatePublish(
            BrandProductsCurrencyChangeEvent(
                brandToken = brand.token,
                targetCurrency = CurrencyUnit.USD,
            ),
        )

        assertThat(productChangeSourceContext.changeSourcesSet).containsExactly(
            ProductCreationSource.BRAND_SHOP_CURRENCY_CHANGED_SOURCE,
            null, // cleaned after currency change
        )
    }

    private data class BrandOnboardingAdminChangeShopCurrencyTestScenario(
        val brand: BrandEvent,
        val brandUser: BrandUserTester,
        val productWithEURAndUSDPrices: Product,
        val productWithOnlyUSDPrice: Product,
        val productWithOnlyEURPrice: Product,
        val productWithEURAndGBPPrices: Product,
        val productWithOnlyEURTesterPrice: Product,
        val productWithOnlyEURCustomizationCharge: Product,
        val productWithOnlyDeletedEURTesterPrice: Product,
        val productWithOnlyDeletedEURCustomizationCharge: Product,
    ) : TestScenario {
        @Singleton
        class Factory @Inject internal constructor(
            private val productBuilderProvider: Provider<ProductBuilder>,
            private val brandBuilderProvider: Provider<BrandBuilder>,
            private val brandUserTesterFactory: BrandUserTester.Factory,
        ) : TestScenarioFactory<BrandOnboardingAdminChangeShopCurrencyTestScenario>() {
            override fun create(): BrandOnboardingAdminChangeShopCurrencyTestScenario {
                val brand = brandBuilderProvider.get()
                    .setBasedIn(Country.FRA)
                    .setShopCurrency(CurrencyUnit.EUR)
                    .build()
                val brandUser = brandUserTesterFactory.signUp(brand = brand)

                val productWithOnlyEURPrice = productBuilderProvider.get()
                    .setName("Only EUR Product")
                    .setPrices(
                        listOf(
                            buildEuropePrice(wholesalePriceMinor = 10_00),
                        ),
                    )
                    .build(brand)

                val productWithEURAndUSDPrices = productBuilderProvider.get()
                    .setName("EUR and USD Product")
                    .setPrices(
                        listOf(
                            buildEuropePrice(wholesalePriceMinor = 10_00),
                            buildUsaPrice(wholesalePriceMinor = 10_00),
                        ),
                    )
                    .build(brand)

                val productWithOnlyUSDPrice = productBuilderProvider.get()
                    .setName("Only USD Product")
                    .setPrices(
                        listOf(
                            buildUsaPrice(wholesalePriceMinor = 10_00),
                        ),
                    )
                    .build(brand)

                val productWithEURAndGBPPrices = productBuilderProvider.get()
                    .setName("EUR and GBP Product")
                    .setPrices(
                        listOf(
                            buildEuropePrice(wholesalePriceMinor = 10_00),
                            buildUkPrice(wholesalePriceMinor = 10_00),
                        ),
                    )
                    .build(brand)

                // Tester Price products
                val eurTesterPrice = ProductTesterPrice(
                    geoConstraint = EU_GEOCONSTRAINT,
                    testerPrice = moneyOf(10_00, CurrencyUnit.EUR),
                )

                val productWithOnlyEURTesterPrice = productBuilderProvider.get()
                    .setProductOptions(
                        listOf(
                            ProductOption(
                                hasTesters = true,
                            ),
                        ),
                    )
                    .setName("EUR-only Tester Price Product")
                    .setTesterPrices(eurTesterPrice)
                    .build(brand)

                val productWithOnlyDeletedEURTesterPrice = productBuilderProvider.get()
                    .setProductOptions(
                        listOf(
                            ProductOption(
                                hasTesters = true,
                            ),
                        ),
                    )
                    .setName("EUR-only Deleted Tester Price Product")
                    .setTesterPrices(eurTesterPrice)
                    .build(brand)

                brandUser.updateProduct(
                    productWithOnlyDeletedEURTesterPrice.copy(
                        testerPrices = listOf(),
                        options = productWithOnlyDeletedEURTesterPrice.options.map { it.copy(hasTesters = false) },
                    ),
                )

                // Customization charge products
                val euCustomizationCharge = ProductCustomizationAdditionalCharge(
                    geoConstraint = EU_GEOCONSTRAINT,
                    additionalCharge = moneyOf(10_00, CurrencyUnit.EUR),
                )

                val productWithOnlyEURCustomizationCharge = productBuilderProvider.get()
                    .setName("EUR-only Customization Charge Product")
                    .addProductCustomization(
                        ProductCustomization(
                            additionalCharges = listOf(euCustomizationCharge),
                        ),
                    )
                    .build(brand)

                val productWithOnlyDeletedEURCustomizationCharge = productBuilderProvider.get()
                    .setName("EUR-only Deleted Customization Charge Product")
                    .addProductCustomization(
                        ProductCustomization(
                            additionalCharges = listOf(euCustomizationCharge),
                        ),
                    )
                    .build(brand)

                val customizationToken = productWithOnlyDeletedEURCustomizationCharge.customizations.single().token

                brandUser.updateProduct(
                    productWithOnlyDeletedEURCustomizationCharge.copy(
                        customizations = listOf(
                            ProductCustomization(
                                token = customizationToken,
                                additionalCharges = listOf(),
                            ),
                        ),
                    ),
                )

                return BrandOnboardingAdminChangeShopCurrencyTestScenario(
                    brand = brand,
                    brandUser = brandUser,
                    productWithEURAndUSDPrices = productWithEURAndUSDPrices,
                    productWithOnlyEURPrice = productWithOnlyEURPrice,
                    productWithOnlyUSDPrice = productWithOnlyUSDPrice,
                    productWithEURAndGBPPrices = productWithEURAndGBPPrices,
                    productWithOnlyEURTesterPrice = productWithOnlyEURTesterPrice,
                    productWithOnlyEURCustomizationCharge = productWithOnlyEURCustomizationCharge,
                    productWithOnlyDeletedEURTesterPrice = productWithOnlyDeletedEURTesterPrice,
                    productWithOnlyDeletedEURCustomizationCharge = productWithOnlyDeletedEURCustomizationCharge,
                )
            }
        }
    }
}
