package com.faire.catalogs.products.actions.shop_integration

import com.faire.api.isGrpcInvalidArgument
import com.faire.api.isUnauthorized
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.products.CatalogsRPCServiceClientTestModule
import com.faire.catalogs.products.deleteProduct
import com.faire.catalogs.products.inventory.InventoryServiceClient
import com.faire.catalogs.products.inventory.InventoryServiceClient.OptionAdjustment
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.catalogs.proto.InternalGetProductsForBrandRequest.SortBy
import com.faire.catalogs.proto.InternalGetProductsForBrandResponse
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.inventory.updateOnHandInventory
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.toBrandProductUpdate
import com.faire.core.time.TestClock
import com.faire.product.ProductBuilder
import com.faire.products.inventory.InventoryAdjustment.Adjustment
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductVariation
import com.faire.scenario.TestScenarioRunner
import com.faire.test.RunJobs
import com.google.inject.Provider
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Disabled
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit

@TagProductArea(ProductArea.FAIRESYNC)
@MiskTest(startService = true)
internal class ShopIntegrationInternalGetProductsForBrandActionTest {
    @MiskTestModule
    private val module = Modules.combine(
        TestCatalogsAppModule,
        CatalogsRPCServiceClientTestModule,
    )

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var inventoryServiceClient: InventoryServiceClient

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var catalogsRPCServiceClient: CatalogsRPCServiceClient

    @Inject
    private lateinit var testScenarioFactory: ShopIntegrationInternalApiTestScenario.Factory

    @Inject
    private lateinit var testScenarioRunner: TestScenarioRunner

    private lateinit var brand: BrandEvent
    private lateinit var brandToken: Token<BRAND>
    private lateinit var brandUser: BrandUserTester
    private val pageSize = 10

    @BeforeEach
    fun setUp() {
        val testScenario = testScenarioRunner.setup(testScenarioFactory)

        brand = testScenario.brand
        brandUser = testScenario.brandUser
        brandToken = testScenario.brand.token
    }

    @Disabled("FD-238333: This expects to have access to NetworkInterceptors to verify auth")
    @Test
    fun `non-service user cannot access internal products endpoint`() {
        assertThatThrownBy {
            // TODO(FD-238333): this is actually successful, we can't test this currently...
            catalogsRPCServiceClient.internalGetProductsForBrand(
                brandToken = brandToken,
                cursor = null,
                limit = null,
                updatedAtMin = null,
                sortBy = null,
                sku = null,
                productTokens = setOf(),
                includeDeleted = null,
            )
        }.isUnauthorized()
    }

    @Test
    fun `internal products request is validated`() {
        assertThatThrownBy {
            catalogsRPCServiceClient.internalGetProductsForBrand(
                brandToken = brandToken,
                limit = null,
            )
        }.isGrpcInvalidArgument("Limit must be within [10, 250]")

        assertThatThrownBy {
            catalogsRPCServiceClient.internalGetProductsForBrand(
                brandToken = brandToken,
                limit = 9,
            )
        }.isGrpcInvalidArgument("Limit must be within [10, 250]")

        assertThatThrownBy {
            catalogsRPCServiceClient.internalGetProductsForBrand(
                brandToken = brandToken,
                limit = 251,
            )
        }.isGrpcInvalidArgument("Limit must be within [10, 250]")

        assertThatThrownBy {
            catalogsRPCServiceClient.internalGetProductsForBrand(
                brandToken = brandToken,
                limit = 100,
                productTokens = List(101) { "p_$it" }.toSet(),
            )
        }.isGrpcInvalidArgument("Cannot specify more than 100 productTokens")

        assertThatThrownBy {
            catalogsRPCServiceClient.internalGetProductsForBrand(
                brandToken = brandToken,
                cursor = "cursor",
                limit = 100,
            )
        }.isGrpcInvalidArgument("limit must not be provided if cursor is provided")

        assertThatThrownBy {
            catalogsRPCServiceClient.internalGetProductsForBrand(
                brandToken = brandToken,
                cursor = "cursor",
                updatedAtMin = clock.currentDateTime(),
            )
        }.isGrpcInvalidArgument("updated_at_min must not be provided if cursor is provided")

        assertThatThrownBy {
            catalogsRPCServiceClient.internalGetProductsForBrand(
                brandToken = brandToken,
                cursor = "cursor",
                sortBy = SortBy.UPDATED_AT,
            )
        }.isGrpcInvalidArgument("sort_by must not be provided if cursor is provided")

        assertThatThrownBy {
            catalogsRPCServiceClient.internalGetProductsForBrand(
                brandToken = brandToken,
                cursor = "cursor",
                sku = "sku",
            )
        }.isGrpcInvalidArgument("sku must not be provided if cursor is provided")

        assertThatThrownBy {
            catalogsRPCServiceClient.internalGetProductsForBrand(
                brandToken = brandToken,
                cursor = "cursor",
                productTokens = setOf("p_123"),
            )
        }.isGrpcInvalidArgument("product_tokens must not be provided if cursor is provided")

        assertThatThrownBy {
            catalogsRPCServiceClient.internalGetProductsForBrand(
                brandToken = brandToken,
                cursor = "cursor",
                includeDeleted = true,
            )
        }.isGrpcInvalidArgument("include_deleted must not be provided if cursor is provided")
    }

