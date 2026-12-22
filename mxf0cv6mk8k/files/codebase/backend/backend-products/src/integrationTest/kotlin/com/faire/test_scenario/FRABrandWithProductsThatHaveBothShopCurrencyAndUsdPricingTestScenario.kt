package com.faire.test_scenario

import com.faire.address.Country
import com.faire.address.GeoConstraints.EU_GEOCONSTRAINT
import com.faire.address.RetailerRegions.CHE_RETAILER_REGION
import com.faire.address.RetailerRegions.NOR_RETAILER_REGION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.product.ProductBuilder
import com.faire.product.buildEuropePrice
import com.faire.product.buildUkPrice
import com.faire.product.buildUsaPrice
import com.faire.proto.data.Brand
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCustomization
import com.faire.proto.data.ProductCustomizationAdditionalCharge
import com.faire.proto.data.ProductTesterPrice
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.faire.tasks.TestTaskRunner
import com.faire.test.BrandBuilder
import com.faire.users.BrandUserTester
import com.faire.vendor.xe.FakeXeMoneyClient
import com.faire.vendor.xe.SaveDailyCurrencyConversionRatesTask
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit

@TagProductArea(ProductArea.PRODUCTS)
internal class FRABrandWithProductsThatHaveBothShopCurrencyAndUsdPricingTestScenario(
    val brand: Brand,
    val brandUser: BrandUserTester,
    val productWithEURAndUSDPrices: Product,
    val productWithOnlyUSDPrice: Product,
    val productWithOnlyEURPrice: Product,
    val productWithEURAndGBPPrices: Product,
    val productWithEURTesterPrice: Product,
    val productWithEUROnlyCustomization: Product,
) : TestScenario {
    @Singleton
    class Factory @Inject internal constructor(
        private val productBuilderProvider: Provider<ProductBuilder>,
        private val brandBuilderProvider: Provider<BrandBuilder>,
        private val brandUserTesterFactory: BrandUserTester.Factory,
        private val xeMoneyClient: FakeXeMoneyClient,
        private val taskRunner: TestTaskRunner,
    ) : TestScenarioFactory<FRABrandWithProductsThatHaveBothShopCurrencyAndUsdPricingTestScenario>() {
        override fun create(): FRABrandWithProductsThatHaveBothShopCurrencyAndUsdPricingTestScenario {
            xeMoneyClient.setConversionRate(CurrencyUnit.USD, CurrencyUnit.EUR, 0.5.toBigDecimal())
            xeMoneyClient.setConversionRate(CurrencyUnit.EUR, CurrencyUnit.USD, 2.0.toBigDecimal())
            taskRunner.runTask<SaveDailyCurrencyConversionRatesTask>()

            val brand = brandBuilderProvider.get()
                .setBasedIn(Country.FRA)
                .setMinimum(
                    Brand.Minimum(
                        retailerRegion = NOR_RETAILER_REGION,
                        firstOrderMinimum = moneyOf(100_00L, com.faire.proto.currency.CurrencyUnit.EUR),
                        reorderMinimum = moneyOf(50_00L, com.faire.proto.currency.CurrencyUnit.EUR),
                    ),
                )
                .setMinimum(
                    Brand.Minimum(
                        retailerRegion = CHE_RETAILER_REGION,
                        firstOrderMinimum = moneyOf(200_00L, com.faire.proto.currency.CurrencyUnit.EUR),
                        reorderMinimum = moneyOf(150_00L, com.faire.proto.currency.CurrencyUnit.EUR),
                    ),
                )
                .build()
            val brandUser = brandUserTesterFactory.signUp(brandToken = brand.token!!)

            // Product Option prices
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

            // Product Customization prices
            val productWithEUROnlyCustomization = productBuilderProvider.get()
                .setName("Only EUR Customization Product")
                .addProductCustomization(
                    ProductCustomization(
                        additionalCharges = listOf(
                            ProductCustomizationAdditionalCharge(
                                geoConstraint = EU_GEOCONSTRAINT,
                                additionalCharge = moneyOf(10_00, CurrencyUnit.EUR),
                            ),
                        ),
                    ),
                )
                .build(brand)

            // Tester Price products
            val euTesterPrice = ProductTesterPrice(
                geoConstraint = EU_GEOCONSTRAINT,
                testerPrice = moneyOf(10_00, CurrencyUnit.EUR),
            )

            val productWithEURTesterPrice = productBuilderProvider.get()
                .setTesterDraftProduct(brand.token)
                .setTesterPrices(euTesterPrice)
                .setName("EUR-only Tester Price Product")
                .build(brand)

            return FRABrandWithProductsThatHaveBothShopCurrencyAndUsdPricingTestScenario(
                brand = brand,
                brandUser = brandUser,
                productWithEURAndUSDPrices = productWithEURAndUSDPrices,
                productWithOnlyEURPrice = productWithOnlyEURPrice,
                productWithOnlyUSDPrice = productWithOnlyUSDPrice,
                productWithEURAndGBPPrices = productWithEURAndGBPPrices,
                productWithEURTesterPrice = productWithEURTesterPrice,
                productWithEUROnlyCustomization = productWithEUROnlyCustomization,
            )
        }
    }
}
