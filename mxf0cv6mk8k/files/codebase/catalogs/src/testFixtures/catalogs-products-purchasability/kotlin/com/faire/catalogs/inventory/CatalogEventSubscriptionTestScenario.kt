package com.faire.catalogs.inventory

import com.faire.brands.BrandEvent
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.product.ProductBuilder
import com.faire.product.name
import com.faire.proto.data.Product
import com.faire.proto.data.ProductVariation
import com.faire.retailers.createEventSubscription
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton

data class CatalogEventSubscriptionTestScenario(
    val shirtProductData: ShirtProductData,
    val bookProductData: BookProductData,
) : TestScenario {

    data class ShirtProductData(
        val brand: BrandEvent,
        val product1: Product,
        val product1SmallOptionToken: Token<PRODUCT_OPTION>,
        val product1MediumOptionToken: Token<PRODUCT_OPTION>,
        val product1LargeOptionToken: Token<PRODUCT_OPTION>,
        val product1XLargeOptionToken: Token<PRODUCT_OPTION>,
        val product2: Product,
        val product2SmallOptionToken: Token<PRODUCT_OPTION>,
        val product2MediumOptionToken: Token<PRODUCT_OPTION>,
    )

    data class BookProductData(
        val brand: BrandEvent,
        val product1: Product,
        val product1OptionToken: Token<PRODUCT_OPTION>,
    )

    @Singleton
    class Factory @Inject internal constructor(
        private val serviceEventFixture: ServiceEventFixture,
        private val productBuilderProvider: Provider<ProductBuilder>,
        private val brandBuilderProvider: Provider<BrandBuilder>,
    ) : TestScenarioFactory<CatalogEventSubscriptionTestScenario>() {

        override fun create(): CatalogEventSubscriptionTestScenario {
            return setupBrandsAndRetailers()
        }

        fun createWithSubscriptions(
            product1SmallOptionCount: Int = 0,
            product1MediumOptionCount: Int = 0,
            product1LargeOptionCount: Int = 0,
            product1XLargeOptionCount: Int = 0,
            product2SmallOptionCount: Int = 0,
            product2MediumOptionCount: Int = 0,
            bookProduct1OptionCount: Int = 0,
        ): CatalogEventSubscriptionTestScenario {
            val scenario = create()

            createNEventSubscriptions(
                scenario.shirtProductData.product1SmallOptionToken,
                n = product1SmallOptionCount,
            )
            createNEventSubscriptions(
                scenario.shirtProductData.product1MediumOptionToken,
                n = product1MediumOptionCount,
            )
            createNEventSubscriptions(
                scenario.shirtProductData.product1LargeOptionToken,
                n = product1LargeOptionCount,
            )
            createNEventSubscriptions(
                scenario.shirtProductData.product1XLargeOptionToken,
                n = product1XLargeOptionCount,
            )
            createNEventSubscriptions(
                scenario.shirtProductData.product2SmallOptionToken,
                n = product2SmallOptionCount,
            )
            createNEventSubscriptions(
                scenario.shirtProductData.product2MediumOptionToken,
                n = product2MediumOptionCount,
            )
            createNEventSubscriptions(
                scenario.bookProductData.product1OptionToken,
                n = bookProduct1OptionCount,
            )

            return scenario
        }

        fun createNEventSubscriptions(
            productOptionToken: Token<PRODUCT_OPTION>,
            n: Int,
            userToken: Token<USER>? = null,
        ) {
            repeat(n) {
                // generate a random user each iter if not provided, otherwise create with the provided user token
                val normalizedUserToken = if (userToken == null) {
                    Token.generate<USER>()
                } else {
                    userToken
                }
                serviceEventFixture.createEventSubscription(
                    recipientIdentifier = normalizedUserToken,
                    eventIdentifier = productOptionToken,
                )
            }
        }

        private fun setupBrandsAndRetailers(): CatalogEventSubscriptionTestScenario {
            // Setup shirt products
            val shirtBrand = brandBuilderProvider.get().build()
            val shirtProduct1 = productBuilderProvider.get()
                .addProductOption(listOf(ProductVariation("size", "small")), "smallSKU1") {
                    availableUnits = -1
                }
                .addProductOption(listOf(ProductVariation("size", "medium")), "mediumSKU1") {
                    availableUnits = -1
                }
                .addProductOption(listOf(ProductVariation("size", "large")), "largeSKU1") {
                    availableUnits = 10
                }
                .addProductOption(listOf(ProductVariation("size", "Xlarge")), "XlargeSKU1") {
                    availableUnits = -1
                }
                .build(shirtBrand)

            val shirtProduct2 = productBuilderProvider.get()
                .addProductOption(listOf(ProductVariation("size", "small")), "smallSKU1") {
                    availableUnits = -1
                }
                .addProductOption(listOf(ProductVariation("size", "medium")), "mediumSKU1") {
                    availableUnits = -1
                }
                .build(shirtBrand)

            val shirtProductData = ShirtProductData(
                brand = shirtBrand,
                product1 = shirtProduct1,
                product2 = shirtProduct2,
                product1SmallOptionToken = shirtProduct1.options
                    .first { productOption -> productOption.name() == "small" }.token!!.toToken(),
                product1MediumOptionToken = shirtProduct1.options
                    .first { productOption -> productOption.name() == "medium" }.token!!.toToken(),
                product1LargeOptionToken = shirtProduct1.options
                    .first { productOption -> productOption.name() == "large" }.token!!.toToken(),
                product1XLargeOptionToken = shirtProduct1.options
                    .first { productOption -> productOption.name() == "Xlarge" }.token!!.toToken(),
                product2SmallOptionToken = shirtProduct2.options
                    .first { productOption -> productOption.name() == "small" }.token!!.toToken(),
                product2MediumOptionToken = shirtProduct2.options
                    .first { productOption -> productOption.name() == "medium" }.token!!.toToken(),
            )

            // Setup book products
            val bookBrand = brandBuilderProvider.get().build()
            val bookProduct1 = productBuilderProvider.get()
                .addProductOption(listOf(ProductVariation("name", "Little Prince")), "bookSKU1") {
                    availableUnits = -1
                }
                .build(bookBrand)

            val bookProductData = BookProductData(
                brand = bookBrand,
                product1 = bookProduct1,
                product1OptionToken = bookProduct1.options.first().token!!.toToken(),
            )

            return CatalogEventSubscriptionTestScenario(
                shirtProductData = shirtProductData,
                bookProductData = bookProductData,
            )
        }
    }
}