    @Test
    fun `get products with filters`() {
        val product1 = productBuilderProvider.get()
            .setName("Product 1")
            .setDescription("product for tests")
            .setImages(listOf(Image(url = "https://images.com/product1", type = Image.Type.HERO)))
            .addProductOption(listOf(ProductVariation("color", "red")), "red-sku")
            .build(brand)
        clock.advance(1, TimeUnit.SECONDS)
        val afterFirstProduct = clock.currentDateTime()

        val product2 = productBuilderProvider.get()
            .setName("Product 2")
            .setDescription("product for tests")
            .setImages(listOf(Image(url = "https://images.com/product2", type = Image.Type.HERO)))
            .addProductOption(listOf(ProductVariation("color", "blue")), "blue-sku")
            .build(brand)

        // filter by updatedAtMin
        val productByUpdatedAtMin = catalogsRPCServiceClient.internalGetProductsForBrand(
            brandToken = brandToken,
            limit = 100,
            updatedAtMin = afterFirstProduct,
        ).products.single()
        with(productByUpdatedAtMin) {
            assertThat(name).isEqualTo("Product 2")
            assertThat(token).isEqualTo(product2.token)
        }

        // filter by sku
        val productBySku = catalogsRPCServiceClient.internalGetProductsForBrand(
            brandToken = brandToken,
            limit = 100,
            sku = "red-sku",
        ).products.single()
        with(productBySku) {
            assertThat(name).isEqualTo("Product 1")
            assertThat(token).isEqualTo(product1.token)
        }

        // filter by tokens
        val productsByTokens = catalogsRPCServiceClient.internalGetProductsForBrand(
            brandToken = brandToken,
            limit = 100,
            productTokens = setOf(product1.token!!, product2.token!!),
        ).products
        assertThat(productsByTokens.sortedBy { it.name }).satisfiesExactly(
            { assertThat(it.token).isEqualTo(product1.token) },
            { assertThat(it.token).isEqualTo(product2.token) },
        )
        val singleProductByToken = catalogsRPCServiceClient.internalGetProductsForBrand(
            brandToken = brandToken,
            limit = 100,
            productTokens = setOf(product1.token!!),
        ).products.single()
        with(singleProductByToken) {
            assertThat(name).isEqualTo("Product 1")
            assertThat(token).isEqualTo(product1.token)
        }

        // filter by includeDeleted
        brandUser.deleteProduct(product1.token!!)
        val deletedProducts = catalogsRPCServiceClient.internalGetProductsForBrand(
            brandToken = brandToken,
            limit = 100,
            includeDeleted = true,
        ).products
        assertThat(deletedProducts).hasSize(2)
        assertThat(deletedProducts.single { it.token == product1.token }.options.single().lifecycleState)
            .isEqualTo(Product.LifecycleState.SOFT_DELETED)
        val nonDeletedProduct = catalogsRPCServiceClient.internalGetProductsForBrand(
            brandToken = brandToken,
            limit = 100,
            includeDeleted = false,
        ).products.single()
        with(nonDeletedProduct) {
            assertThat(name).isEqualTo("Product 2")
            assertThat(token).isEqualTo(product2.token)
        }
    }

    @Test
    fun `internal products paginates correctly when multiple products have the same updated_at`() {
        val initialTime = clock.currentDateTime()
        val products = mutableListOf<Product>()

        repeat(pageSize) {
            products.add(productBuilderProvider.get().build(brand))
        }
        clock.advance(1, TimeUnit.MINUTES)
        repeat(pageSize) {
            products.add(productBuilderProvider.get().build(brand))
        }
        clock.advance(1, TimeUnit.MINUTES)
        repeat(pageSize / 2) {
            products.add(productBuilderProvider.get().build(brand))
        }

        var response = catalogsRPCServiceClient.internalGetProductsForBrand(
            brandToken = brandToken,
            cursor = null,
            limit = pageSize,
            sortBy = null,
            updatedAtMin = initialTime,
            sku = null,
            productTokens = setOf(),
            includeDeleted = null,
        )
        // Assert response contains first set of products
        assertThat(response.products.map { it.token })
            .containsExactlyInAnyOrderElementsOf(products.subList(0, pageSize).map { it.token })

        response = getNextPage(response)
        assertThat(response.products.map { it.token })
            .containsExactlyInAnyOrderElementsOf(products.subList(pageSize, 2 * pageSize).map { it.token })

        response = getNextPage(response)
        assertThat(response.products.map { it.token })
            .containsExactlyInAnyOrderElementsOf(products.subList(2 * pageSize, products.size).map { it.token })
        assertThat(response.nextPageCursor).isNull()
    }

