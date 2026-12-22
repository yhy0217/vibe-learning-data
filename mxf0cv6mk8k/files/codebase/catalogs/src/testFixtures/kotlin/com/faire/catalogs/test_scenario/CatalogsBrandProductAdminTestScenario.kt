package com.faire.catalogs.test_scenario

import com.faire.brands.BrandEvent
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Test scenario for a brand, a product and an admin user.
 */
class CatalogsBrandProductAdminTestScenario(
    val brand: BrandEvent,
    val brandUserTester: BrandUserTester,
    val adminUserTester: AdminUserTester,
    val product: Product,
) : TestScenario {
    /**
     * Factory class for [CatalogsBrandProductAdminTestScenario].
     */
    @Singleton
    class Factory @Inject internal constructor(
        private val brandBuilderProvider: Provider<BrandBuilder>,
        private val brandUserTesterFactory: BrandUserTester.Factory,
        private val adminUserTesterFactory: AdminUserTester.Factory,
        private val productBuilderProvider: Provider<ProductBuilder>,
    ) : TestScenarioFactory<CatalogsBrandProductAdminTestScenario>() {
        override fun create(): CatalogsBrandProductAdminTestScenario {
            val brand = brandBuilderProvider.get().build()

            return CatalogsBrandProductAdminTestScenario(
                brand = brand,
                brandUserTester = brandUserTesterFactory.signUp(brand),
                adminUserTester = adminUserTesterFactory.create(),
                product = productBuilderProvider.get().build(brand),
            )
        }
    }
}
