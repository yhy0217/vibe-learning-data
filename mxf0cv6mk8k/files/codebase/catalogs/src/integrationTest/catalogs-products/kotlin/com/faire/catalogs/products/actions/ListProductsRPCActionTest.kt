package com.faire.catalogs.products.actions

import com.faire.api.isGrpcInvalidArgument
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.CatalogsRPCServiceClientTestModule
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.ListProductsRequest
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.common.StatefulFakeTokenGenerator
import com.faire.common.TokenType
import com.faire.common.TokenType.PRODUCT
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
internal class ListProductsRPCActionTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        CatalogsRPCServiceClientTestModule,
    )

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    @Inject
    private lateinit var testScenarioFactory: CatalogsListProductsTestScenario.Factory

    @Inject
    private lateinit var catalogsRPCServiceClient: CatalogsRPCServiceClient

    @Inject
    private lateinit var tokenGenerator: StatefulFakeTokenGenerator

    private lateinit var brand: BrandEvent
    private lateinit var brandUser: BrandUserTester
    private lateinit var products: List<Product>

    @BeforeEach
    fun setup() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)
        brand = testScenario.brand
        brandUser = testScenario.brandUser
        products = testScenario.products
    }

    @Test
    fun `list products`() {
        val request = ListProductsRequest(
            brandToken = brand.token.id,
            pageSize = 5,
        )
        val response = catalogsRPCServiceClient.ListProducts().executeBlocking(request)

        val brandProductTokens = products.map { it.token }
        assertThat(response.products).hasSize(5)
        for (product in response.products) {
            assertThat(brandProductTokens).contains(product.token)
        }
        assertThat(response.nextPageToken).isNotNull()

        val nextPageRequest = ListProductsRequest(
            brandToken = brand.token.id,
            pageSize = 2,
            pageToken = response.nextPageToken,
        )
        val nextPageResponse = catalogsRPCServiceClient.ListProducts().executeBlocking(nextPageRequest)
        assertThat(nextPageResponse.products).hasSize(5)
        for (product in nextPageResponse.products) {
            assertThat(brandProductTokens).contains(product.token)
            // verify that we don't return the same products as the first page.
            assertThat(response.products).noneMatch { it.token == product.token }
        }

        // Now that we've listed all of the products, there is no need for a next page token.
        val lastPageResposne = catalogsRPCServiceClient.ListProducts()
            .executeBlocking(ListProductsRequest(pageToken = nextPageResponse.nextPageToken))
        assertThat(lastPageResposne.products).isEmpty()
        assertThat(lastPageResposne.nextPageToken).isNull()
    }

    @Test
    fun `reject request if brandToken is provided and different from pageToken`() {
        val request = ListProductsRequest(
            brandToken = brand.token.id,
            pageSize = 2,
        )
        val response = catalogsRPCServiceClient.ListProducts().executeBlocking(request)

        // Making a request with a different brand token than the one embedded in the page token is not allowed.
        val nextPageRequest = ListProductsRequest(
            brandToken = "b_other",
            pageSize = 2,
            pageToken = response.nextPageToken,
        )
        assertThatThrownBy { catalogsRPCServiceClient.ListProducts().executeBlocking(nextPageRequest) }
            .isGrpcInvalidArgument()
    }

    @Test
    fun `returned products are filtered to provided list`() {
        val requestedProductTokens = listOf(
            products[0].token!!,
            products[2].token!!,
            products[4].token!!,
            products[6].token!!,
        )
        val request = ListProductsRequest(
            brandToken = brand.token.id,
            pageSize = 5,
            productTokens = requestedProductTokens,
        )
        val response = catalogsRPCServiceClient.ListProducts().executeBlocking(request)

        // despite the page size of 5, we only asked for 4 products so we get those 4.
        assertThat(response.products).hasSize(4)
        assertThat(response.products.map { it.token }).containsExactlyInAnyOrderElementsOf(requestedProductTokens)
        assertThat(response.nextPageToken).isNull()
    }

    @Test
    fun `not found products are skipped`() {
        val requestedProductTokens = listOf(
            products[0].token!!,
            products[2].token!!,
            tokenGenerator.generateToken<PRODUCT>(TokenType.PRODUCT).id,
            tokenGenerator.generateToken<PRODUCT>(TokenType.PRODUCT).id,
        )
        val request = ListProductsRequest(
            brandToken = brand.token.id,
            pageSize = 5,
            productTokens = requestedProductTokens,
        )
        val response = catalogsRPCServiceClient.ListProducts().executeBlocking(request)

        assertThat(response.products).hasSize(2)
        assertThat(response.nextPageToken).isNull()
    }

    @Test
    fun `invalid product tokens are skipped`() {
        val validProductTokens = listOf(products[0].token!!, products[2].token!!)
        val request = ListProductsRequest(
            brandToken = brand.token.id,
            pageSize = 5,
            productTokens = validProductTokens + listOf("${products[4].token}/", "[object Object]"),
        )
        val response = catalogsRPCServiceClient.ListProducts().executeBlocking(request)

        assertThat(response.products.map { it.token }).containsExactlyInAnyOrderElementsOf(validProductTokens)
        assertThat(response.nextPageToken).isNull()
    }

    @Test
    fun `only invalid product tokens return no products`() {
        val request = ListProductsRequest(
            brandToken = brand.token.id,
            pageSize = 5,
            productTokens = listOf("${products[0].token}/"),
        )
        val response = catalogsRPCServiceClient.ListProducts().executeBlocking(request)

        assertThat(response.products).isEmpty()
        assertThat(response.nextPageToken).isNull()
    }

    private class CatalogsListProductsTestScenario(
        val brand: BrandEvent,
        val brandUser: BrandUserTester,
        val products: List<Product>,
    ) : TestScenario {
        @Singleton
        class Factory @Inject internal constructor(
            private val brandUserTesterFactory: BrandUserTester.Factory,
            private val brandBuilderProvider: Provider<BrandBuilder>,
            private val productBuilderProvider: Provider<ProductBuilder>,
        ) : TestScenarioFactory<CatalogsListProductsTestScenario>() {
            override fun create(): CatalogsListProductsTestScenario {
                val brand = brandBuilderProvider.get().build()
                val brandUser = brandUserTesterFactory.signUp(brand)
                val products = (1..10).map {
                    productBuilderProvider.get().build(brand)
                }
                return CatalogsListProductsTestScenario(brand, brandUser, products)
            }
        }
    }
}
