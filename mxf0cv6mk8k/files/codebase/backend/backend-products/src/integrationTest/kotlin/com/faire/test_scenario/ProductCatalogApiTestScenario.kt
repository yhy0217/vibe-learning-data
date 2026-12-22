package com.faire.test_scenario

import com.faire.proto.data.Brand
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.faire.test.BrandBuilder
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton

internal class ProductCatalogApiTestScenario(
    val retailerUserTester: RetailerUserTester,
    val brandUserTester: BrandUserTester,
    val brand: Brand,
) : TestScenario {
    @Singleton
    class Factory @Inject internal constructor(
        private val retailerUserTesterFactory: RetailerUserTester.Factory,
        private val brandUserTesterFactory: BrandUserTester.Factory,
        private val brandBuilderProvider: Provider<BrandBuilder>,
    ) : TestScenarioFactory<ProductCatalogApiTestScenario>() {
        override fun create(): ProductCatalogApiTestScenario {
            val brand = brandBuilderProvider.get().build()
            return ProductCatalogApiTestScenario(
                retailerUserTester = retailerUserTesterFactory.signUp(),
                brand = brand,
                brandUserTester = brandUserTesterFactory.signUp(brand.token!!),
            )
        }
    }
}
