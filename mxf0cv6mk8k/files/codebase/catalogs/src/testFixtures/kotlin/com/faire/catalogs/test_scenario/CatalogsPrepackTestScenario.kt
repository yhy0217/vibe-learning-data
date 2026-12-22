package com.faire.catalogs.test_scenario

import com.faire.brands.BrandEvent
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.product.build
import com.faire.product.PrePackProductBuilder
import com.faire.product.buildUsaPrice
import com.faire.proto.data.Product
import com.faire.proto.data.ProductCollection
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Test scenario for prepack-related tests.
 */
data class CatalogsPrepackTestScenario(
    val brand: BrandEvent,
    val brandUser: BrandUserTester,
    val prepackProduct: Product,
    val prepackCollection: ProductCollection,
) : TestScenario {
    /**
     * Factory class for PrepackTestScenario.
     */
    @Singleton
    class Factory @Inject internal constructor(
        private val brandUserTesterFactory: BrandUserTester.Factory,
        private val brandBuilderProvider: Provider<BrandBuilder>,
        private val prePackProductBuilderProvider: Provider<PrePackProductBuilder>,
    ) : TestScenarioFactory<CatalogsPrepackTestScenario>() {
        override fun create(): CatalogsPrepackTestScenario {
            val brand = brandBuilderProvider.get().build()
            val brandUser = brandUserTesterFactory.signUp(brand)

            val prepackResult = prePackProductBuilderProvider.get()
                .withProduct {
                    setName("Test Product")
                    setPrices(listOf(buildUsaPrice(40_00L, 80_00L)))
                }
                .setPackName("Tasseled Cardigan Pack A")
                .setSizeVariations(mapOf("S" to 1, "M" to 2, "L" to 2, "XL" to 1))
                .build(brandUser)
            val product = prepackResult.first
            val collection = prepackResult.second

            return CatalogsPrepackTestScenario(
                brand = brand,
                brandUser = brandUser,
                prepackProduct = product,
                prepackCollection = collection,
            )
        }
    }
}
