package com.faire.catalogs.test_scenario

import com.faire.brands.BrandEvent
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.catalogs.test.users.RetailerUserTester
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton

/**
 * Simple test scenario that creates a brand, a retailer, and an admin user.
 */
class CatalogsBrandAndRetailerAndAdminTestScenario(
    val brand: BrandEvent,
    val brandUserTester: BrandUserTester,
    val adminUserTester: AdminUserTester,
    val retailerUserTester: RetailerUserTester,
) : TestScenario {
    /**
     * Factory for [CatalogsBrandAndRetailerAndAdminTestScenario].
     */
    @Singleton
    class Factory @Inject internal constructor(
        private val taxonomyTypeTestUtils: ReplicatedTaxonomyTypeTestUtils,
        private val brandBuilderProvider: Provider<BrandBuilder>,
        private val brandUserTesterFactory: BrandUserTester.Factory,
        private val adminUserTesterFactory: AdminUserTester.Factory,
        private val retailerUserTesterFactory: RetailerUserTester.Factory,
    ) : TestScenarioFactory<CatalogsBrandAndRetailerAndAdminTestScenario>() {
        override fun create(): CatalogsBrandAndRetailerAndAdminTestScenario {
            taxonomyTypeTestUtils.createTaxonomiesForTest()

            val brand = brandBuilderProvider.get().build()

            return CatalogsBrandAndRetailerAndAdminTestScenario(
                brand = brand,
                brandUserTester = brandUserTesterFactory.signUp(brand),
                adminUserTester = adminUserTesterFactory.create(),
                retailerUserTester = retailerUserTesterFactory.signUp(),
            )
        }
    }
}
