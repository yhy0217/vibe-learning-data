package com.faire.catalogs.inventory.actions

import com.faire.api.isGrpcException
import com.faire.api.isGrpcInvalidArgument
import com.faire.api.isGrpcNotFound
import com.faire.api.isStatus
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.persistence.queries.ProductOptionInventoryUnitQueries
import com.faire.catalogs.product_change_history.FakeProductChangeSourceContext
import com.faire.catalogs.product_change_history.FakeProductChangeSourceContextModule
import com.faire.catalogs.products.inventory.InventoryServiceClient
import com.faire.catalogs.products.updateProduct
import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceClient
import com.faire.catalogs.proto.inventory.InternalResetAvailableInventoryLevelsRequest.OptionInventory
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.brands.BrandUserTester
import com.faire.catalogs.test.inventory.CatalogsInventoryRPCServiceClientTestModule
import com.faire.catalogs.test.inventory.OrderInventoryTestUtils
import com.faire.catalogs.test.inventory.internalResetAvailableInventoryLevels
import com.faire.catalogs.test.users.AdminUserTester
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.protos.toBrandProductUpdate
import com.faire.core.time.TestClock
import com.faire.persistence.Transactor
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryAdjustment
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.isQuantity
import com.faire.proto.data.Image
import com.faire.proto.data.Product
import com.faire.proto.data.ProductVariation
import com.faire.test.RunJobs
import com.google.inject.Provider
import com.google.inject.util.Modules
import com.squareup.wire.GrpcStatus
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit
import com.faire.catalogs.proto.ProductCreationSource as ProductCreationSourceProto
import com.faire.proto.data.InventoryQuantity as ProtoInventoryQuantity

@MiskTest(startService = true)
@TagProductArea(ProductArea.INTERNAL_API_INVENTORY)
internal class InternalResetAvailableInventoryLevelsActionTest {
    @MiskTestModule
    private val module = Modules.override(
        Modules.combine(
            TestCatalogsAppModule,
            CatalogsInventoryRPCServiceClientTestModule,
        ),
    ).with(FakeProductChangeSourceContextModule)

    @Inject
    private lateinit var productChangeSourceContext: FakeProductChangeSourceContext

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var adminUserTesterFactory: AdminUserTester.Factory

    @Inject
    private lateinit var brandUserTesterFactory: BrandUserTester.Factory

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var catalogsInventoryClient: CatalogsInventoryRPCServiceClient

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var inventoryServiceClient: InventoryServiceClient

    @Inject
    private lateinit var orderInventoryTestUtils: OrderInventoryTestUtils

