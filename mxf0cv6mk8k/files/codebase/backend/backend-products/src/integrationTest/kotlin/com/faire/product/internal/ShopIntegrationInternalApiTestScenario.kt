package com.faire.product.internal

import com.faire.core.env.BackendConfigKey
import com.faire.core.env.ConfigVars
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Brand
import com.faire.proto.data.UserRole
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.faire.test.BrandBuilder
import com.faire.test.RunJobs
import com.faire.users.AdminUserTester
import com.faire.users.BrandUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal data class ShopIntegrationInternalApiTestScenario(
    val brand: Brand,
    val brandUser: BrandUserTester,
    val brandToken: String,
    val adminUser: AdminUserTester,
) : TestScenario {
    @Singleton
    class Factory @Inject internal constructor(
        private val configVars: ConfigVars,
        private val brandBuilderProvider: Provider<BrandBuilder>,
        private val brandUserTesterFactory: BrandUserTester.Factory,
        private val adminUserTesterFactory: AdminUserTester.Factory,
    ) : TestScenarioFactory<ShopIntegrationInternalApiTestScenario>() {
        @RunJobs
        override fun create(): ShopIntegrationInternalApiTestScenario {
            configVars.overrideConfigValue(BackendConfigKey.FASTLY_CDN_URL, "https://faire-cdn.example.com")

            val brand = brandBuilderProvider.get().setNumberOfStockists(26).build()
            val brandUser = brandUserTesterFactory.signUp(brand.token!!)
            val brandToken = brand.token.toString()
            val adminUser = adminUserTesterFactory.create(additionalRoles = listOf(UserRole.TAXONOMY_EDITOR))

            return ShopIntegrationInternalApiTestScenario(
                brand = brand,
                brandUser = brandUser,
                brandToken = brandToken,
                adminUser = adminUser,
            )
        }
    }
}
