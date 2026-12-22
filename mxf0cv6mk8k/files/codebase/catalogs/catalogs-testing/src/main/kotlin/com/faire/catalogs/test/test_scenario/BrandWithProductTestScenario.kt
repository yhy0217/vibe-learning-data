package com.faire.catalogs.test.test_scenario

import com.faire.api.common.toValidatedToken
import com.faire.brands.BrandEvent
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton

class BrandWithProductTestScenario(
    val brandUser: BrandUserTester,
    val brand: BrandEvent,
    val brandToken: Token<BRAND>,
    val product: Product,
    val productToken: Token<PRODUCT>,
) : TestScenario {
    @Singleton
    class Factory @Inject internal constructor(
        private val brandUserTesterFactory: BrandUserTester.Factory,
        private val brandBuilderProvider: Provider<BrandBuilder>,
        private val productBuilderProvider: Provider<ProductBuilder>,
    ) : TestScenarioFactory<BrandWithProductTestScenario>() {
        override fun create(): BrandWithProductTestScenario {
            val brand = brandBuilderProvider.get()
                .setName("Tea Drops")
                .build()
            val product = productBuilderProvider.get()
                .setPricesByWholesale(10_00L)
                .setUnitMultiplier(1L)
                .build(brand)
            val brandUser = brandUserTesterFactory.signUp(brand)

            return BrandWithProductTestScenario(
                brandUser = brandUser,
                brand = brand,
                brandToken = brand.token,
                product = product,
                productToken = product.token!!.toValidatedToken(),
            )
        }
    }
}
