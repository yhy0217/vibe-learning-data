package com.faire.fulfillment.jobs

import com.faire.api.isIllegalArgumentException
import com.faire.api.isNoSuchElement
import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.products.inventory.InventoryServiceClient
import com.faire.catalogs.proto.GetProductOptionFulfillmentStrategiesResponse
import com.faire.catalogs.proto.GetProductOptionFulfillmentStrategiesResponse.ProductOptionFulfillmentStrategyEntry
import com.faire.catalogs.proto.ListProductsRequest
import com.faire.catalogs.proto.ListProductsResponse
import com.faire.catalogs.proto.UpdateProductOptionFulfillmentStrategiesRequest
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toDateTime
import com.faire.common.toToken
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.MqJob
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
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE_MULTI_LOCATION
import com.faire.settings.FakeSettings
import com.faire.settings.FulfilledByFaireSetting
import com.faire.settings.FulfillmentSetting.ENABLE_FBF_INVENTORY_SYNC_IN_FLIGHT_FORMULA_261117
import com.faire.shipping.fulfillment.jobs.FulfillmentSyncInventoryPageJob
import com.faire.shipping.fulfillment.jobs.FulfillmentSyncPrepackInventoryJob
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentProductVendorMatches
import com.faire.shipping.fulfillment.persistence.entities.PrepackRecipe
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentProductVendorMatchesQueries
import com.faire.shipping.fulfillment.persistence.queries.ProductVendorMatch
import com.faire.shipping.fulfillment.persistence.redis.FulfillmentInventorySyncPauseStore
import com.faire.shipping.fulfillment.service.FulfillmentInFlightQuantityReader
import com.faire.shipping.fulfillment.service.FulfillmentInventorySyncApplier
import com.faire.shipping.fulfillment.service.FulfillmentMultiLocationContextResolver
import com.faire.shipping.fulfillment.service.FulfillmentSyncCatalogProductsFetcher
import com.faire.shipping.fulfillment.service.FulfillmentSyncDecisionWriter
import com.faire.shipping.fulfillment.service.FulfillmentSyncOptionStateFetcher
import com.faire.shipping.fulfillment.service.FulfillmentVendorClient
import com.faire.shipping.fulfillment.service.InventoryItem
import com.faire.shipping.persistence.entities.DbShippingInventoryLocation
import com.faire.shipping.persistence.queries.InventoryLocationQueries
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