    private lateinit var brand: BrandEvent
    private lateinit var brandToken: Token<BRAND>
    private lateinit var brandUser: BrandUserTester
    private lateinit var adminUser: AdminUserTester

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        brandToken = brand.token
        brandUser = brandUserTesterFactory.signUp(brand)
        adminUser = adminUserTesterFactory.create()
    }

    @Test
    fun `raises error on duplicate product option tokens`() {
        val productOptionToken = "po_token"
        assertThatThrownBy {
            catalogsInventoryClient.internalResetAvailableInventoryLevels(
                brandToken,
                optionInventory(productOptionToken, 42),
                optionInventory(productOptionToken, 420),
            )
        }.isGrpcInvalidArgument("Duplicate requests for productOptionToken: $productOptionToken")
    }

    @Test
    fun `raises error on product option token not found`() {
        assertThatThrownBy {
            catalogsInventoryClient.internalResetAvailableInventoryLevels(brandToken, optionInventory("po_token", 42))
        }.isGrpcNotFound()
    }

    @Test
    fun `logs an error and raises UNKNOWN status for an unsupported availableQuantity type`() {
        TestErrorAppender.reset()

        assertThatThrownBy {
            catalogsInventoryClient.internalResetAvailableInventoryLevels(
                brandToken,
                OptionInventory(
                    productOptionToken = "po_token",
                    availableQuantity = ProtoInventoryQuantity(
                        type = ProtoInventoryQuantity.Type.TYPE_UNKNOWN,
                        quantity = 5L,
                    ),
                ),
            )
        }.isGrpcException().isStatus(GrpcStatus.UNKNOWN)

        val loggedError = TestErrorAppender.busyPollLastEntryContaining { entry ->
            entry.message.contains("InternalResetAvailableInventoryLevels") &&
                entry.throwable.rootCause() is IllegalStateException
        }
        assertThat(loggedError.throwable.rootCause())
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessage("Unsupported type: TYPE_UNKNOWN")
    }

    @Test
    fun `raises error when product option token exists but belongs to different brand`() {
        val product = buildProduct()
        assertThatThrownBy {
            catalogsInventoryClient.internalResetAvailableInventoryLevels(
                "b_otherbrand".toToken(),
                optionInventory(product.options[0].token, 42),
            )
        }.isGrpcNotFound()
    }

    @Test
    fun `update inventory level for soft deleted products`() {
        val product = buildProduct()
        val productOptionToken = product.options[0].token!!
        brandUser.updateProduct(
            product.toBrandProductUpdate().apply {
                copy(
                    options = options.filter { it.token != productOptionToken },
                )
            },
        )

        clock.advance(42, TimeUnit.DAYS)

        assertThat(
            catalogsInventoryClient.internalResetAvailableInventoryLevels(
                brandToken,
                optionInventory(productOptionToken, 42),
            ),
        ).isNotNull()

        transactor.callPrimaryReadOnly { session ->
            assertThat(ProductOptionInventoryUnitQueries.findByToken(session, productOptionToken).replicatedOnHandUnits)
                .isQuantity(42)
        }

        clock.advance(42, TimeUnit.DAYS)
        assertThat(
            catalogsInventoryClient.internalResetAvailableInventoryLevels(
                brandToken,
                optionInventory(productOptionToken, 0),
            ),
        ).isNotNull()

        transactor.callPrimaryReadOnly { session ->
            assertThat(ProductOptionInventoryUnitQueries.findByToken(session, productOptionToken).replicatedOnHandUnits)
                .isQuantity(0)
        }
    }

    @Test
    fun `redundant inventory count updates are skipped`() {
        val product = buildProduct()
        val productOptionToken = product.options[0].token!!

        val firstUpdateTime = clock.currentDateTime()
        clock.advance(42, TimeUnit.DAYS)

        assertThat(
            catalogsInventoryClient.internalResetAvailableInventoryLevels(
                brandToken,
                optionInventory(productOptionToken, 42),
            ),
        ).isNotNull()

        clock.advance(42, TimeUnit.DAYS)
        assertThat(
            catalogsInventoryClient.internalResetAvailableInventoryLevels(
                brandToken,
                optionInventory(productOptionToken, 42),
            ),
        ).isNotNull()

        transactor.callPrimaryReadOnly { session ->
            val optionInventory = ProductOptionInventoryUnitQueries.findByToken(session, productOptionToken)
            assertThat(optionInventory.replicatedOnHandUnits).isQuantity(42)
        }
    }

    @Test
    @RunJobs
    fun `syncs inventory as available inventory on faire`() {
        val product = buildProduct()
        val productOptionToken = product.options[0].token!!.toToken<PRODUCT_OPTION>()

        catalogsInventoryClient.internalResetAvailableInventoryLevels(
            brandToken,
            optionInventory(productOptionToken.id, 10),
        )

        orderInventoryTestUtils.assertInventoryQuantities(
            productOptionToken = productOptionToken,
            expectedOnHandUnits = 10,
            expectedCommittedUnits = 0,
            expectedAvailableUnits = 10,
        )

        // commit 5 units as if a retailer placed an order
        inventoryServiceClient.adjustInventoryUnits(
            idempotenceToken = "foo",
            productToken = product.token!!.toToken(),
            adjustments = listOf(
                InventoryServiceClient.OptionAdjustment(
                    productOptionToken = productOptionToken,
                    onHandAdjustment = null,
                    committedAdjustment = InventoryAdjustment.Adjustment(5),
                ),
            ),
        )

        orderInventoryTestUtils.assertInventoryQuantities(
            productOptionToken = productOptionToken,
            expectedOnHandUnits = 10,
            expectedCommittedUnits = 5,
            expectedAvailableUnits = 5,
        )

        val latestUpdateTime = clock.currentDateTime()
        catalogsInventoryClient.internalResetAvailableInventoryLevels(
            brandToken,
            optionInventory(productOptionToken.id, 10),
        )

        orderInventoryTestUtils.assertInventoryQuantities(
            productOptionToken = productOptionToken,
            expectedOnHandUnits = 15, // 15 because sync available as 10
            expectedCommittedUnits = 5,
            expectedAvailableUnits = 10,
        )

        // Redundant Update
        clock.advance(7, TimeUnit.DAYS)
        catalogsInventoryClient.internalResetAvailableInventoryLevels(
            brandToken,
            optionInventory(productOptionToken.id, 10),
        )

        transactor.callPrimaryReadOnly { session ->
            val optionInventory = ProductOptionInventoryUnitQueries.findByToken(session, productOptionToken)
            assertThat(optionInventory.replicatedOnHandUnits).isQuantity(15)
        }
    }

    @Test
    fun `accepts changeSource parameter`() {
        val product = buildProduct()
        val productOptionToken = product.options[0].token!!

        productChangeSourceContext.reset()

        val changeSource = ProductCreationSourceProto(
            createdBy = Product.CreatedBy.BRAND,
            createdWith = Product.CreatedWith.EXTERNAL_API,
        )

        assertThat(
            catalogsInventoryClient.internalResetAvailableInventoryLevels(
                brandToken,
                optionInventory(productOptionToken, 42),
                changeSource = changeSource,
            ),
        ).isNotNull()

        transactor.callPrimaryReadOnly { session ->
            assertThat(ProductOptionInventoryUnitQueries.findByToken(session, productOptionToken).replicatedOnHandUnits)
                .isQuantity(42)
        }

        assertThat(productChangeSourceContext.changeSourcesSet).containsExactly(
            ProductCreationSource.fromProto(changeSource),
            null, // cleaned after execution
        )
    }

    private fun buildProduct(): Product {
        return productBuilderProvider.get()
            .setUnitMultiplier(5)
            .setName("Jalebi Fafda")
            .setDescription("😋 Yum 😋")
            .setImages(listOf(Image(url = "https://haha.com/hihi", type = Image.Type.HERO)))
            .addProductOption(listOf(ProductVariation("sides", "Sambharo")), "sambharo")
            .addProductOption(listOf(ProductVariation("sides", "Chilli peppers")), "chilli-peppers")
            .addProductOption(listOf(ProductVariation("sides", "Chutney")), "chutney")
            .build(brand)
    }
}

private fun optionInventory(productOptionToken: String?, onHandQuantity: Long?): OptionInventory {
    return OptionInventory(
        productOptionToken = productOptionToken!!,
        availableQuantity = InventoryQuantity.fromNullableLong(onHandQuantity).toProto(),
    )
}

private fun Throwable?.rootCause(): Throwable? {
    var current = this
    while (current?.cause != null) {
        current = current.cause
    }
    return current
}
