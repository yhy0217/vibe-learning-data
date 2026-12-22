package com.faire.catalogs.products.actions

import com.faire.api.isGrpcInvalidArgumentContaining
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.CatalogsRPCServiceClientTestModule
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.InternalGetOwningBrandsRequest
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.StatefulFakeTokenGenerator
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.ProductBuilder
import com.faire.proto.data.Product
import com.faire.scenario.TestScenario
import com.faire.scenario.TestScenarioFactory
import com.faire.scenario.TestScenarioRunner
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.CATALOGS_MIGRATION)
@MiskTest(startService = true)
internal class InternalGetOwningBrandsActionTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        CatalogsRPCServiceClientTestModule,
    )

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var catalogsRPCServiceClient: CatalogsRPCServiceClient

    @Inject
    private lateinit var tokenGenerator: StatefulFakeTokenGenerator

    @Inject
    private lateinit var testScenarioFactory: CatalogsGetOwningBrandsTestScenario.Factory

    private lateinit var brand: BrandEvent
    private lateinit var brand2: BrandEvent
    private lateinit var productsBrand1: List<Product>
    private lateinit var productsBrand2: List<Product>

    @BeforeEach
    fun setup() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand1
        brand2 = testScenario.brand2
        productsBrand1 = testScenario.products1
        productsBrand2 = testScenario.products2
    }

    @Test
    fun `if no products found, the resulting list is empty`() {
        val notFoundTokens = listOf(tokenGenerator.generateToken<PRODUCT>(PRODUCT).id)
        val notFoundOptionTokens = listOf(tokenGenerator.generateToken<PRODUCT_OPTION>(PRODUCT_OPTION).id)
        val request = InternalGetOwningBrandsRequest(
            productTokens = notFoundTokens,
            optionTokens = notFoundOptionTokens,
        )

        val response = catalogsRPCServiceClient.InternalGetOwningBrands().executeBlocking(request)
        assertThat(response.owningBrandProducts).isEmpty()
        assertThat(response.owningBrandOptions).isEmpty()
    }

    @Test
    fun `fetching brands for products returns only the found products`() {
        val notFoundTokens = listOf(tokenGenerator.generateToken<PRODUCT>(PRODUCT).id)
        val request = InternalGetOwningBrandsRequest(
            productTokens = listOf(productsBrand1.first().token!!, productsBrand2.first().token!!) + notFoundTokens,
        )

        val response = catalogsRPCServiceClient.InternalGetOwningBrands().executeBlocking(request)

        val mapped = response.owningBrandProducts.associate { it.productToken!! to it.brandToken!! }
        val expected = mapOf(
            productsBrand1.first().token to brand.token.id,
            productsBrand2.first().token to brand2.token.id,
        )
        assertThat(mapped).containsExactlyInAnyOrderEntriesOf(expected)
    }

    @Test
    fun `repeated lookups serve consistent owning brands from the warm cache`() {
        val request = InternalGetOwningBrandsRequest(
            productTokens = listOf(productsBrand1.first().token!!, productsBrand2.first().token!!),
        )
        val expected = mapOf(
            productsBrand1.first().token to brand.token.id,
            productsBrand2.first().token to brand2.token.id,
        )

        repeat(2) {
            val response = catalogsRPCServiceClient.InternalGetOwningBrands().executeBlocking(request)
            assertThat(response.owningBrandProducts.associate { it.productToken!! to it.brandToken!! })
                .containsExactlyInAnyOrderEntriesOf(expected)
        }
    }

    @Test
    fun `fetching brands for products and options returns results for only the found entities on both`() {
        val notFoundTokens = listOf(tokenGenerator.generateToken<PRODUCT>(PRODUCT).id)
        val notFoundOptionTokens = listOf(tokenGenerator.generateToken<PRODUCT_OPTION>(PRODUCT_OPTION).id)
        val foundOptionTokens = listOf(
            productsBrand1.first().options.first().token!!,
            productsBrand2.first().options.first().token!!,
        )
        val request = InternalGetOwningBrandsRequest(
            productTokens = listOf(productsBrand1.first().token!!, productsBrand2.first().token!!) + notFoundTokens,
            optionTokens = foundOptionTokens + notFoundOptionTokens,
        )

        val response = catalogsRPCServiceClient.InternalGetOwningBrands().executeBlocking(request)

        val mappedProducts = response.owningBrandProducts.associate { it.productToken!! to it.brandToken!! }
        val mappedOptions = response.owningBrandOptions.associate { it.optionToken!! to it.brandToken!! }
        val expectedProducts = mapOf(
            productsBrand1.first().token to brand.token.id,
            productsBrand2.first().token to brand2.token.id,
        )
        val expectedOptions = mapOf(
            productsBrand1.first().options.first().token to brand.token.id,
            productsBrand2.first().options.first().token to brand2.token.id,
        )
        assertThat(mappedProducts).containsExactlyInAnyOrderEntriesOf(expectedProducts)
        assertThat(mappedOptions).containsExactlyInAnyOrderEntriesOf(expectedOptions)
    }

    @Test
    fun `reject request if more than 1k requested projects`() {
        val manyNotFoundTokens = (1..500).map { tokenGenerator.generateToken<PRODUCT>(PRODUCT).id }
        val moreNotFoundTokens = (1..500).map { tokenGenerator.generateToken<PRODUCT_OPTION>(PRODUCT_OPTION).id }
        val request = InternalGetOwningBrandsRequest(
            productTokens = manyNotFoundTokens +
                productsBrand1.map { it.token!! } +
                productsBrand2.map { it.token!! },
            optionTokens = moreNotFoundTokens,
        )

        assertThatThrownBy { catalogsRPCServiceClient.InternalGetOwningBrands().executeBlocking(request) }
            .isGrpcInvalidArgumentContaining("At most 1000")
    }

    private class CatalogsGetOwningBrandsTestScenario(
        val brand1: BrandEvent,
        val brand2: BrandEvent,
        val products1: List<Product>,
        val products2: List<Product>,
    ) : TestScenario {
        @Singleton
        class Factory @Inject internal constructor(
            private val brandBuilderProvider: Provider<BrandBuilder>,
            private val productBuilderProvider: Provider<ProductBuilder>,
        ) : TestScenarioFactory<CatalogsGetOwningBrandsTestScenario>() {
            override fun create(): CatalogsGetOwningBrandsTestScenario {
                val brand = brandBuilderProvider.get().build()
                val brand2 = brandBuilderProvider.get().build()
                // create a handful of products per brand
                val products = (1..3).map {
                    productBuilderProvider.get().build(brand)
                }
                val products2 = (1..3).map {
                    productBuilderProvider.get().build(brand2)
                }
                return CatalogsGetOwningBrandsTestScenario(brand, brand2, products, products2)
            }
        }
    }
}
