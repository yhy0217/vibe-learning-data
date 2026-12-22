package com.faire.product

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Brand
import com.faire.proto.data.Product
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.faire.test.BrandBuilder
import com.faire.users.BrandUserTester
import com.faire.users.RetailerUserTester
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.PRODUCTS)
internal class TenProductTestScenario(
    val brand: Brand,
    val brandUser: BrandUserTester,
    val retailerUser: RetailerUserTester,
    val products: List<Product>,
) : TestScenario {
    @Singleton
    class Factory @Inject internal constructor(
        private val brandBuilderProvider: Provider<BrandBuilder>,
        private val brandUserTesterFactory: BrandUserTester.Factory,
        private val retailerUserTesterFactory: RetailerUserTester.Factory,
        private val productBuilderProvider: Provider<ProductBuilder>,
    ) : TestScenarioFactory<TenProductTestScenario>() {
        override fun create(): TenProductTestScenario {
            val brand = brandBuilderProvider.get()
                .setName("Tea Drops")
                .setTokenAlias("teadrops")
                .setCommissionBps(20_00)
                .setReducedCommissionBps(10_00)
                .build()

            return TenProductTestScenario(
                brand = brand,
                brandUser = brandUserTesterFactory.signUp(brand.token!!),
                retailerUser = retailerUserTesterFactory.signUp(),
                products = (1..10).map { i ->
                    productBuilderProvider.get()
                        .setName("product$i")
                        .setMakerRelativePosition(i.toLong())
                        .build(brand)
                },
            )
        }
    }
}
