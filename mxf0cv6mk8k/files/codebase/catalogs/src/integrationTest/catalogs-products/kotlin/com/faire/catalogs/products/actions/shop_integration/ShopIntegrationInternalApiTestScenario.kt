package com.faire.catalogs.products.actions.shop_integration

import com.faire.brands.BrandEvent
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.UserRole
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.faire.taxonomy.ReplicatedTaxonomyTypeTestUtils
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.PRODUCTS_API)
internal data class ShopIntegrationInternalApiTestScenario(
    val brand: BrandEvent,
    val brandUser: BrandUserTester,
    val adminUser: AdminUserTester,
) : TestScenario {
    @Singleton
    class Factory @Inject internal constructor(
        private val configVars: ConfigVars,
        private val brandBuilderProvider: Provider<BrandBuilder>,
        private val brandUserTesterFactory: BrandUserTester.Factory,
        private val adminUserTesterFactory: AdminUserTester.Factory,
        private val taxonomyTypeTestUtils: ReplicatedTaxonomyTypeTestUtils,
    ) : TestScenarioFactory<ShopIntegrationInternalApiTestScenario>() {
        override fun getRunJobConfiguration(): TestScenarioFactory.RunJobConfiguration {
            return TestScenarioFactory.RunJobConfiguration(runJobs = true)
        }

        override fun create(): ShopIntegrationInternalApiTestScenario {
            configVars.overrideConfigValue(BackendConfigKey.FASTLY_CDN_URL, "https://faire-cdn.example.test")

            taxonomyTypeTestUtils.createTaxonomiesForTest()

            val brand = brandBuilderProvider.get().build()
            val brandUser = brandUserTesterFactory.signUp(brand)
            val adminUser = adminUserTesterFactory.create(additionalRoles = listOf(UserRole.TAXONOMY_EDITOR))

            return ShopIntegrationInternalApiTestScenario(
                brand = brand,
                brandUser = brandUser,
                adminUser = adminUser,
            )
        }
    }
}
