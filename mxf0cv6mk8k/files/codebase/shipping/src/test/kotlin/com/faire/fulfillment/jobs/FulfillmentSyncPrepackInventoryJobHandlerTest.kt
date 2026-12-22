package com.faire.fulfillment.jobs

import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.proto.ListProductsRequest
import com.faire.catalogs.proto.ListProductsResponse
import com.faire.common.Randoms
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.FULFILLMENT_PRODUCT_VENDOR_MATCHES
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toDateTime
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.KReadOnlySessionCall
import com.faire.persistence.Transactor
import com.faire.products.inventory.InventoryIdempotenceTokenComputer
import com.faire.proto.data.Product
import com.faire.proto.data.Product.LifecycleState
import com.faire.proto.data.ProductOption
import com.faire.shipping.fulfillment.jobs.FulfillmentSyncPrepackInventoryJob
import com.faire.shipping.fulfillment.persistence.entities.DbFulfillmentProductVendorMatches
import com.faire.shipping.fulfillment.persistence.entities.PrepackRecipe
import com.faire.shipping.fulfillment.persistence.queries.FulfillmentProductVendorMatchesQueries
import com.faire.shipping.fulfillment.persistence.redis.FulfillmentInventorySyncPauseStore
import com.faire.shipping.fulfillment.service.FulfillmentInFlightCases
import com.faire.shipping.fulfillment.service.FulfillmentInventorySyncApplier
import com.faire.shipping.fulfillment.service.FulfillmentInventorySyncOperation
import com.faire.shipping.fulfillment.service.FulfillmentSyncCatalogProductsFetcher
import com.faire.shipping.fulfillment.service.FulfillmentSyncVendorQuantity
import com.faire.shipping.fulfillment.service.FulfillmentVendorClient
import com.faire.shipping.fulfillment.service.FulfillmentVendorClientException
import com.faire.shipping.fulfillment.service.InventoryItem
import com.faire.shipping.fulfillment.service.PrepackInventoryCalculator.LooseOptionMatch
import com.faire.shipping.fulfillment.service.PrepackInventoryCalculator.PrepackMatch
import com.faire.shipping.proto.FulfillmentVendor
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PACK_VENDOR_INVENTORY_ID = "pack-inv-1"
private const val CONFLICTING_PACK_VENDOR_INVENTORY_ID_1 = "pack-inv-conflict-1"
private const val CONFLICTING_PACK_VENDOR_INVENTORY_ID_2 = "pack-inv-conflict-2"
private const val VALID_PACK_VENDOR_INVENTORY_ID = "pack-inv-valid"
private const val LOOSE_SMALL_VENDOR_INVENTORY_ID = "loose-inv-small"
private const val OPEN_SIZING_VENDOR_INVENTORY_ID = "loose-inv-open-sizing"

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfillmentSyncPrepackInventoryJobHandlerTest {
    private val transactor = mockk<Transactor>()
    private val catalogsServiceClient = mockk<CatalogsServiceClient>()
    private val inventoryIdempotenceTokenComputerFactory = mockk<InventoryIdempotenceTokenComputer.Factory>()
    private val inventoryIdempotenceTokenComputer = mockk<InventoryIdempotenceTokenComputer>()
    private val fulfillmentVendorClient = mockk<FulfillmentVendorClient>()
    private val inventorySyncApplier = mockk<FulfillmentInventorySyncApplier>()
    private val inventorySyncPauseStore = mockk<FulfillmentInventorySyncPauseStore> {
        every { isPaused(any()) } returns false
    }
    private val randoms = mockk<Randoms>()

    private lateinit var handler: FulfillmentSyncPrepackInventoryJobHandler

    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()
    private val optionSmall = Token.generate<PRODUCT_OPTION>()
    private val optionMedium = Token.generate<PRODUCT_OPTION>()

    private val recordedVendorInventoryChunks = mutableListOf<List<String>>()
    private val applyCalls = mutableListOf<ApplyCall>()

    private data class ApplyCall(
        val operation: FulfillmentInventorySyncOperation,
        val products: List<Product>,
        val vendorQuantityByProduct: Map<Token<PRODUCT>, List<FulfillmentSyncVendorQuantity>>,
        val unitMultiplierOverride: Long?,
    )

    @BeforeEach
    fun setup() {
        recordedVendorInventoryChunks.clear()
        applyCalls.clear()

        every { transactor.callReplicaReadOnly(any<KReadOnlySessionCall<Any>>()) } answers {
            firstArg<KReadOnlySessionCall<Any>>().invoke(mockk(relaxed = true))
        }
        every {
            inventorySyncApplier.apply(
                brandToken = brandToken,
                inventoryIdempotenceTokenComputer = inventoryIdempotenceTokenComputer,
                operation = any(),
                products = any(),
                vendorQuantityByProduct = any(),
                unitMultiplierOverride = any(),
            )
        } answers {
            applyCalls.add(
                ApplyCall(
                    operation = arg(2),
                    products = arg(3),
                    vendorQuantityByProduct = arg(4),
                    unitMultiplierOverride = arg(5),
                ),
            )
            mapOf()
        }
        every { inventorySyncApplier.readInFlightCases(brandToken, any()) } returns mapOf()
        every { randoms.nextLongBetween(any(), any()) } returns 180L
        every { inventoryIdempotenceTokenComputerFactory.create(any()) } returns inventoryIdempotenceTokenComputer

        mockkObject(FulfillmentProductVendorMatchesQueries)

        handler = FulfillmentSyncPrepackInventoryJobHandler(
            transactor = transactor,
            catalogProductsFetcher = FulfillmentSyncCatalogProductsFetcher(catalogsServiceClient),
            inventoryIdempotenceTokenComputerFactory = inventoryIdempotenceTokenComputerFactory,
            fulfillmentVendorClient = fulfillmentVendorClient,
            inventorySyncApplier = inventorySyncApplier,
            inventorySyncPauseStore = inventorySyncPauseStore,
            randoms = randoms,
        )
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(FulfillmentProductVendorMatchesQueries)
    }

    @Test
    fun `handler skips a paused brand without fetching from ShipBob`() {
        every { inventorySyncPauseStore.isPaused(brandToken) } returns true

        val jobRun = handler.handle(
            FulfillmentSyncPrepackInventoryJob(brandToken = brandToken, productTokens = listOf(productToken)),
        )

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(applyCalls).isEmpty()
        assertThat(recordedVendorInventoryChunks).isEmpty()
    }

    @Test
    fun `handler syncs a batch of products with loose fallback, in-flight stock, and unitMultiplierOverride 1`() {
        val productToken2 = Token.generate<PRODUCT>()
        val deletedProductToken = Token.generate<PRODUCT>()
        val optionProduct2 = Token.generate<PRODUCT_OPTION>()
        val openSizingOption = Token.generate<PRODUCT_OPTION>()
        val packMatchToken1 = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()
        val looseSmallMatchToken = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()
        val packMatchToken2 = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()

        stubVendorMatchesForProducts(
            requestedProductTokens = listOf(productToken, productToken2, deletedProductToken),
            prepackMatchesByProduct = mapOf(
                productToken to listOf(
                    PrepackMatch(packMatchToken1, PACK_VENDOR_INVENTORY_ID, PrepackRecipe(mapOf(optionSmall to 2L, optionMedium to 4L))),
                ),
                productToken2 to listOf(
                    PrepackMatch(packMatchToken2, "pack-inv-p2", PrepackRecipe(mapOf(optionProduct2 to 3L))),
                ),
                deletedProductToken to listOf(
                    PrepackMatch(Token.generate(), "pack-inv-deleted", PrepackRecipe(mapOf(Token.generate<PRODUCT_OPTION>() to 1L))),
                ),
            ),
            looseMatchesByProduct = mapOf(
                productToken to mapOf(
                    optionSmall to LooseOptionMatch(looseSmallMatchToken, LOOSE_SMALL_VENDOR_INVENTORY_ID),
                    openSizingOption to LooseOptionMatch(Token.generate(), OPEN_SIZING_VENDOR_INVENTORY_ID),
                ),
            ),
        )
        every { catalogsServiceClient.listProducts(any<ListProductsRequest>()) } returns ListProductsResponse(
            products = listOf(
                product(productToken, listOf(optionSmall, optionMedium, openSizingOption), unitMultiplier = 1L),
                product(productToken2, listOf(optionProduct2), unitMultiplier = null),
                product(deletedProductToken, listOf(), lifecycleState = LifecycleState.SOFT_DELETED),
            ),
        )
        stubVendorInventory(
            listOf(
                inventoryItem(PACK_VENDOR_INVENTORY_ID, fulfillableQuantity = 3L),
                inventoryItem(LOOSE_SMALL_VENDOR_INVENTORY_ID, fulfillableQuantity = 5L),
                inventoryItem("pack-inv-p2", fulfillableQuantity = 4L),
            ),
        )
        every {
            inventorySyncApplier.readInFlightCases(
                brandToken = brandToken,
                vendorMatchTokens = setOf(packMatchToken1, looseSmallMatchToken, packMatchToken2),
            )
        } returns mapOf(
            packMatchToken1 to FulfillmentInFlightCases(normalCases = 1L),
            looseSmallMatchToken to FulfillmentInFlightCases(normalCases = 2L),
        )

        val result = handler.handle(
            FulfillmentSyncPrepackInventoryJob(
                brandToken = brandToken,
                productTokens = listOf(productToken, productToken2, deletedProductToken, productToken),
            ),
        )

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(recordedVendorInventoryChunks.single()).containsExactlyInAnyOrder(
            PACK_VENDOR_INVENTORY_ID,
            LOOSE_SMALL_VENDOR_INVENTORY_ID,
            "pack-inv-p2",
        )
        val applyCall = applyCalls.single()
        with(applyCall) {
            assertThat(operation).isEqualTo(FulfillmentInventorySyncOperation.PREPACK_INVENTORY_SYNC)
            assertThat(unitMultiplierOverride).isEqualTo(1L)
            assertThat(products.map { it.token }).containsExactlyInAnyOrder(productToken.id, productToken2.id)
            assertThat(vendorQuantityByProduct[productToken]).containsExactlyInAnyOrder(
                FulfillmentSyncVendorQuantity(optionSmall, 15L),
                FulfillmentSyncVendorQuantity(optionMedium, 16L),
            )
            assertThat(vendorQuantityByProduct[productToken2]).containsExactly(
                FulfillmentSyncVendorQuantity(optionProduct2, 12L),
            )
        }
    }

    @Test
    fun `handler chunks ShipBob inventory fetches into batches of 50`() {
        val optionTokens = (1..55).map { Token.generate<PRODUCT_OPTION>() }
        val prepackMatches = optionTokens.mapIndexed { index, optionToken ->
            PrepackMatch(Token.generate(), "pack-inv-${index + 1}", PrepackRecipe(mapOf(optionToken to 1L)))
        }
        stubVendorMatchesForProducts(listOf(productToken), mapOf(productToken to prepackMatches))
        stubSingleProduct(options = optionTokens)
        stubVendorInventory(prepackMatches.map { inventoryItem(it.vendorInventoryId, fulfillableQuantity = 2L) })

        val result = handler.handle(FulfillmentSyncPrepackInventoryJob(brandToken, listOf(productToken)))

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(recordedVendorInventoryChunks.map { it.size }).containsExactly(50, 5)
        assertThat(applyCalls.single().vendorQuantityByProduct[productToken]).hasSize(55)
    }

    @Test
    fun `handler defers retry on ShipBob rate limit`() {
        stubVendorMatchesForProducts(
            listOf(productToken),
            mapOf(
                productToken to listOf(
                    PrepackMatch(Token.generate(), PACK_VENDOR_INVENTORY_ID, PrepackRecipe(mapOf(optionSmall to 2L))),
                ),
            ),
        )
        stubSingleProduct(options = listOf(optionSmall))
        val rateLimited = FulfillmentVendorClientException.RateLimited()
        every { fulfillmentVendorClient.fetchVendorInventoryByIds(brandToken, any()) } throws rateLimited

        val result = handler.handle(FulfillmentSyncPrepackInventoryJob(brandToken, listOf(productToken)))

        RateLimitedRetryAssertions.assertRateLimitedRetry(result = result, expectedCause = rateLimited)
        assertThat(applyCalls).isEmpty()
    }

    @Test
    fun `handler is a no-op without calling ShipBob when no syncable prepack products exist`() {
        stubVendorMatchesForProducts(
            requestedProductTokens = listOf(productToken),
            prepackMatchesByProduct = mapOf(productToken to listOf()),
            looseMatchesByProduct = mapOf(
                productToken to mapOf(optionSmall to LooseOptionMatch(Token.generate(), LOOSE_SMALL_VENDOR_INVENTORY_ID)),
            ),
        )

        val resultNoPrepacks = handler.handle(FulfillmentSyncPrepackInventoryJob(brandToken, listOf(productToken)))

        assertThat(resultNoPrepacks).isEqualTo(JobRun.done())
        assertThat(recordedVendorInventoryChunks).isEmpty()
        assertThat(applyCalls).isEmpty()

        stubVendorMatchesForProducts(
            listOf(productToken),
            mapOf(
                productToken to listOf(
                    PrepackMatch(Token.generate(), PACK_VENDOR_INVENTORY_ID, PrepackRecipe(mapOf(optionSmall to 2L))),
                ),
            ),
        )
        stubSingleProduct(options = listOf(optionSmall), lifecycleState = LifecycleState.SOFT_DELETED)

        val resultSoftDeleted = handler.handle(FulfillmentSyncPrepackInventoryJob(brandToken, listOf(productToken)))

        assertThat(resultSoftDeleted).isEqualTo(JobRun.done())
        assertThat(recordedVendorInventoryChunks).isEmpty()
        assertThat(applyCalls).isEmpty()
    }

    @Test
    fun `handler skips overlapping prepacks with non-zero stock and still syncs non-conflicting prepack`() {
        val optionLarge = Token.generate<PRODUCT_OPTION>()
        val disjointOption = Token.generate<PRODUCT_OPTION>()
        stubVendorMatchesForProducts(
            listOf(productToken),
            mapOf(
                productToken to listOf(
                    PrepackMatch(Token.generate(), CONFLICTING_PACK_VENDOR_INVENTORY_ID_1, PrepackRecipe(mapOf(optionSmall to 2L, optionMedium to 2L))),
                    PrepackMatch(Token.generate(), CONFLICTING_PACK_VENDOR_INVENTORY_ID_2, PrepackRecipe(mapOf(optionMedium to 3L, optionLarge to 3L))),
                    PrepackMatch(Token.generate(), VALID_PACK_VENDOR_INVENTORY_ID, PrepackRecipe(mapOf(disjointOption to 4L))),
                ),
            ),
        )
        stubSingleProduct(options = listOf(optionSmall, optionMedium, optionLarge, disjointOption))
        stubVendorInventory(
            listOf(
                inventoryItem(CONFLICTING_PACK_VENDOR_INVENTORY_ID_1, fulfillableQuantity = 2L),
                inventoryItem(CONFLICTING_PACK_VENDOR_INVENTORY_ID_2, fulfillableQuantity = 1L),
                inventoryItem(VALID_PACK_VENDOR_INVENTORY_ID, fulfillableQuantity = 3L),
            ),
        )

        val result = handler.handle(FulfillmentSyncPrepackInventoryJob(brandToken, listOf(productToken)))

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(applyCalls.single().vendorQuantityByProduct[productToken]).containsExactly(
            FulfillmentSyncVendorQuantity(disjointOption, 12L),
        )
    }

    @Test
    fun `handler includes loose fallback stock when product unitMultiplier is null`() {
        val packMatchToken = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()
        val looseSmallMatchToken = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()
        stubVendorMatchesForProducts(
            requestedProductTokens = listOf(productToken),
            prepackMatchesByProduct = mapOf(
                productToken to listOf(
                    PrepackMatch(packMatchToken, PACK_VENDOR_INVENTORY_ID, PrepackRecipe(mapOf(optionSmall to 2L))),
                ),
            ),
            looseMatchesByProduct = mapOf(
                productToken to mapOf(
                    optionSmall to LooseOptionMatch(looseSmallMatchToken, LOOSE_SMALL_VENDOR_INVENTORY_ID),
                ),
            ),
        )
        stubSingleProduct(options = listOf(optionSmall), unitMultiplier = null)
        stubVendorInventory(
            listOf(
                inventoryItem(PACK_VENDOR_INVENTORY_ID, fulfillableQuantity = 2L),
                inventoryItem(LOOSE_SMALL_VENDOR_INVENTORY_ID, fulfillableQuantity = 5L),
            ),
        )

        val result = handler.handle(FulfillmentSyncPrepackInventoryJob(brandToken, listOf(productToken)))

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(recordedVendorInventoryChunks.single()).containsExactlyInAnyOrder(
            PACK_VENDOR_INVENTORY_ID,
            LOOSE_SMALL_VENDOR_INVENTORY_ID,
        )
        assertThat(applyCalls.single().vendorQuantityByProduct[productToken]).containsExactly(
            FulfillmentSyncVendorQuantity(optionSmall, 9L),
        )
    }

    @Test
    fun `handler scales loose stock by product unitMultiplier without scaling pack stock`() {
        val zeroPackProductToken = Token.generate<PRODUCT>()
        val zeroPackOption = Token.generate<PRODUCT_OPTION>()
        val activePackMatchToken = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()
        val zeroPackMatchToken = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()
        stubVendorMatchesForProducts(
            requestedProductTokens = listOf(productToken, zeroPackProductToken),
            prepackMatchesByProduct = mapOf(
                productToken to listOf(
                    PrepackMatch(activePackMatchToken, PACK_VENDOR_INVENTORY_ID, PrepackRecipe(mapOf(optionSmall to 2L))),
                ),
                zeroPackProductToken to listOf(
                    PrepackMatch(zeroPackMatchToken, "pack-inv-zero", PrepackRecipe(mapOf(zeroPackOption to 3L))),
                ),
            ),
            looseMatchesByProduct = mapOf(
                productToken to mapOf(
                    optionSmall to LooseOptionMatch(Token.generate(), LOOSE_SMALL_VENDOR_INVENTORY_ID),
                ),
                zeroPackProductToken to mapOf(
                    zeroPackOption to LooseOptionMatch(Token.generate(), "loose-inv-zero-pack"),
                ),
            ),
        )
        every { catalogsServiceClient.listProducts(any<ListProductsRequest>()) } returns ListProductsResponse(
            products = listOf(
                product(productToken, listOf(optionSmall), unitMultiplier = 6L),
                product(zeroPackProductToken, listOf(zeroPackOption), unitMultiplier = 6L),
            ),
        )
        stubVendorInventory(
            listOf(
                inventoryItem(PACK_VENDOR_INVENTORY_ID, fulfillableQuantity = 3L),
                inventoryItem(LOOSE_SMALL_VENDOR_INVENTORY_ID, fulfillableQuantity = 5L),
                inventoryItem("pack-inv-zero", fulfillableQuantity = 0L),
                inventoryItem("loose-inv-zero-pack", fulfillableQuantity = 10L),
            ),
        )

        val result = handler.handle(
            FulfillmentSyncPrepackInventoryJob(
                brandToken = brandToken,
                productTokens = listOf(productToken, zeroPackProductToken),
            ),
        )

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(recordedVendorInventoryChunks.single()).containsExactlyInAnyOrder(
            PACK_VENDOR_INVENTORY_ID,
            LOOSE_SMALL_VENDOR_INVENTORY_ID,
            "pack-inv-zero",
            "loose-inv-zero-pack",
        )
        val applyCall = applyCalls.single()
        assertThat(applyCall.vendorQuantityByProduct[productToken]).containsExactly(
            FulfillmentSyncVendorQuantity(optionSmall, 36L),
        )
        assertThat(applyCall.vendorQuantityByProduct[zeroPackProductToken]).containsExactly(
            FulfillmentSyncVendorQuantity(zeroPackOption, 60L),
        )
    }

    @Test
    fun `handler falls back to onHandQuantity when in-flight formula setting is disabled`() {
        val packMatchToken = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()
        val looseSmallMatchToken = Token.generate<FULFILLMENT_PRODUCT_VENDOR_MATCHES>()
        stubVendorMatchesForProducts(
            requestedProductTokens = listOf(productToken),
            prepackMatchesByProduct = mapOf(
                productToken to listOf(
                    PrepackMatch(packMatchToken, PACK_VENDOR_INVENTORY_ID, PrepackRecipe(mapOf(optionSmall to 2L, optionMedium to 3L))),
                ),
            ),
            looseMatchesByProduct = mapOf(
                productToken to mapOf(
                    optionSmall to LooseOptionMatch(looseSmallMatchToken, LOOSE_SMALL_VENDOR_INVENTORY_ID),
                ),
            ),
        )
        stubSingleProduct(options = listOf(optionSmall, optionMedium), unitMultiplier = 1L)
        stubVendorInventory(
            listOf(
                inventoryItem(PACK_VENDOR_INVENTORY_ID, fulfillableQuantity = 1L, onHandQuantity = 4L, exceptionQuantity = 2L),
                inventoryItem(LOOSE_SMALL_VENDOR_INVENTORY_ID, fulfillableQuantity = 2L, onHandQuantity = 5L, exceptionQuantity = 1L),
            ),
        )
        every { inventorySyncApplier.readInFlightCases(brandToken, any()) } returns null

        val result = handler.handle(FulfillmentSyncPrepackInventoryJob(brandToken, listOf(productToken)))

        assertThat(result).isEqualTo(JobRun.done())
        assertThat(applyCalls.single().vendorQuantityByProduct[productToken]).containsExactlyInAnyOrder(
            FulfillmentSyncVendorQuantity(optionSmall, 13L),
            FulfillmentSyncVendorQuantity(optionMedium, 12L),
        )
    }

    private fun stubVendorMatchesForProducts(
        requestedProductTokens: List<Token<PRODUCT>>,
        prepackMatchesByProduct: Map<Token<PRODUCT>, List<PrepackMatch>>,
        looseMatchesByProduct: Map<Token<PRODUCT>, Map<Token<PRODUCT_OPTION>, LooseOptionMatch>> = mapOf(),
    ) {
        every {
            FulfillmentProductVendorMatchesQueries.listByProductTokens(
                session = any(),
                fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                productTokens = requestedProductTokens,
                includePrepacks = true,
            )
        } returns prepackMatchesByProduct.flatMap { (matchProductToken, matches) ->
            matches.map { match ->
                DbFulfillmentProductVendorMatches(
                    token = match.vendorMatchToken,
                    fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                    productToken = matchProductToken,
                    productOptionToken = null,
                    vendorProductId = "vendor-prod-${match.vendorMatchToken.id}",
                    vendorInventoryId = match.vendorInventoryId,
                    lastSyncedAt = 0L.toDateTime(),
                    prepackRecipe = match.prepackRecipe,
                )
            }
        } + looseMatchesByProduct.flatMap { (matchProductToken, looseByOption) ->
            looseByOption.map { (optionToken, match) ->
                DbFulfillmentProductVendorMatches(
                    token = match.vendorMatchToken,
                    fulfillmentVendor = FulfillmentVendor.SHIPBOB,
                    productToken = matchProductToken,
                    productOptionToken = optionToken,
                    vendorProductId = "vendor-prod-${match.vendorMatchToken.id}",
                    vendorInventoryId = match.vendorInventoryId,
                    lastSyncedAt = 0L.toDateTime(),
                    prepackRecipe = null,
                )
            }
        }
    }

    private fun stubSingleProduct(
        options: List<Token<PRODUCT_OPTION>>,
        unitMultiplier: Long? = 1L,
        lifecycleState: LifecycleState = LifecycleState.PUBLISHED,
    ) {
        every { catalogsServiceClient.listProducts(any<ListProductsRequest>()) } returns ListProductsResponse(
            products = listOf(product(productToken, options, unitMultiplier = unitMultiplier, lifecycleState = lifecycleState)),
        )
    }

    private fun product(
        token: Token<PRODUCT>,
        options: List<Token<PRODUCT_OPTION>>,
        unitMultiplier: Long? = 1L,
        lifecycleState: LifecycleState = LifecycleState.PUBLISHED,
    ): Product {
        return Product(
            token = token.id,
            brandToken = brandToken.id,
            name = "Test Prepack Product",
            unitMultiplier = unitMultiplier,
            lifecycleState = lifecycleState,
            options = options.map { ProductOption(token = it.id) },
        )
    }

    private fun stubVendorInventory(items: List<InventoryItem>) {
        val itemsById = items.associateBy { it.vendorInventoryId }
        every { fulfillmentVendorClient.fetchVendorInventoryByIds(brandToken, any()) } answers {
            val chunk = secondArg<List<String>>()
            recordedVendorInventoryChunks.add(chunk)
            chunk.mapNotNull { itemsById[it] }
        }
    }

    private fun inventoryItem(
        vendorInventoryId: String,
        fulfillableQuantity: Long,
        onHandQuantity: Long = fulfillableQuantity,
        exceptionQuantity: Long? = null,
    ): InventoryItem {
        return InventoryItem(
            vendorInventoryId = vendorInventoryId,
            sku = null,
            onHandQuantity = onHandQuantity,
            committedQuantity = 0L,
            fulfillableQuantity = fulfillableQuantity,
            exceptionQuantity = exceptionQuantity,
        )
    }
}
