package com.faire.products.inventory

import com.faire.address.GeoConstraints
import com.faire.catalogs.products.inventory.AvailableInventoryChangeEvent
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.product.ProductBuilder
import com.faire.product.getOption
import com.faire.product.getProduct
import com.faire.proto.currency.CurrencyUnit
import com.faire.proto.data.Brand
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.faire.test.RunJobs
import com.faire.test_scenario.BrandWithProductTestScenario
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.INVENTORY)
internal data class BrandWithInventoryProductTestScenario(
    val retailerUser: RetailerUserTester,
    val brand: Brand,
    val brandUser: BrandUserTester,
    val product: Product,
    val availableProductOption: ProductOption,
    val unavailableProductOption: ProductOption,
    val oversoldProductOption: ProductOption,
) : TestScenario {
    val optionTokens = setOf(availableProductOption, unavailableProductOption, oversoldProductOption)
        .mapToSet { it.token!!.toToken<PRODUCT_OPTION>() }

    @Singleton
    class Factory @Inject internal constructor(
        private val brandWithProductTestScenarioFactory: BrandWithProductTestScenario.Factory,
        private val retailerUserTesterFactory: RetailerUserTester.Factory,
        private val productBuilderProvider: Provider<ProductBuilder>,
        private val eventBus: TestEventBus,
    ) : TestScenarioFactory<BrandWithInventoryProductTestScenario>() {
        @RunJobs
        override fun create(): BrandWithInventoryProductTestScenario {
            val baseScenario = composeWith(brandWithProductTestScenarioFactory)

            val brand = baseScenario.brand
            val brandUser = baseScenario.brandUser

            val builderProduct = productBuilderProvider.get()
                .addProductOptions(
                    ProductOption(
                        unitMultiplier = 1L,
                        variations = listOf(ProductVariation(VARIATION_NAME_AVAILABILITY, "available")),
                        prices = listOf(
                            ProductOption.Price(
                                geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                                wholesalePrice = moneyOf(10_00L, CurrencyUnit.USD),
                                retailPrice = moneyOf(20_00L, CurrencyUnit.USD),
                            ),
                        ),
                        availableUnits = 10L,
                    ),
                    ProductOption(
                        unitMultiplier = 2L,
                        variations = listOf(ProductVariation(VARIATION_NAME_AVAILABILITY, "unavailable")),
                        prices = listOf(
                            ProductOption.Price(
                                geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                                wholesalePrice = moneyOf(20_00L, CurrencyUnit.USD),
                                retailPrice = moneyOf(40_00L, CurrencyUnit.USD),
                            ),
                        ),
                        availableUnits = null,
                    ),
                    ProductOption(
                        variations = listOf(ProductVariation(VARIATION_NAME_AVAILABILITY, "oversold")),
                        unitMultiplier = 3L,
                        prices = listOf(
                            ProductOption.Price(
                                geoConstraint = GeoConstraints.USA_GEOCONSTRAINT,
                                wholesalePrice = moneyOf(40_00L, CurrencyUnit.USD),
                                retailPrice = moneyOf(80_00L, CurrencyUnit.USD),
                            ),
                        ),
                        availableUnits = -10L,
                    ),
                )
                .build(brand)

            val product = brandUser.getProduct(builderProduct.token!!)

            val availableProductOption = product.getOption(listOf(VARIATION_NAME_AVAILABILITY to "available"))
            val unavailableProductOption = product.getOption(listOf(VARIATION_NAME_AVAILABILITY to "unavailable"))
            val oversoldProductOption = product.getOption(listOf(VARIATION_NAME_AVAILABILITY to "oversold"))

            val retailerUser = retailerUserTesterFactory.signUp()

            eventBus.clearEvents<AvailableInventoryChangeEvent>()

            return BrandWithInventoryProductTestScenario(
                retailerUser = retailerUser,
                brand = brand,
                brandUser = brandUser,
                product = product,
                availableProductOption = availableProductOption,
                unavailableProductOption = unavailableProductOption,
                oversoldProductOption = oversoldProductOption,
            )
        }
    }

    companion object {
        const val VARIATION_NAME_AVAILABILITY = "availability"
    }
}