private const val PREPACK_OPTION_QUANTITY = 2L

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentSyncInventoryPageJobHandlerTest {
    private val transactor = mockk<Transactor>()
    private val catalogsServiceClient = mockk<CatalogsServiceClient>()
    private val inventoryServiceClient = mockk<InventoryServiceClient>()
    private val inventorySyncPauseStore = mockk<FulfillmentInventorySyncPauseStore> {
        every { isPaused(any()) } returns false
    }
    private val inventoryIdempotenceTokenComputerFactory = mockk<InventoryIdempotenceTokenComputer.Factory>()
    private val fulfillmentVendorClient = mockk<FulfillmentVendorClient>()
    private val inFlightQuantityReader = mockk<FulfillmentInFlightQuantityReader>()
    private val jobPublisher = mockk<JobPublisher>()
    private val settings = FakeSettings.create(
        definitions = setOf(FulfilledByFaireSetting),
    )

    private lateinit var handler: FulfillmentSyncInventoryPageJobHandler

    private val brandToken: Token<BRAND> = "b_test_brand".toToken()
    private val productToken: Token<PRODUCT> = "p_test_product".toToken()
    private val productOptionToken: Token<PRODUCT_OPTION> = "po_test_option".toToken()
    private val faireLocationToken: Token<INVENTORY_LOCATION> = "il_faire_location".toToken()
    private val prepackRecipe = PrepackRecipe(mapOf(productOptionToken to PREPACK_OPTION_QUANTITY))

    private val inventoryResetCalls = mutableListOf<InventoryResetCall>()
    private val fulfillmentStrategyUpdateCalls = mutableListOf<UpdateProductOptionFulfillmentStrategiesRequest>()
    private val syncOperationCalls = mutableListOf<SyncOperation>()
    private val publishedPrepackJobs = mutableListOf<FulfillmentSyncPrepackInventoryJob>()
    private var prepackMatchesLookupCount = 0

    private enum class SyncOperation {
        INVENTORY_RESET,
        FULFILLMENT_STRATEGY_UPDATE,
    }

    data class InventoryResetCall(
        val idempotenceToken: String,
        val productToken: Token<PRODUCT>,
        val quantities: List<InventoryServiceClient.OptionQuantity>,
        val changeSource: ProductCreationSource? = null,
        val inventoryLocationToken: Token<INVENTORY_LOCATION>? = null,
    )

    @BeforeEach
    fun setup() {
        inventoryResetCalls.clear()
        fulfillmentStrategyUpdateCalls.clear()
        syncOperationCalls.clear()
        publishedPrepackJobs.clear()
        prepackMatchesLookupCount = 0

        every { transactor.callReplicaReadOnly(any<KReadOnlySessionCall<Any>>()) } answers {
            val block = firstArg<KReadOnlySessionCall<Any>>()
            block.invoke(mockk(relaxed = true))
        }
        every { jobPublisher.publishInBatch(any<List<MqJob>>()) } answers {
            val jobs = firstArg<List<MqJob>>()
            publishedPrepackJobs.addAll(jobs.filterIsInstance<FulfillmentSyncPrepackInventoryJob>())
        }

        every {
            inventoryServiceClient.resetInventoryUnits(any(), any(), any(), any(), any())
        } answers {
            syncOperationCalls.add(SyncOperation.INVENTORY_RESET)
            inventoryResetCalls.add(
                InventoryResetCall(
                    idempotenceToken = firstArg(),
                    productToken = secondArg(),
                    quantities = thirdArg(),
                    changeSource = arg(3),
                    inventoryLocationToken = arg(4),
                ),
            )
        }

        every {
            catalogsServiceClient.updateProductOptionFulfillmentStrategies(any())
        } answers {
            syncOperationCalls.add(SyncOperation.FULFILLMENT_STRATEGY_UPDATE)
            fulfillmentStrategyUpdateCalls.add(firstArg())
        }

        mockkObject(FulfillmentProductVendorMatchesQueries)
        mockkObject(InventoryLocationQueries)

        every {
            FulfillmentProductVendorMatchesQueries.findPrepackMatchesByProductTokens(
                any(),
                FulfillmentVendor.SHIPBOB,
                any(),
                any(),
            )
        } answers {
            prepackMatchesLookupCount++
            listOf()
        }

        val inventoryIdempotenceTokenComputer = mockk<InventoryIdempotenceTokenComputer>()
        every { inventoryIdempotenceTokenComputerFactory.create(any()) } returns inventoryIdempotenceTokenComputer
        every { inventoryIdempotenceTokenComputer.computeIdempotenceToken(any(), any(), any(), any()) } answers {
            "test-idempotence-token|${arg<Token<INVENTORY_LOCATION>?>(3)?.id}"
        }

        handler = FulfillmentSyncInventoryPageJobHandler(
            transactor = transactor,
            catalogProductsFetcher = FulfillmentSyncCatalogProductsFetcher(catalogsServiceClient),
            inventoryIdempotenceTokenComputerFactory = inventoryIdempotenceTokenComputerFactory,
            fulfillmentVendorClient = fulfillmentVendorClient,
            inventorySyncApplier = FulfillmentInventorySyncApplier(
                optionStateFetcher = FulfillmentSyncOptionStateFetcher(catalogsServiceClient),
                decisionWriter = FulfillmentSyncDecisionWriter(catalogsServiceClient, inventoryServiceClient),
                multiLocationContextResolver = FulfillmentMultiLocationContextResolver(transactor),
                inFlightQuantityReader = inFlightQuantityReader,
                inventorySyncPauseStore = inventorySyncPauseStore,
                settings = settings,
            ),
            inventorySyncPauseStore = inventorySyncPauseStore,
            jobPublisher = jobPublisher,
        )
        settings.writeSingleValue(ENABLE_FBF_INVENTORY_SYNC_IN_FLIGHT_FORMULA_261117, false)
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(FulfillmentProductVendorMatchesQueries)
        unmockkObject(InventoryLocationQueries)
    }

    @Test
    fun `handler syncs inventory with unit multiplier applied`() {
        val inventoryItems = listOf(
            InventoryItem(
                vendorInventoryId = "12345",
                sku = "po_test_option",
                onHandQuantity = 5,
                committedQuantity = 1,
            ),
        )

        setupProductVendorMatchesMock("12345")
        setupCatalogsServiceMock(unitMultiplier = 6L)
        setupFulfillmentVendorClientMock(inventoryItems)

        handler.handle(
            FulfillmentSyncInventoryPageJob(
                brandToken = brandToken,
                inventoryItems = inventoryItems,
                pageIndex = 0,
            ),
        )
        val call = inventoryResetCalls.single()
        assertThat(call.productToken).isEqualTo(productToken)
        assertThat(call.quantities.single().productOptionToken).isEqualTo(productOptionToken)
        // 5 cases * 6 units per case = 30 units
        assertThat(call.quantities.single().onHandQuantity).isEqualTo(InventoryQuantity.Quantity.get(30))

        val fulfillmentStrategyUpdateRequest = fulfillmentStrategyUpdateCalls.single()
        assertThat(fulfillmentStrategyUpdateRequest.updates).hasSize(1)
        val update = fulfillmentStrategyUpdateRequest.updates.single()
        assertThat(update.productOptionToken).isEqualTo(productOptionToken.id)
        assertThat(update.fulfillmentStrategy).isEqualTo(FULFILLED_BY_FAIRE)
    }

    @Test
    fun `handler skips a paused brand without reading matches or fetching from ShipBob`() {
        every { inventorySyncPauseStore.isPaused(brandToken) } returns true

        val jobRun = handler.handle(
            FulfillmentSyncInventoryPageJob(
                brandToken = brandToken,
                vendorInventoryIds = listOf("12345"),
                pageIndex = 0,
            ),
        )

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(inventoryResetCalls).isEmpty()
        assertThat(publishedPrepackJobs).isEmpty()
        verify(exactly = 0) { transactor.callReplicaReadOnly(any<KReadOnlySessionCall<Any>>()) }
    }

    @Test
    fun `handler reads in flight cases before fetching inventory from ShipBob`() {
        val inventoryItems = listOf(
            InventoryItem(
                vendorInventoryId = "12345",
                sku = "po_test_option",
                onHandQuantity = 5,
                committedQuantity = 1,
            ),
        )
        settings.writeSingleValue(ENABLE_FBF_INVENTORY_SYNC_IN_FLIGHT_FORMULA_261117, true)
        val calls = mutableListOf<String>()
        every {
            inFlightQuantityReader.sumUnshippedCasesByVendorMatch(any())
        } answers {
            calls.add("in flight read")
            mapOf()
        }
        every { fulfillmentVendorClient.fetchVendorInventoryByIds(brandToken, any()) } answers {
            calls.add("ShipBob fetch")
            inventoryItems
        }
        setupProductVendorMatchesMock("12345")
        setupCatalogsServiceMock(unitMultiplier = 6L)

        handler.handle(
            FulfillmentSyncInventoryPageJob(brandToken = brandToken, inventoryItems = inventoryItems, pageIndex = 0),
        )

        assertThat(calls).containsExactly("in flight read", "ShipBob fetch")
    }

    @Test
    fun `handler skips unmatched inventory items`() {
        val inventoryItems = listOf(
            InventoryItem(
                vendorInventoryId = "12345",
                sku = "po_matched",
                onHandQuantity = 10,
                committedQuantity = 0,
            ),
            InventoryItem(
                vendorInventoryId = "99999",
                sku = "po_unmatched",
                onHandQuantity = 20,
                committedQuantity = 0,
            ),
        )

        setupProductVendorMatchesMock("12345")
        setupCatalogsServiceMock(unitMultiplier = 1L)
        setupFulfillmentVendorClientMock(inventoryItems)

        handler.handle(
            FulfillmentSyncInventoryPageJob(
                brandToken = brandToken,
                inventoryItems = inventoryItems,
                pageIndex = 0,
            ),
        )

        val call = inventoryResetCalls.single()
        assertThat(call.productToken).isEqualTo(productToken)
        assertThat(call.quantities.single().productOptionToken).isEqualTo(productOptionToken)
        assertThat(call.quantities.single().onHandQuantity).isEqualTo(InventoryQuantity.Quantity.get(10))

        val fulfillmentStrategyUpdateRequest = fulfillmentStrategyUpdateCalls.single()
        assertThat(fulfillmentStrategyUpdateRequest.updates).hasSize(1)
        val update = fulfillmentStrategyUpdateRequest.updates.single()
        assertThat(update.productOptionToken).isEqualTo(productOptionToken.id)
        assertThat(update.fulfillmentStrategy).isEqualTo(FULFILLED_BY_FAIRE)
    }

    @Test
    fun `handler passes FULFILLED_BY_FAIRE change source for auditing`() {
        val inventoryItems = listOf(
            InventoryItem(
                vendorInventoryId = "12345",
                sku = "po_test_option",
                onHandQuantity = 10,
                committedQuantity = 0,
            ),
        )

        setupProductVendorMatchesMock("12345")
        setupCatalogsServiceMock(unitMultiplier = 1L)
        setupFulfillmentVendorClientMock(inventoryItems)

        handler.handle(
            FulfillmentSyncInventoryPageJob(
                brandToken = brandToken,
                inventoryItems = inventoryItems,
                pageIndex = 0,
            ),
        )

        with(inventoryResetCalls.single()) {
            assertThat(changeSource).isEqualTo(ProductCreationSource.FULFILLED_BY_FAIRE_SOURCE)
            assertThat(changeSource?.createdBy).isEqualTo(Product.CreatedBy.FAIRE)
            assertThat(changeSource?.createdByUserToken).isNull()
            assertThat(changeSource?.createdWith).isEqualTo(Product.CreatedWith.FULFILLED_BY_FAIRE)
        }
    }

    @Test
    fun `handler syncs inventory with unit multiplier applied using vendorInventoryIds`() {
        val inventoryItems = listOf(
            InventoryItem(
                vendorInventoryId = "12345",
                sku = "po_test_option",
                onHandQuantity = 5,
                committedQuantity = 1,
            ),
        )

        setupProductVendorMatchesMock("12345")
        setupCatalogsServiceMock(unitMultiplier = 6L)
        setupFulfillmentVendorClientMock(inventoryItems)

        handler.handle(
            FulfillmentSyncInventoryPageJob(
                brandToken = brandToken,
                vendorInventoryIds = listOf("12345"),
                pageIndex = 0,
            ),
        )

        val call = inventoryResetCalls.single()
        assertThat(call.productToken).isEqualTo(productToken)
        assertThat(call.quantities.single().productOptionToken).isEqualTo(productOptionToken)
        // 5 cases * 6 units per case = 30 units
        assertThat(call.quantities.single().onHandQuantity).isEqualTo(InventoryQuantity.Quantity.get(30))
    }

    @Test
    fun `handler hands a zero option fulfilled by faire back to the brand at zero`() {
        runZeroInventorySync(currentStrategy = FULFILLED_BY_FAIRE)

        assertThat(inventoryResetCalls.single().quantities.single().onHandQuantity)
            .isEqualTo(InventoryQuantity.Quantity.get(0))
        assertThat(fulfillmentStrategyUpdateCalls.single().updates.single().fulfillmentStrategy)
            .isEqualTo(FULFILLED_BY_BRAND)
        assertThat(syncOperationCalls).containsExactly(
            SyncOperation.INVENTORY_RESET,
            SyncOperation.FULFILLMENT_STRATEGY_UPDATE,
        )
    }

    @Test
    fun `handler leaves a zero option that is fulfilled by the brand untouched`() {
        runZeroInventorySync(currentStrategy = FULFILLED_BY_BRAND)

        assertThat(inventoryResetCalls).isEmpty()
        assertThat(fulfillmentStrategyUpdateCalls).isEmpty()
    }

    @Test
    fun `handler leaves a zero option that has no fulfillment strategy yet untouched`() {
        runZeroInventorySync(currentStrategy = null)

        assertThat(inventoryResetCalls).isEmpty()
        assertThat(fulfillmentStrategyUpdateCalls).isEmpty()
    }

    @Test
    fun `handler hands a zero option back to the brand when the product allows sales when out of stock`() {
        runZeroInventorySync(currentStrategy = FULFILLED_BY_FAIRE, allowSalesWhenOutOfStock = true)

        assertThat(inventoryResetCalls.single().quantities.single().onHandQuantity)
            .isEqualTo(InventoryQuantity.Untracked)
        assertThat(fulfillmentStrategyUpdateCalls.single().updates.single().fulfillmentStrategy)
            .isEqualTo(FULFILLED_BY_BRAND)
    }

    @Test
    fun `handler updates inventory when inventory is non-zero regardless of current fulfillment strategy`() {
        val inventoryItems = listOf(
            InventoryItem(
                vendorInventoryId = "12345",
                sku = "po_test_option",
                onHandQuantity = 10,
                committedQuantity = 0,
            ),
        )

        setupProductVendorMatchesMock("12345")
        setupCatalogsServiceMock(unitMultiplier = 1L, currentStrategy = FULFILLED_BY_BRAND)
        setupFulfillmentVendorClientMock(inventoryItems)

        handler.handle(
            FulfillmentSyncInventoryPageJob(
                brandToken = brandToken,
                inventoryItems = inventoryItems,
                pageIndex = 0,
            ),
        )

        assertThat(inventoryResetCalls.single().quantities.single().onHandQuantity)
            .isEqualTo(InventoryQuantity.Quantity.get(10))
        assertThat(fulfillmentStrategyUpdateCalls.single().updates.single().fulfillmentStrategy)
            .isEqualTo(FULFILLED_BY_FAIRE)
    }

    @Test
    fun `handler writes only the options that need syncing for a product in one write`() {
        val productOptionToken2: Token<PRODUCT_OPTION> = "po_test_option_2".toToken()

        val inventoryItems = listOf(
            InventoryItem(
                vendorInventoryId = "12345",
                sku = "po_test_option",
                onHandQuantity = 0,
                committedQuantity = 0,
            ),
            InventoryItem(
                vendorInventoryId = "67890",
                sku = "po_test_option_2",
                onHandQuantity = 5,
                committedQuantity = 0,
            ),
        )

        every {
            FulfillmentProductVendorMatchesQueries.findByVendorInventoryIds(any(), any(), FulfillmentVendor.SHIPBOB)
        } answers {
            listOf(
                ProductVendorMatch(
                    token = Token.generate(),
                    vendorInventoryId = "12345",
                    productToken = productToken,
                    productOptionToken = productOptionToken,
                ),
                ProductVendorMatch(
                    token = Token.generate(),
                    vendorInventoryId = "67890",
                    productToken = productToken,
                    productOptionToken = productOptionToken2,
                ),
            )
        }

        every { catalogsServiceClient.listProducts(any<ListProductsRequest>()) } returns ListProductsResponse(
            products = listOf(
                Product(
                    token = productToken.id,
                    brandToken = brandToken.id,
                    name = "Test Product",
                    unitMultiplier = 1L,
                    options = listOf(
                        ProductOption(token = productOptionToken.id),
                        ProductOption(token = productOptionToken2.id),
                    ),
                ),
            ),
        )
        setupFulfillmentStrategiesMock(currentStrategy = FULFILLED_BY_BRAND)
        setupFulfillmentVendorClientMock(inventoryItems)

        handler.handle(
            FulfillmentSyncInventoryPageJob(
                brandToken = brandToken,
                inventoryItems = inventoryItems,
                pageIndex = 0,
            ),
        )

        val quantities = inventoryResetCalls.single().quantities
        assertThat(quantities).hasSize(1)
        assertThat(quantities.single().productOptionToken).isEqualTo(productOptionToken2)
        assertThat(quantities.single().onHandQuantity).isEqualTo(InventoryQuantity.Quantity.get(5))
        assertThat(fulfillmentStrategyUpdateCalls.single().updates).hasSize(1)
        assertThat(fulfillmentStrategyUpdateCalls.single().updates.single().productOptionToken)
            .isEqualTo(productOptionToken2.id)
        assertThat(fulfillmentStrategyUpdateCalls.single().updates.single().fulfillmentStrategy)
            .isEqualTo(FULFILLED_BY_FAIRE)
    }

    @Test
    fun `handler skips soft-deleted products and options`() {
        fun inventoryItem(vendorInventoryId: String): InventoryItem = InventoryItem(
            vendorInventoryId = vendorInventoryId,
            sku = null,
            onHandQuantity = 5,
            committedQuantity = 0,
        )
        fun vendorMatch(
            vendorInventoryId: String,
            matchProductToken: Token<PRODUCT>,
            matchOptionToken: Token<PRODUCT_OPTION>,
        ): ProductVendorMatch = ProductVendorMatch(
            token = Token.generate(),
            vendorInventoryId = vendorInventoryId,
            productToken = matchProductToken,
            productOptionToken = matchOptionToken,
        )

        val activeVendorInventoryId = "vendor-active"
        val deletedOptionVendorInventoryId = "vendor-deleted-option"
        val deletedProductVendorInventoryId = "vendor-deleted-product"
        val deletedOptionToken = Token.generate<PRODUCT_OPTION>()
        val deletedProductToken = Token.generate<PRODUCT>()
        val deletedProductOptionToken = Token.generate<PRODUCT_OPTION>()

        val inventoryItems = listOf(
            inventoryItem(activeVendorInventoryId),
            inventoryItem(deletedOptionVendorInventoryId),
            inventoryItem(deletedProductVendorInventoryId),
        )
        every {
            FulfillmentProductVendorMatchesQueries.findByVendorInventoryIds(any(), any(), FulfillmentVendor.SHIPBOB)
        } returns listOf(
            vendorMatch(activeVendorInventoryId, productToken, productOptionToken),
            vendorMatch(deletedOptionVendorInventoryId, productToken, deletedOptionToken),
            vendorMatch(deletedProductVendorInventoryId, deletedProductToken, deletedProductOptionToken),
        )
        every { catalogsServiceClient.listProducts(any<ListProductsRequest>()) } returns ListProductsResponse(
            products = listOf(
                Product(
                    token = productToken.id,
                    brandToken = brandToken.id,
                    unitMultiplier = 1L,
                    options = listOf(
                        ProductOption(token = productOptionToken.id),
                        ProductOption(
                            token = deletedOptionToken.id,
                            lifecycleState = Product.LifecycleState.SOFT_DELETED,
                        ),
                    ),
                ),
                Product(
                    token = deletedProductToken.id,
                    brandToken = brandToken.id,
                    unitMultiplier = 1L,
                    lifecycleState = Product.LifecycleState.SOFT_DELETED,
                    options = listOf(ProductOption(token = deletedProductOptionToken.id)),
                ),
            ),
        )
        setupFulfillmentStrategiesMock(currentStrategy = null)
        setupFulfillmentVendorClientMock(inventoryItems)

        handler.handle(
            FulfillmentSyncInventoryPageJob(
                brandToken = brandToken,
                inventoryItems = inventoryItems,
                pageIndex = 0,
            ),
        )

        val call = inventoryResetCalls.single()
        assertThat(call.productToken).isEqualTo(productToken)
        assertThat(call.quantities.single().productOptionToken).isEqualTo(productOptionToken)
        assertThat(fulfillmentStrategyUpdateCalls.single().updates.single().productOptionToken)
            .isEqualTo(productOptionToken.id)
    }

    @Test
    fun `handler keeps a fulfilled by faire option on the brand location when multi location is enabled`() {
        setupMultiLocation(faireLocationTokens = listOf(faireLocationToken))

        runSync(onHandQuantity = 5, unitMultiplier = 6L, currentStrategy = FULFILLED_BY_FAIRE)

        val call = inventoryResetCalls.single()
        assertThat(call.inventoryLocationToken).isNull()
        // 5 cases * 6 units per case = 30 units
        assertThat(call.quantities.single().onHandQuantity).isEqualTo(InventoryQuantity.Quantity.get(30))
        assertThat(fulfillmentStrategyUpdateCalls.single().updates.single().fulfillmentStrategy)
            .isEqualTo(FULFILLED_BY_FAIRE)
    }

    @Test
    fun `handler only writes the faire location for an option that is already multi location`() {
        setupMultiLocation(faireLocationTokens = listOf(faireLocationToken))

        runSync(onHandQuantity = 7, currentStrategy = FULFILLED_BY_FAIRE_MULTI_LOCATION)

        val call = inventoryResetCalls.single()
        assertThat(call.inventoryLocationToken).isEqualTo(faireLocationToken)
        assertThat(call.quantities.single().onHandQuantity).isEqualTo(InventoryQuantity.Quantity.get(7))
        assertThat(fulfillmentStrategyUpdateCalls.single().updates.single().fulfillmentStrategy)
            .isEqualTo(FULFILLED_BY_FAIRE_MULTI_LOCATION)
    }

    @Test
    fun `handler keeps a zero multi location option multi location instead of handing it back to the brand`() {
        setupMultiLocation(faireLocationTokens = listOf(faireLocationToken))

        runSync(onHandQuantity = 0, currentStrategy = FULFILLED_BY_FAIRE_MULTI_LOCATION)

        val call = inventoryResetCalls.single()
        assertThat(call.inventoryLocationToken).isEqualTo(faireLocationToken)
        assertThat(call.quantities.single().onHandQuantity).isEqualTo(InventoryQuantity.Quantity.get(0))
        assertThat(fulfillmentStrategyUpdateCalls.single().updates.single().fulfillmentStrategy)
            .isEqualTo(FULFILLED_BY_FAIRE_MULTI_LOCATION)
    }

    @Test
    fun `handler hands a zero option fulfilled by faire back to the brand when multi location is enabled`() {
        setupMultiLocation(faireLocationTokens = listOf(faireLocationToken))

        runSync(onHandQuantity = 0, currentStrategy = FULFILLED_BY_FAIRE)

        val call = inventoryResetCalls.single()
        assertThat(call.inventoryLocationToken).isNull()
        assertThat(call.quantities.single().onHandQuantity).isEqualTo(InventoryQuantity.Quantity.get(0))
        assertThat(fulfillmentStrategyUpdateCalls.single().updates.single().fulfillmentStrategy)
            .isEqualTo(FULFILLED_BY_BRAND)
    }

    @Test
    fun `handler never switches an option fulfilled by the brand to multi location`() {
        setupMultiLocation(faireLocationTokens = listOf(faireLocationToken))

        runSync(onHandQuantity = 5, currentStrategy = FULFILLED_BY_BRAND)

        assertSingleLocationSync()
    }

    @Test
    fun `handler skips the faire location lookup when no option is multi location`() {
        setupMultiLocation(faireLocationTokens = listOf(faireLocationToken))

        runSync(onHandQuantity = 5, currentStrategy = FULFILLED_BY_FAIRE)

        assertSingleLocationSync()
        verify(exactly = 0) { InventoryLocationQueries.getInventoryLocationsForBrand(any(), any(), any()) }
    }

    @Test
    fun `handler fails without writing a multi location option when the brand has no faire inventory location`() {
        setupMultiLocation(faireLocationTokens = listOf())

        assertThatThrownBy { runSync(onHandQuantity = 5, currentStrategy = FULFILLED_BY_FAIRE_MULTI_LOCATION) }.isNoSuchElement()

        assertNothingWritten()
    }

    @Test
    fun `handler fails without writing a multi location option when the brand has more than one faire inventory location`() {
        setupMultiLocation(faireLocationTokens = listOf(faireLocationToken, Token.generate()))

        assertThatThrownBy { runSync(onHandQuantity = 5, currentStrategy = FULFILLED_BY_FAIRE_MULTI_LOCATION) }
            .isIllegalArgumentException()

        assertNothingWritten()
    }

    @Test
    fun `handler rethrows when the strategy update fails after the inventory is written and a rerun repeats the writes`() {
        setupMultiLocation(faireLocationTokens = listOf(faireLocationToken))
        every { catalogsServiceClient.updateProductOptionFulfillmentStrategies(any()) } throws RuntimeException("boom")

        assertThatThrownBy { runSync(onHandQuantity = 5, currentStrategy = FULFILLED_BY_FAIRE_MULTI_LOCATION) }
            .isInstanceOf(RuntimeException::class.java)
            .hasMessage("boom")

        val quantityByLocationBeforeFailure = inventoryResetCalls.associate {
            it.inventoryLocationToken to it.quantities.single().onHandQuantity
        }
        assertThat(quantityByLocationBeforeFailure).isEqualTo(
            mapOf(faireLocationToken to InventoryQuantity.Quantity.get(5)),
        )

        inventoryResetCalls.clear()
        every { catalogsServiceClient.updateProductOptionFulfillmentStrategies(any()) } answers {
            fulfillmentStrategyUpdateCalls.add(firstArg())
        }

        runSync(onHandQuantity = 5, currentStrategy = FULFILLED_BY_FAIRE_MULTI_LOCATION)

        assertThat(inventoryResetCalls.associate { it.inventoryLocationToken to it.quantities.single().onHandQuantity })
            .isEqualTo(quantityByLocationBeforeFailure)
        assertThat(fulfillmentStrategyUpdateCalls.single().updates.single().fulfillmentStrategy)
            .isEqualTo(FULFILLED_BY_FAIRE_MULTI_LOCATION)
    }

    @Test
    fun `handler defensively skips valid pack SKUs while syncing brand pack-prefixed SKUs`() {
        val packVendorMatchToken = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()
        val packMatchedOptionToken = Token.generate<PRODUCT_OPTION>()
        val brandPackSkuOptionToken = Token.generate<PRODUCT_OPTION>()
        val inventoryItems = listOf(
            inventoryItem("pack-inv-1", "pack-${packVendorMatchToken.id}", 4),
            inventoryItem("brand-pack-inv", "pack-of-6", 8),
            inventoryItem("12345", productOptionToken.id, 10),
        )
        stubMultiOptionProduct(
            optionByVendorInventoryId = mapOf(
                "pack-inv-1" to packMatchedOptionToken,
                "brand-pack-inv" to brandPackSkuOptionToken,
                "12345" to productOptionToken,
            ),
            inventoryItems = inventoryItems,
        )

        handler.handle(
            FulfillmentSyncInventoryPageJob(
                brandToken = brandToken,
                vendorInventoryIds = inventoryItems.map { it.vendorInventoryId },
                pageIndex = 0,
                hasPrepackSyncConfig = false,
            ),
        )

        val quantitiesByOption = inventoryResetCalls.single().quantities.associate {
            it.productOptionToken to it.onHandQuantity
        }
        assertThat(quantitiesByOption).isEqualTo(
            mapOf(
                brandPackSkuOptionToken to InventoryQuantity.Quantity.get(8),
                productOptionToken to InventoryQuantity.Quantity.get(10),
            ),
        )
        assertThat(prepackMatchesLookupCount).isEqualTo(0)
        assertThat(publishedPrepackJobs).isEmpty()
    }

    @Test
    fun `handler skips only prepack options on mixed-color product without enqueueing prepack jobs from loose SKUs`() {
        val openSizingOptionToken = Token.generate<PRODUCT_OPTION>()

        val inventoryItems = listOf(
            inventoryItem("inv-prepack", productOptionToken.id, 0),
            inventoryItem("inv-open-sizing", openSizingOptionToken.id, 7),
        )
        stubMultiOptionProduct(
            optionByVendorInventoryId = mapOf(
                "inv-prepack" to productOptionToken,
                "inv-open-sizing" to openSizingOptionToken,
            ),
            inventoryItems = inventoryItems,
        )
        stubActivePrepackMatch(recipe = prepackRecipe)

        runPrepackSync(inventoryItems)

        with(inventoryResetCalls.single().quantities.single()) {
            assertThat(productOptionToken).isEqualTo(openSizingOptionToken)
            assertThat(onHandQuantity).isEqualTo(InventoryQuantity.Quantity.get(7))
        }
        assertThat(prepackMatchesLookupCount).isEqualTo(1)
        assertThat(publishedPrepackJobs).isEmpty()
    }

    @Test
    fun `handler batches deduplicated prepack product tokens from pack SKUs when hasPrepackSyncConfig is true`() {
        val productTokens = (1..25).map { Token.generate<PRODUCT>() }
        val packItems = productTokens.mapIndexed { index, token ->
            val matchToken = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()
            val vendorInventoryId = "pack-inv-$index"
            inventoryItem(vendorInventoryId, "pack-${matchToken.id}", 4) to ProductVendorMatch(
                token = matchToken,
                vendorInventoryId = vendorInventoryId,
                productToken = token,
                productOptionToken = null,
                prepackRecipe = PrepackRecipe(mapOf(Token.generate<PRODUCT_OPTION>() to 2L)),
            )
        }
        val duplicateProductMatchToken = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()
        val duplicatePackItem = inventoryItem("pack-inv-dup", "pack-${duplicateProductMatchToken.id}", 2)
        val duplicatePackMatch = ProductVendorMatch(
            token = duplicateProductMatchToken,
            vendorInventoryId = "pack-inv-dup",
            productToken = productTokens.first(),
            productOptionToken = null,
            prepackRecipe = PrepackRecipe(mapOf(Token.generate<PRODUCT_OPTION>() to 3L)),
        )
        val looseWithPackSkuMatchToken = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()
        val looseWithPackSkuItem = inventoryItem("loose-pack-sku", "pack-${looseWithPackSkuMatchToken.id}", 5)
        val looseWithPackSkuMatch = ProductVendorMatch(
            token = looseWithPackSkuMatchToken,
            vendorInventoryId = "loose-pack-sku",
            productToken = Token.generate(),
            productOptionToken = Token.generate(),
            prepackRecipe = null,
        )
        val allItems = packItems.map { it.first } + duplicatePackItem + looseWithPackSkuItem
        val allMatches = packItems.map { it.second } + duplicatePackMatch + looseWithPackSkuMatch

        every {
            FulfillmentProductVendorMatchesQueries.findByVendorInventoryIds(any(), any(), FulfillmentVendor.SHIPBOB)
        } returns allMatches

        runPrepackSync(allItems)

        assertNothingWritten()
        assertThat(publishedPrepackJobs).containsExactly(
            FulfillmentSyncPrepackInventoryJob(
                brandToken = brandToken,
                productTokens = productTokens.subList(0, 20),
            ),
            FulfillmentSyncPrepackInventoryJob(
                brandToken = brandToken,
                productTokens = productTokens.subList(20, 25),
            ),
        )
    }

    @Test
    fun `handler does not publish prepack jobs from pack SKUs when hasPrepackSyncConfig is false`() {
        val packMatchToken = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()
        val packItem = inventoryItem("pack-inv-1", "pack-${packMatchToken.id}", 4)
        every {
            FulfillmentProductVendorMatchesQueries.findByVendorInventoryIds(any(), any(), FulfillmentVendor.SHIPBOB)
        } returns listOf(
            ProductVendorMatch(
                token = packMatchToken,
                vendorInventoryId = "pack-inv-1",
                productToken = productToken,
                productOptionToken = null,
                prepackRecipe = prepackRecipe,
            ),
        )
        setupFulfillmentVendorClientMock(listOf(packItem))

        handler.handle(
            FulfillmentSyncInventoryPageJob(
                brandToken = brandToken,
                vendorInventoryIds = listOf("pack-inv-1"),
                pageIndex = 0,
                hasPrepackSyncConfig = false,
            ),
        )

        assertNothingWritten()
        assertThat(publishedPrepackJobs).isEmpty()
    }

    private fun runPrepackSync(inventoryItems: List<InventoryItem>) {
        setupFulfillmentVendorClientMock(inventoryItems)
        handler.handle(
            FulfillmentSyncInventoryPageJob(
                brandToken = brandToken,
                vendorInventoryIds = inventoryItems.map { it.vendorInventoryId },
                pageIndex = 0,
                hasPrepackSyncConfig = true,
            ),
        )
    }

    private fun inventoryItem(
        vendorInventoryId: String,
        sku: String,
        onHandQuantity: Long,
    ): InventoryItem {
        return InventoryItem(
            vendorInventoryId = vendorInventoryId,
            sku = sku,
            onHandQuantity = onHandQuantity,
            committedQuantity = 0,
        )
    }

    private fun stubMultiOptionProduct(
        optionByVendorInventoryId: Map<String, Token<PRODUCT_OPTION>>,
        inventoryItems: List<InventoryItem>,
    ) {
        val matchesById = optionByVendorInventoryId.mapValues { (vendorInventoryId, optionToken) ->
            ProductVendorMatch(
                token = Token.generate(),
                vendorInventoryId = vendorInventoryId,
                productToken = productToken,
                productOptionToken = optionToken,
            )
        }
        every {
            FulfillmentProductVendorMatchesQueries.findByVendorInventoryIds(any(), any(), FulfillmentVendor.SHIPBOB)
        } answers {
            secondArg<Set<String>>().mapNotNull { matchesById[it] }
        }
        val optionTokens = optionByVendorInventoryId.values.distinct()
        every { catalogsServiceClient.listProducts(any<ListProductsRequest>()) } returns ListProductsResponse(
            products = listOf(
                Product(
                    token = productToken.id,
                    brandToken = brandToken.id,
                    name = "Test Product",
                    unitMultiplier = 1L,
                    options = optionTokens.map { ProductOption(token = it.id) },
                ),
            ),
        )
        every { catalogsServiceClient.getProductOptionFulfillmentStrategies(any()) } returns
            GetProductOptionFulfillmentStrategiesResponse(
                fulfillmentStrategies = optionTokens.map { optionToken ->
                    ProductOptionFulfillmentStrategyEntry(
                        productOptionToken = optionToken.id,
                        fulfillmentStrategy = FULFILLED_BY_FAIRE,
                    )
                },
            )
        setupFulfillmentVendorClientMock(inventoryItems)
    }

    private fun stubActivePrepackMatch(recipe: PrepackRecipe) {
        every {
            FulfillmentProductVendorMatchesQueries.findPrepackMatchesByProductTokens(
                any(),
                FulfillmentVendor.SHIPBOB,
                setOf(productToken),
                includeDeleted = false,
            )
        } answers {
            prepackMatchesLookupCount++
            listOf(
                DbFulfillmentProductVendorMatches(
                    token = Token.generate(),
                    fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                    productToken = productToken,
                    productOptionToken = null,
                    vendorProductId = "pack-prod-1",
                    vendorInventoryId = "pack-inv-1",
                    lastSyncedAt = 0L.toDateTime(),
                    prepackRecipe = recipe,
                ),
            )
        }
    }

    private fun assertSingleLocationSync() {
        val call = inventoryResetCalls.single()
        assertThat(call.inventoryLocationToken).isNull()
        assertThat(call.quantities.single().onHandQuantity).isEqualTo(InventoryQuantity.Quantity.get(5))
        assertThat(fulfillmentStrategyUpdateCalls.single().updates.single().fulfillmentStrategy)
            .isEqualTo(FULFILLED_BY_FAIRE)
    }

    private fun assertNothingWritten() {
        assertThat(inventoryResetCalls).isEmpty()
        assertThat(fulfillmentStrategyUpdateCalls).isEmpty()
    }

    private fun setupMultiLocation(faireLocationTokens: List<Token<INVENTORY_LOCATION>>) {
        every {
            InventoryLocationQueries.getInventoryLocationsForBrand(any(), brandToken, InventoryLocationManagedBy.FAIRE)
        } returns faireLocationTokens.map { locationToken ->
            mockk<DbShippingInventoryLocation> { every { token } returns locationToken }
        }
    }

    private fun runSync(
        onHandQuantity: Long,
        currentStrategy: ProductOptionFulfillmentStrategy?,
        unitMultiplier: Long = 1L,
    ) {
        val inventoryItems = listOf(
            InventoryItem(
                vendorInventoryId = "12345",
                sku = "po_test_option",
                onHandQuantity = onHandQuantity,
                committedQuantity = 0,
            ),
        )

        setupProductVendorMatchesMock("12345")
        setupCatalogsServiceMock(unitMultiplier = unitMultiplier, currentStrategy = currentStrategy)
        setupFulfillmentVendorClientMock(inventoryItems)

        handler.handle(
            FulfillmentSyncInventoryPageJob(
                brandToken = brandToken,
                inventoryItems = inventoryItems,
                pageIndex = 0,
            ),
        )
    }

    private fun runZeroInventorySync(
        currentStrategy: ProductOptionFulfillmentStrategy?,
        allowSalesWhenOutOfStock: Boolean = false,
    ) {
        val inventoryItems = listOf(
            InventoryItem(
                vendorInventoryId = "12345",
                sku = "po_test_option",
                onHandQuantity = 0,
                committedQuantity = 0,
            ),
        )

        setupProductVendorMatchesMock("12345")
        setupCatalogsServiceMock(
            unitMultiplier = 1L,
            currentStrategy = currentStrategy,
            allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
        )
        setupFulfillmentVendorClientMock(inventoryItems)

        handler.handle(
            FulfillmentSyncInventoryPageJob(
                brandToken = brandToken,
                inventoryItems = inventoryItems,
                pageIndex = 0,
            ),
        )
    }

    private fun setupProductVendorMatchesMock(vendorInventoryId: String) {
        every {
            FulfillmentProductVendorMatchesQueries.findByVendorInventoryIds(any(), any(), FulfillmentVendor.SHIPBOB)
        } answers {
            val requestedIds = secondArg<Set<String>>()
            if (vendorInventoryId in requestedIds) {
                listOf(
                    ProductVendorMatch(
                        token = Token.generate(),
                        vendorInventoryId = vendorInventoryId,
                        productToken = productToken,
                        productOptionToken = productOptionToken,
                    ),
                )
            } else {
                listOf()
            }
        }
    }

    private fun setupFulfillmentVendorClientMock(inventoryItems: List<InventoryItem>) {
        every {
            fulfillmentVendorClient.fetchVendorInventoryByIds(brandToken, any())
        } returns inventoryItems
    }

    private fun setupCatalogsServiceMock(
        unitMultiplier: Long?,
        currentStrategy: ProductOptionFulfillmentStrategy? = null,
        allowSalesWhenOutOfStock: Boolean = false,
    ) {
        every { catalogsServiceClient.listProducts(any<ListProductsRequest>()) } returns ListProductsResponse(
            products = listOf(
                Product(
                    token = productToken.id,
                    brandToken = brandToken.id,
                    name = "Test Product",
                    unitMultiplier = unitMultiplier,
                    allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
                    options = listOf(ProductOption(token = productOptionToken.id)),
                ),
            ),
        )
        setupFulfillmentStrategiesMock(currentStrategy)
    }

    private fun setupFulfillmentStrategiesMock(currentStrategy: ProductOptionFulfillmentStrategy?) {
        every { catalogsServiceClient.getProductOptionFulfillmentStrategies(any()) } returns
            GetProductOptionFulfillmentStrategiesResponse(
                fulfillmentStrategies = if (currentStrategy != null) {
                    listOf(
                        ProductOptionFulfillmentStrategyEntry(
                            productOptionToken = productOptionToken.id,
                            fulfillmentStrategy = currentStrategy,
                        ),
                    )
                } else {
                    listOf()
                },
            )
    }
}
