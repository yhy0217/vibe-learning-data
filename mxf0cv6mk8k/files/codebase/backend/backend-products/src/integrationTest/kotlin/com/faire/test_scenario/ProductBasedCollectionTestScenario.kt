package com.faire.test_scenario

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.images.uploadImage
import com.faire.product.ProductBuilder
import com.faire.product.buildEuropePrice
import com.faire.product.buildUsaPrice
import com.faire.proto.data.Brand
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductVariation
import com.faire.proto.data.UserRole
import com.faire.scenario.NestingTestScenarioFactory
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory.RunJobConfiguration
import com.faire.scenario.TestScenarioRunner
import com.faire.test.BrandBuilder
import com.faire.users.AdminUserTester
import com.faire.users.BrandUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.CORE_COLLECTIONS)
internal class ProductBasedCollectionTestScenario private constructor(
    val namBrandsScenario: NAMBrandsWithAndWithoutTopShopBrandProgramCycleTestScenario,
    val testProduct1: Product,
    val testProduct2: Product,
    val testProduct3: Product,
    val testProduct4: Product,
    val preorderProduct: Product,
    val testBrand1: Brand,
    val brandUser1: BrandUserTester,
    val brandUser2: BrandUserTester,
    val topShopBrandUser: BrandUserTester,
    val thumbnailImage1: Image,
    val thumbnailImage2: Image,
    val adminUser: AdminUserTester,
) : TestScenario {

    @Singleton
    internal class Factory @Inject constructor(
        private val brandBuilderProvider: Provider<BrandBuilder>,
        private val productBuilderProvider: Provider<ProductBuilder>,
        private val brandUserTesterFactory: BrandUserTester.Factory,
        private val adminUserTesterFactory: AdminUserTester.Factory,
        private val clock: TestClock,
        testScenarioRunner: TestScenarioRunner,
        namBrandsScenarioFactory: NAMBrandsWithAndWithoutTopShopBrandProgramCycleTestScenario.Factory,
    ) : NestingTestScenarioFactory<ProductBasedCollectionTestScenario, NAMBrandsWithAndWithoutTopShopBrandProgramCycleTestScenario>(
        testScenarioRunner,
        namBrandsScenarioFactory,
    ) {
        override fun create(
            innerScenario: NAMBrandsWithAndWithoutTopShopBrandProgramCycleTestScenario,
        ): ProductBasedCollectionTestScenario {
            val topShopBrand = innerScenario.topBrands[0]
            val topShopBrandUser = innerScenario.topBrandUsers[0]

            val testBrand1 = brandBuilderProvider.get()
                .setName("Test Brand")
                .build()
            val testBrand2 = brandBuilderProvider.get()
                .setName("Test Brand 2")
                .build()
            val brandUser1 = brandUserTesterFactory.signUp(brandToken = testBrand1.token!!)
            val brandUser2 = brandUserTesterFactory.signUp(brandToken = testBrand2.token!!)

            val thumbnailImage1 = brandUser1.uploadImage()
            val thumbnailImage2 = brandUser2.uploadImage()

            val testProduct1 = productBuilderProvider.get()
                .setName("Test Product 1")
                .addVariations("Size", "S", "M")
                .setPricesByWholesale(2000)
                .build(testBrand1)

            val testProduct2 = productBuilderProvider.get()
                .setName("Test Product 2")
                .addVariations("Size", "S", "M")
                .build(testBrand1)

            val testProduct3 = productBuilderProvider.get()
                .setName("Test Product 3")
                .addVariations("Size", "M", "L")
                .build(topShopBrand)

            val testProduct4 = productBuilderProvider.get()
                .setName("Test Product 4")
                .addProductOption(
                    productVariants = listOf(
                        ProductVariation("size", "S"),
                    ),
                    brandCode = "small-sku",
                ) {
                    prices(
                        listOf(
                            buildUsaPrice(wholesalePriceMinor = 10_00),
                            buildEuropePrice(wholesalePriceMinor = 7_50),
                        ),
                    )
                }
                .addProductOption(
                    productVariants = listOf(
                        ProductVariation("size", "M"),
                    ),
                    brandCode = "medium-sku",
                ) {
                    prices(
                        listOf(
                            buildUsaPrice(wholesalePriceMinor = 15_00),
                            buildEuropePrice(wholesalePriceMinor = 12_50),
                        ),
                    )
                }
                .addProductOption(
                    productVariants = listOf(
                        ProductVariation("size", "L"),
                    ),
                    brandCode = "large-sku",
                ) {
                    prices(
                        listOf(
                            buildUsaPrice(wholesalePriceMinor = 20_00),
                            buildEuropePrice(wholesalePriceMinor = 17_50),
                        ),
                    )
                }
                .build(testBrand1)

            val preorderProduct = productBuilderProvider.get()
                .setName("Preorderable Product")
                .setUnitMultiplier(1L)
                .setPerStyleMinOrderQuantity(12L)
                .withVariations(
                    listOf(
                        ProductVariation("size", "small"),
                        ProductVariation("size", "large"),
                    ),
                )
                .setPricesByWholesale(4000)
                .setExpectedShipDate(clock.currentDateTime().plusMonths(1).millis)
                .setPreorderable(true)
                .build(testBrand1)

            val adminUser = adminUserTesterFactory.create(additionalRoles = listOf(UserRole.TAXONOMY_EDITOR))

            return ProductBasedCollectionTestScenario(
                namBrandsScenario = innerScenario,
                testProduct1 = testProduct1,
                testProduct2 = testProduct2,
                testProduct3 = testProduct3,
                testProduct4 = testProduct4,
                preorderProduct = preorderProduct,
                testBrand1 = testBrand1,
                brandUser1 = brandUser1,
                brandUser2 = brandUser2,
                topShopBrandUser = topShopBrandUser,
                thumbnailImage1 = thumbnailImage1,
                thumbnailImage2 = thumbnailImage2,
                adminUser = adminUser,
            )
        }

        override fun getRunJobConfiguration(): RunJobConfiguration {
            return RunJobConfiguration(runJobs = false)
        }
    }
}