    @Test
    fun `internal products paginates correctly when there are multiple groups of the updated_at`() {
        val initialTime = clock.currentDateTime()
        val products = mutableListOf<Product>()

        repeat(3) {
            clock.advance(1, TimeUnit.MINUTES)
            repeat(pageSize) {
                products.add(productBuilderProvider.get().build(brand))
            }
        }

        clock.advance(10, TimeUnit.MINUTES)
        for (i in pageSize until 2 * pageSize) {
            brandUser.updateProduct(products[i].toBrandProductUpdate())
        }

        var response = catalogsRPCServiceClient.internalGetProductsForBrand(
            brandToken = brandToken,
            cursor = null,
            limit = pageSize,
            sortBy = null,
            updatedAtMin = initialTime,
            sku = null,
            productTokens = setOf(),
            includeDeleted = null,
        )

        assertThat(response.products.map { it.token })
            .containsExactlyInAnyOrderElementsOf(products.subList(0, pageSize).map { it.token })

        response = getNextPage(response)
        assertThat(response.products.map { it.token })
            .containsExactlyInAnyOrderElementsOf(products.subList(2 * pageSize, products.size).map { it.token })

        response = getNextPage(response)
        assertThat(response.products.map { it.token })
            .containsExactlyInAnyOrderElementsOf(products.subList(pageSize, 2 * pageSize).map { it.token })

        response = getNextPage(response)
        assertThat(response.nextPageCursor).isNull()
    }

    @Test
    fun `internal products can show same products twice in pagination if it is updated between pages`() {
        val initialTime = clock.currentDateTime()
        val products = mutableListOf<Product>()

        repeat(3) {
            clock.advance(1, TimeUnit.MINUTES)
            repeat(pageSize) {
                products.add(productBuilderProvider.get().build(brand))
            }
        }

        var response = catalogsRPCServiceClient.internalGetProductsForBrand(
            brandToken = brandToken,
            cursor = null,
            limit = pageSize,
            sortBy = null,
            updatedAtMin = initialTime,
            sku = null,
            productTokens = setOf(),
            includeDeleted = null,
        )
        assertThat(response.products.map { it.token })
            .containsExactlyInAnyOrderElementsOf(products.subList(0, pageSize).map { it.token })

        response = getNextPage(response)
        assertThat(response.products.map { it.token })
            .containsExactlyInAnyOrderElementsOf(products.subList(pageSize, 2 * pageSize).map { it.token })

        clock.advance(10, TimeUnit.MINUTES)
        for (i in pageSize until 2 * pageSize) {
            brandUser.updateProduct(products[i].toBrandProductUpdate())
        }

        response = getNextPage(response)
        assertThat(response.products.map { it.token })
            .containsExactlyInAnyOrderElementsOf(products.subList(2 * pageSize, products.size).map { it.token })

        response = getNextPage(response)
        assertThat(response.products.map { it.token })
            .containsExactlyInAnyOrderElementsOf(products.subList(1 * pageSize, 2 * pageSize).map { it.token })

        response = getNextPage(response)
        assertThat(response.products.map { it.token }).isEmpty()
        assertThat(response.nextPageCursor).isNull()
    }

    @Test
    @RunJobs
    fun `internal products use available inventory units`() {
        val product = productBuilderProvider.get().setUnitMultiplier(1L).build(brand)
        brandUser.updateOnHandInventory(product, 10L)

        inventoryServiceClient.adjustInventoryUnits(
            idempotenceToken = "i_000",
            productToken = product.token!!.toToken(),
            adjustments = listOf(
                OptionAdjustment(
                    productOptionToken = product.options.single().token!!.toToken(),
                    committedAdjustment = Adjustment(4L),
                    onHandAdjustment = null,
                ),
            ),
        )

        val response = catalogsRPCServiceClient.internalGetProductsForBrand(
            brandToken = brandToken,
            cursor = null,
            limit = 10,
            sortBy = null,
            updatedAtMin = null,
            sku = null,
            productTokens = setOf(),
            includeDeleted = null,
        )

        // Given on-hand = 10, committed = 4 => available = 6
        assertThat(response.products.single().options.single().availableQuantity).isEqualTo(6L)
    }

    private fun getNextPage(response: InternalGetProductsForBrandResponse): InternalGetProductsForBrandResponse {
        return catalogsRPCServiceClient.internalGetProductsForBrand(
            brandToken = brandToken,
            cursor = response.nextPageCursor,
            limit = null,
            sortBy = null,
            updatedAtMin = null,
            sku = null,
            productTokens = setOf(),
            includeDeleted = null,
        )
    }
}
