package com.faire.fulfillment.jobs

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.products.inventory.InventoryServiceClient
import com.faire.catalogs.proto.GetProductOptionFulfillmentStrategiesResponse
import com.faire.catalogs.proto.ListProductsRequest
import com.faire.catalogs.proto.ListProductsResponse
import com.faire.catalogs.proto.UpdateProductOptionFulfillmentStrategiesRequest
import com.faire.common.Randoms
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.KReadOnlySessionCall
import com.faire.persistence.Transactor
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryIdempotenceTokenComputer
import com.faire.products.inventory.InventoryQuantity
import com.faire.proto.data.Product
import com.faire.proto.data.ProductOption
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE
import com.faire.shipping.fulfillment.jobs.FulfillmentSyncBundleInventoryJob
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentProductVendorMatchesQueries
import com.faire.shipping.fulfillment.persistence.queries.ProductVendorMatch
import com.faire.shipping.fulfillment.persistence.redis.FulfillmentInventorySyncPauseStore
import com.faire.shipping.fulfillment.service.FulfillmentInventorySyncApplier
import com.faire.shipping.fulfillment.service.FulfillmentMultiLocationContext
import com.faire.shipping.fulfillment.service.FulfillmentMultiLocationContextResolver
import com.faire.shipping.fulfillment.service.FulfillmentSyncCatalogProductsFetcher
import com.faire.shipping.fulfillment.service.FulfillmentSyncDecisionWriter
import com.faire.shipping.fulfillment.service.FulfillmentSyncOptionStateFetcher
import com.faire.shipping.fulfillment.service.FulfillmentVendorClient
import com.faire.shipping.fulfillment.service.VendorBundle
import com.faire.shipping.fulfillment.service.VendorBundleComponent
import com.faire.shipping.proto.FulfillmentVendor
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentSyncBundleInventoryJobHandlerTest {
    private val transactor = mockk<Transactor>()
    private val catalogsServiceClient = mockk<CatalogsServiceClient>()
    private val inventoryServiceClient = mockk<InventoryServiceClient>()
    private val inventorySyncPauseStore = mockk<FulfillmentInventorySyncPauseStore> {
        every { isPaused(any()) } returns false
    }
    private val inventoryIdempotenceTokenComputerFactory = mockk<InventoryIdempotenceTokenComputer.Factory>()
    private val fulfillmentVendorClient = mockk<FulfillmentVendorClient>()
    private val randoms = mockk<Randoms>(relaxed = true)
    private val multiLocationContextResolver = mockk<FulfillmentMultiLocationContextResolver>()

    private lateinit var handler: FulfillmentSyncBundleInventoryJobHandler

    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()
    private val bundleOptionToken = Token.generate<PRODUCT_OPTION>()
    private val bundleVendorInventoryId = "999"

    private val inventoryResetCalls = mutableListOf<InventoryResetCall>()
    private val fulfillmentStrategyUpdateCalls = mutableListOf<UpdateProductOptionFulfillmentStrategiesRequest>()

    data class InventoryResetCall(
        val productToken: Token<PRODUCT>,
        val quantities: List<InventoryServiceClient.OptionQuantity>,
        val changeSource: ProductCreationSource?,
        val inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    )

    @BeforeEach
    fun setup() {
        inventoryResetCalls.clear()
        fulfillmentStrategyUpdateCalls.clear()

        every { transactor.callReplicaReadOnly(any<KReadOnlySessionCall<Any>>()) } answers {
            val block = firstArg<KReadOnlySessionCall<Any>>()
            block.invoke(mockk(relaxed = true))
        }

        every { inventoryServiceClient.resetInventoryUnits(any(), any(), any(), any(), any()) } answers {
            inventoryResetCalls.add(
                InventoryResetCall(
                    productToken = secondArg(),
                    quantities = thirdArg(),
                    changeSource = arg(3),
                    inventoryLocationToken = arg(4),
                ),
            )
        }

        every { multiLocationContextResolver.resolve(brandToken, any()) } returns FulfillmentMultiLocationContext(
            brandToken = brandToken,
            faireInventoryLocationToken = null,
        )

        every { catalogsServiceClient.updateProductOptionFulfillmentStrategies(any()) } answers {
            fulfillmentStrategyUpdateCalls.add(firstArg())
        }

        mockkObject(FulfillmentProductVendorMatchesQueries)
        every {
            FulfillmentProductVendorMatchesQueries.findByVendorInventoryIds(any(), any(), FulfillmentVendor.SHIPBOB)
        } returns listOf(
            ProductVendorMatch(
                token = Token.generate(),
                vendorInventoryId = bundleVendorInventoryId,
                productToken = productToken,
                productOptionToken = bundleOptionToken,
            ),
        )

        val inventoryIdempotenceTokenComputer = mockk<InventoryIdempotenceTokenComputer>()
        every { inventoryIdempotenceTokenComputerFactory.create(any()) } returns inventoryIdempotenceTokenComputer
        every { inventoryIdempotenceTokenComputer.computeIdempotenceToken(any(), any(), any(), any()) } returns "token"

        handler = FulfillmentSyncBundleInventoryJobHandler(
            transactor = transactor,
            catalogProductsFetcher = FulfillmentSyncCatalogProductsFetcher(catalogsServiceClient),
            inventoryIdempotenceTokenComputerFactory = inventoryIdempotenceTokenComputerFactory,
            fulfillmentVendorClient = fulfillmentVendorClient,
            inventorySyncApplier = FulfillmentInventorySyncApplier(
                optionStateFetcher = FulfillmentSyncOptionStateFetcher(catalogsServiceClient),
                decisionWriter = FulfillmentSyncDecisionWriter(catalogsServiceClient, inventoryServiceClient),
                multiLocationContextResolver = multiLocationContextResolver,
                inFlightQuantityReader = mockk(),
                inventorySyncPauseStore = inventorySyncPauseStore,
                settings = mockk(),
            ),
            inventorySyncPauseStore = inventorySyncPauseStore,
            randoms = randoms,
        )
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(FulfillmentProductVendorMatchesQueries)
    }

    @Test
    fun `handler computes bundle on-hand from components with unit multiplier and marks it fulfilled by Faire`() {
        setupBundle(
            components = listOf(
                VendorBundleComponent(quantityPerBundle = 2, onHandQuantity = 10), // 5 bundles
                VendorBundleComponent(quantityPerBundle = 1, onHandQuantity = 100),
            ),
        )
        setupCatalogs(unitMultiplier = 6L, currentStrategy = null)

        handler.handle(FulfillmentSyncBundleInventoryJob(brandToken))

        val call = inventoryResetCalls.single()
        assertThat(call.productToken).isEqualTo(productToken)
        assertThat(call.changeSource).isEqualTo(ProductCreationSource.FULFILLED_BY_FAIRE_SOURCE)
        with(call.quantities.single()) {
            assertThat(productOptionToken).isEqualTo(bundleOptionToken)
            // min(floor(10/2), floor(100/1)) = 5 bundles * 6 units per bundle = 30 units
            assertThat(onHandQuantity).isEqualTo(InventoryQuantity.Quantity.get(30))
        }
        assertThat(fulfillmentStrategyUpdateCalls.single().updates.single().fulfillmentStrategy)
            .isEqualTo(FULFILLED_BY_FAIRE)
    }

    @Test
    fun `handler hands a zero bundle back to the brand at zero when a component is out of stock`() {
        setupZeroBundle()
        setupCatalogs(unitMultiplier = 1L, currentStrategy = FULFILLED_BY_FAIRE)

        handler.handle(FulfillmentSyncBundleInventoryJob(brandToken))

        assertThat(inventoryResetCalls.single().quantities.single().onHandQuantity)
            .isEqualTo(InventoryQuantity.Quantity.get(0))
        assertThat(fulfillmentStrategyUpdateCalls.single().updates.single().fulfillmentStrategy)
            .isEqualTo(FULFILLED_BY_BRAND)
    }

    @Test
    fun `handler rethrows when an inventory write fails so the job is retried`() {
        setupBundle(
            components = listOf(VendorBundleComponent(quantityPerBundle = 1, onHandQuantity = 10)),
        )
        setupCatalogs(unitMultiplier = 1L, currentStrategy = null)
        every { inventoryServiceClient.resetInventoryUnits(any(), any(), any(), any(), any()) } throws RuntimeException("boom")

        assertThatThrownBy { handler.handle(FulfillmentSyncBundleInventoryJob(brandToken)) }
            .isInstanceOf(RuntimeException::class.java)
            .hasMessage("boom")
    }

    @Test
    fun `handler skips a paused brand without fetching bundles from the vendor`() {
        every { inventorySyncPauseStore.isPaused(brandToken) } returns true

        val jobRun = handler.handle(FulfillmentSyncBundleInventoryJob(brandToken))

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(inventoryResetCalls).isEmpty()
        verify(exactly = 0) { fulfillmentVendorClient.fetchBundleComponentInventory(any()) }
    }

    @Test
    fun `handler is a no-op when there are no bundles`() {
        every { fulfillmentVendorClient.fetchBundleComponentInventory(brandToken) } returns listOf()

        handler.handle(FulfillmentSyncBundleInventoryJob(brandToken))

        assertThat(inventoryResetCalls).isEmpty()
    }

    private fun setupZeroBundle() {
        setupBundle(
            components = listOf(
                VendorBundleComponent(quantityPerBundle = 1, onHandQuantity = 50),
                VendorBundleComponent(quantityPerBundle = 1, onHandQuantity = 0),
            ),
        )
    }

    private fun setupBundle(components: List<VendorBundleComponent>) {
        every { fulfillmentVendorClient.fetchBundleComponentInventory(brandToken) } returns listOf(
            VendorBundle(bundleVendorInventoryId = bundleVendorInventoryId, components = components),
        )
    }

    private fun setupCatalogs(
        unitMultiplier: Long,
        currentStrategy: ProductOptionFulfillmentStrategy?,
    ) {
        every { catalogsServiceClient.listProducts(any<ListProductsRequest>()) } returns ListProductsResponse(
            products = listOf(
                Product(
                    token = productToken.id,
                    brandToken = brandToken.id,
                    name = "Test Bundle",
                    unitMultiplier = unitMultiplier,
                    options = listOf(ProductOption(token = bundleOptionToken.id)),
                ),
            ),
        )
        every { catalogsServiceClient.getProductOptionFulfillmentStrategies(any()) } returns
            GetProductOptionFulfillmentStrategiesResponse(
                fulfillmentStrategies = if (currentStrategy != null) {
                    listOf(
                        GetProductOptionFulfillmentStrategiesResponse.ProductOptionFulfillmentStrategyEntry(
                            productOptionToken = bundleOptionToken.id,
                            fulfillmentStrategy = currentStrategy,
                        ),
                    )
                } else {
                    listOf()
                },
            )
    }
}
