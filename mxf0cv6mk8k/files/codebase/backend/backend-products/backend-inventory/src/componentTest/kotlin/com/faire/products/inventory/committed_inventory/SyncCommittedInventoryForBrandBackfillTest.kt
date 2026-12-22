package com.faire.products.inventory.committed_inventory

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.BackfillModule
import com.faire.backfila.client.FakeFaireBackfilaModule
import com.faire.backfila.client.runBackfill
import com.faire.brand.BrandDbSeeder
import com.faire.brand.DbBrand
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.inventory.CatalogsServiceRPCInventoryClientModule
import com.faire.catalogs.products.inventory.FakeCatalogsInventoryServiceClientModule
import com.faire.catalogs.products.inventory.commitInventory
import com.faire.catalogs.products.inventory.commitLocationInventory
import com.faire.catalogs.products.inventory.createFaireInventoryLocation
import com.faire.catalogs.products.inventory.getInventoryLocations
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.jobqueue.TestJobPublisher
import com.faire.okhttp.FakeOkHttpClientModule
import com.faire.orders.OrderItemDbSeeder
import com.faire.orders.brand_orders.BrandOrderDbSeeder
import com.faire.orders.brand_orders.BrandOrderSeed
import com.faire.orders.brand_orders.ShipmentPartialCostCalculator
import com.faire.product.FakeOwningBrandCache
import com.faire.product.OwningBrandCache
import com.faire.product.ProductCreationSource
import com.faire.product.TestBackendProductEventConsumerModule
import com.faire.product.inventory.DbBackendInventoryLocation
import com.faire.product.inventory.DbBackendProductOptionInventoryUnit
import com.faire.product.inventory.DbBackendProductOptionLocationAvailableInventoryUnit
import com.faire.product.inventory.DbBackendProductOptionLocationCommittedInventoryUnit
import com.faire.product.inventory.DbBackendProductOptionLocationOnHandInventoryUnit
import com.faire.product.inventory.ProductOptionInventoryEntitiesModule
import com.faire.products.inventory.BackendInventoryRouterModule
import com.faire.products.inventory.InventoryAdjustment
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.InventoryQuantityAdaptersModule
import com.faire.products.inventory.OrderingProductInventorySetting
import com.faire.products.inventory.ProductInventoryAdjuster
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.BrandOrder.CreationReason.REPLACE_DAMAGED_OR_MISSING_ITEMS
import com.faire.proto.data.OrderItem
import com.faire.proto.data.Product
import com.faire.settings.SettingsBinderModule
import com.faire.settings.SettingsMutator
import com.faire.shipments.TestBackendShipmentEventConsumerModule
import com.faire.shipping.client.createOutboundShipment
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.FaireTestRule
import com.faire.users.RetailerDbSeeder
import com.faire.users.retailerToken
import com.google.inject.util.Modules
import io.mockk.mockk
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okio.ByteString.Companion.encode
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.concurrent.Executors

// Small enough to seed cheaply while still forcing multiple products-keyset pages.
private const val PRODUCT_PAGE_SIZE_FOR_TEST = 2

/**
 * System under test: [SyncCommittedInventoryForBrandBackfill].
 *
 * Order/brand-order state is seeded directly via [BrandOrderDbSeeder] / [OrderItemDbSeeder]
 * instead of driving the full order lifecycle through `*UserTester`, since the backfill only
 * reads persisted [BrandOrder.State] / [OrderItem.State] / fulfillment-state combinations.
 *
 * [com.faire.products.inventory.ProductInventoryAdjuster] is exercised via its real
 * implementation (auto-resolved) so behavior is asserted against the [AdjustProductInventoryJob]
 * it publishes, rather than the DB state the job would eventually produce once handled -- that
 * handling is already covered by `AdjustProductInventoryJobHandlerTest`.
 */
@TagProductArea(ProductArea.INVENTORY)
internal class SyncCommittedInventoryForBrandBackfillTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .withEntities(
            DbBrand::class,
            DbBackendProductOptionInventoryUnit::class,
            DbBackendInventoryLocation::class,
            DbBackendProductOptionLocationOnHandInventoryUnit::class,
            DbBackendProductOptionLocationCommittedInventoryUnit::class,
            DbBackendProductOptionLocationAvailableInventoryUnit::class,
        )
        .addModules(BackendDbInfraTestModule)
        .addModules(FakeOkHttpClientModule)
        .addModules(FakeFaireBackfilaModule)
        .addModules(BackfillModule.create<SyncCommittedInventoryForBrandBackfill>())
        .addModules(TestBackendProductEventConsumerModule)
        .addModules(TestBackendShipmentEventConsumerModule)
        .addModules(ProductOptionInventoryEntitiesModule)
        .addModules(InventoryQuantityAdaptersModule)
        .addModules(BackendInventoryRouterModule)
        .addModules(SettingsBinderModule.buildCollections(CatalogsInventorySetting))
        .addModules(
            object : KAbstractModule() {
                override fun configure() {
                    // Not exercised by this test; only needed so BrandOrderDbSeeder.seedShipmentItem
                    // (an optional inject) can run its setFulfillmentState() sequence.
                    bind<ShipmentPartialCostCalculator>().toInstance(mockk(relaxed = true))
                    bind<OwningBrandCache>().to<FakeOwningBrandCache>()

                    install(
                        Modules.override(CatalogsServiceRPCInventoryClientModule)
                            .with(FakeCatalogsInventoryServiceClientModule),
                    )
                    bind<ProductInventoryAdjuster>().to<OrderPlacedDuringSyncAdjuster>()
                }
            },
        )
        .withClassUnderTest(SyncCommittedInventoryForBrandBackfill::class)
        .build()

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    @Inject
    private lateinit var retailerDbSeeder: RetailerDbSeeder

    @Inject
    private lateinit var brandOrderDbSeeder: BrandOrderDbSeeder

    @Inject
    private lateinit var orderItemDbSeeder: OrderItemDbSeeder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var owningBrandCache: FakeOwningBrandCache

    @Inject
    private lateinit var orderPlacedDuringSyncAdjuster: OrderPlacedDuringSyncAdjuster

    private lateinit var brandToken: Token<BRAND>
    private lateinit var retailerToken: Token<RETAILER>

    private lateinit var productToken: Token<PRODUCT>
    private lateinit var productOptionToken: Token<PRODUCT_OPTION>

    private lateinit var productWithOptionsToken: Token<PRODUCT>
    private lateinit var redSmallOptionToken: Token<PRODUCT_OPTION>
    private lateinit var redMediumOptionToken: Token<PRODUCT_OPTION>
    private lateinit var blueSmallOptionToken: Token<PRODUCT_OPTION>
    private lateinit var blueMediumOptionToken: Token<PRODUCT_OPTION>

    @Before
    fun setUp() {
        brandToken = brandDbSeeder.seed()
        retailerToken = retailerDbSeeder.seed().retailerToken()

        productToken = seedProduct(brandToken)
        productOptionToken = seedProductOption(brandToken, productToken)

        productWithOptionsToken = seedProduct(brandToken)
        redSmallOptionToken = seedProductOption(brandToken, productWithOptionsToken, name = "red / S")
        redMediumOptionToken = seedProductOption(brandToken, productWithOptionsToken, name = "red / M")
        blueSmallOptionToken = seedProductOption(brandToken, productWithOptionsToken, name = "blue / S")
        blueMediumOptionToken = seedProductOption(brandToken, productWithOptionsToken, name = "blue / M")
    }

    @Test
    fun `does not adjust inventory for dry run`() {
        seedOrderItem(BrandOrder.State.NEW, quantity = 5L)

        val jobs = runBackfillWithParameters(dryRun = true, adjustOnHandInventory = true)

        assertThat(jobs).isEmpty()
    }

    @Test
    fun `only adjusts committed inventory if UPDATE_ON_HAND_INVENTORY_PARAMETER is false`() {
        seedOrderItem(BrandOrder.State.NEW, quantity = 5L)
        seedOrderItem(
            BrandOrder.State.NEW,
            quantity = 1L,
            productToken = productWithOptionsToken,
            productOptionToken = redSmallOptionToken,
        )
        // No order item is seeded for redMediumOptionToken - expect no adjustment for it.
        seedOrderItem(
            BrandOrder.State.NEW,
            quantity = 6L,
            productToken = productWithOptionsToken,
            productOptionToken = blueSmallOptionToken,
        )
        seedOrderItem(
            BrandOrder.State.NEW,
            quantity = 1L,
            productToken = productWithOptionsToken,
            productOptionToken = blueMediumOptionToken,
        )

        val jobs = runBackfillWithParameters(dryRun = false, adjustOnHandInventory = false)

        assertThat(jobs.committedAdjustments()).isEqualTo(
            mapOf(
                productOptionToken to 5L,
                redSmallOptionToken to 1L,
                blueSmallOptionToken to 6L,
                blueMediumOptionToken to 1L,
            ),
        )
        assertThat(jobs.onHandAdjustments().values).allMatch { it == null }
    }

    @Test
    fun `adjusts on hand inventory by the same amount as committed if UPDATE_ON_HAND_INVENTORY_PARAMETER is true`() {
        seedOrderItem(BrandOrder.State.NEW, quantity = 5L)
        seedOrderItem(
            BrandOrder.State.NEW,
            quantity = 1L,
            productToken = productWithOptionsToken,
            productOptionToken = redSmallOptionToken,
        )
        seedOrderItem(
            BrandOrder.State.NEW,
            quantity = 6L,
            productToken = productWithOptionsToken,
            productOptionToken = blueSmallOptionToken,
        )
        seedOrderItem(
            BrandOrder.State.NEW,
            quantity = 1L,
            productToken = productWithOptionsToken,
            productOptionToken = blueMediumOptionToken,
        )

        val jobs = runBackfillWithParameters(dryRun = false, adjustOnHandInventory = true)

        val expectedAdjustments = mapOf(
            productOptionToken to 5L,
            redSmallOptionToken to 1L,
            blueSmallOptionToken to 6L,
            blueMediumOptionToken to 1L,
        )
        assertThat(jobs.committedAdjustments()).isEqualTo(expectedAdjustments)
        assertThat(jobs.onHandAdjustments()).isEqualTo(expectedAdjustments)
    }

    @Test
    fun `only adjusts inventory for the given brand tokens if specified by BRAND_TOKENS_PARAMETER`() {
        val brand2Token = brandDbSeeder.seed()
        val product2Token = seedProduct(brand2Token)
        val productOption2Token = seedProductOption(brand2Token, product2Token)

        val brand3Token = brandDbSeeder.seed()
        val product3Token = seedProduct(brand3Token)
        val productOption3Token = seedProductOption(brand3Token, product3Token)

        seedOrderItem(BrandOrder.State.NEW, quantity = 1L)
        seedOrderItem(
            BrandOrder.State.NEW,
            quantity = 4L,
            brandToken = brand2Token,
            productToken = product2Token,
            productOptionToken = productOption2Token,
        )
        seedOrderItem(
            BrandOrder.State.NEW,
            quantity = 1L,
            brandToken = brand3Token,
            productToken = product3Token,
            productOptionToken = productOption3Token,
        )

        val jobs = runBackfillWithParameters(
            dryRun = false,
            adjustOnHandInventory = false,
            brandTokens = listOf(brandToken, brand2Token),
        )

        assertThat(jobs.committedAdjustments()).isEqualTo(
            mapOf(productOptionToken to 1L, productOption2Token to 4L),
        )
    }

    @Test
    fun `syncs committed inventory per location for brands with a FAIRE-managed inventory location`() {
        val brandLocationToken = brandLocationToken()
        val faireLocationToken = serviceEventFixture.createFaireInventoryLocation(brandToken).token
        seedOrderItem(BrandOrder.State.NEW, quantity = 3L, inventoryLocationToken = faireLocationToken)
        seedOrderItem(BrandOrder.State.NEW, quantity = 4L, inventoryLocationToken = brandLocationToken)
        seedOrderItem(BrandOrder.State.NEW, quantity = 2L)
        seedLocationCommittedUnits(productOptionToken, brandLocationToken, 1L)
        seedLocationCommittedUnits(productOptionToken, faireLocationToken, 0L)

        val jobs = runBackfillWithParameters(dryRun = false, adjustOnHandInventory = false)

        assertThat(jobs.committedAdjustmentsByLocation()).isEqualTo(
            mapOf(
                (productOptionToken to brandLocationToken) to 5L,
                (productOptionToken to faireLocationToken) to 3L,
            ),
        )
        assertThat(jobs.map { it.changeSource?.createdWith }).containsOnly(Product.CreatedWith.ORDER_MANAGEMENT)
        assertThat(jobs.map { it.idempotenceToken }).doesNotHaveDuplicates()
    }

    @Test
    fun `counts orders at another brand's location against the BRAND-managed location`() {
        val brandLocationToken = brandLocationToken()
        val faireLocationToken = serviceEventFixture.createFaireInventoryLocation(brandToken).token
        val otherBrandLocationToken = serviceEventFixture.createFaireInventoryLocation(brandDbSeeder.seed()).token
        seedOrderItem(BrandOrder.State.NEW, quantity = 2L, inventoryLocationToken = otherBrandLocationToken)
        seedLocationCommittedUnits(productOptionToken, brandLocationToken, 0L)
        seedLocationCommittedUnits(productOptionToken, faireLocationToken, 0L)

        val jobs = runBackfillWithParameters(dryRun = false, adjustOnHandInventory = false)

        assertThat(jobs.committedAdjustmentsByLocation())
            .isEqualTo(mapOf((productOptionToken to brandLocationToken) to 2L))
    }

    @Test
    fun `adjusts committed inventory at the FAIRE-managed location to 0`() {
        val brandLocationToken = brandLocationToken()
        val faireLocationToken = serviceEventFixture.createFaireInventoryLocation(brandToken).token
        seedLocationCommittedUnits(productOptionToken, brandLocationToken, 0L)
        seedLocationCommittedUnits(productOptionToken, faireLocationToken, 6L)

        val jobs = runBackfillWithParameters(dryRun = false, adjustOnHandInventory = true)

        assertThat(jobs.committedAdjustmentsByLocation())
            .isEqualTo(mapOf((productOptionToken to faireLocationToken) to -6L))
        assertThat(jobs.onHandAdjustments()).isEqualTo(mapOf(productOptionToken to -6L))
    }

    @Test
    fun `skips locations with no committed inventory row for the option`() {
        val brandLocationToken = brandLocationToken()
        val faireLocationToken = serviceEventFixture.createFaireInventoryLocation(brandToken).token
        seedOrderItem(BrandOrder.State.NEW, quantity = 3L, inventoryLocationToken = faireLocationToken)
        seedLocationCommittedUnits(productOptionToken, brandLocationToken, 0L)

        val jobs = runBackfillWithParameters(dryRun = false, adjustOnHandInventory = false)

        assertThat(jobs).isEmpty()
    }

    @Test
    fun `skips brands with a FAIRE-managed inventory location but no BRAND-managed location`() {
        val brandToken = brandDbSeeder.seed(createInventoryLocation = false)
        val productToken = seedProduct(brandToken)
        val productOptionToken = seedProductOption(brandToken, productToken)
        val faireLocationToken = serviceEventFixture.createFaireInventoryLocation(brandToken).token
        seedOrderItem(
            BrandOrder.State.NEW,
            quantity = 3L,
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            inventoryLocationToken = faireLocationToken,
        )
        seedLocationCommittedUnits(productOptionToken, faireLocationToken, 0L, brandToken, productToken)

        val jobs = runBackfillWithParameters(dryRun = false, adjustOnHandInventory = false)

        assertThat(jobs).isEmpty()
        assertThat(TestErrorAppender.takeLastMessage())
            .isEqualTo("Skipping committed inventory sync for a brand without a BRAND-managed inventory location")
    }

    @Test
    fun `does not fail for a brand with no product options`() {
        val emptyBrandToken = brandDbSeeder.seed()

        val jobs = runBackfillWithParameters(
            dryRun = false,
            adjustOnHandInventory = false,
            brandTokens = listOf(emptyBrandToken),
        )

        assertThat(jobs).isEmpty()
    }

    @Test
    fun `does not fail for a product with no options`() {
        seedProduct(brandToken)
        seedOrderItem(BrandOrder.State.NEW, quantity = 5L)

        val jobs = runBackfillWithParameters(dryRun = false, adjustOnHandInventory = false)

        assertThat(jobs.committedAdjustments()).isEqualTo(mapOf(productOptionToken to 5L))
    }

    @Test
    fun `syncs every product option when the brand has exactly one page of products`() {
        settingsMutator.writeSingleValue(
            OrderingProductInventorySetting.COMMITTED_INVENTORY_SYNC_PRODUCT_PAGE_SIZE,
            PRODUCT_PAGE_SIZE_FOR_TEST,
        )
        val optionTokens = seedProductsWithStaleCommittedUnits(count = PRODUCT_PAGE_SIZE_FOR_TEST)

        val jobs = runBackfillWithParameters(dryRun = false, adjustOnHandInventory = false)

        assertThat(jobs.committedAdjustments().keys).containsExactlyInAnyOrderElementsOf(optionTokens)
    }

    @Test
    fun `syncs every product option across multiple pages when the brand has more products than the page size`() {
        settingsMutator.writeSingleValue(
            OrderingProductInventorySetting.COMMITTED_INVENTORY_SYNC_PRODUCT_PAGE_SIZE,
            PRODUCT_PAGE_SIZE_FOR_TEST,
        )
        val optionTokens = seedProductsWithStaleCommittedUnits(count = PRODUCT_PAGE_SIZE_FOR_TEST + 1)

        val jobs = runBackfillWithParameters(dryRun = false, adjustOnHandInventory = false)

        assertThat(jobs.committedAdjustments().keys).containsExactlyInAnyOrderElementsOf(optionTokens)
    }

    @Test
    fun `skip for internal brands`() {
        val internalBrandToken = brandDbSeeder.seed(isInternal = true)
        val internalProductToken = seedProduct(internalBrandToken)
        val internalProductOptionToken = seedProductOption(internalBrandToken, internalProductToken)

        seedOrderItem(
            BrandOrder.State.NEW,
            quantity = 5L,
            brandToken = internalBrandToken,
            productToken = internalProductToken,
            productOptionToken = internalProductOptionToken,
        )

        val jobs = runBackfillWithParameters(dryRun = false, adjustOnHandInventory = false)

        assertThat(jobs).isEmpty()
    }

    @Test
    fun `adjusts inventory for all brands if BRAND_TOKENS_PARAMETER is not specified`() {
        val otherBrandToken = brandDbSeeder.seed()
        val otherProductToken = seedProduct(otherBrandToken)
        val otherProductOptionToken = seedProductOption(otherBrandToken, otherProductToken)

        seedOrderItem(BrandOrder.State.NEW, quantity = 1L)
        seedOrderItem(
            BrandOrder.State.NEW,
            quantity = 4L,
            brandToken = otherBrandToken,
            productToken = otherProductToken,
            productOptionToken = otherProductOptionToken,
        )

        val jobs = runBackfillWithParameters(dryRun = false, adjustOnHandInventory = false, brandTokens = listOf())

        assertThat(jobs.committedAdjustments()).isEqualTo(
            mapOf(productOptionToken to 1L, otherProductOptionToken to 4L),
        )
    }

    @Test
    fun `only adjusts inventory for unfulfilled brand orders`() {
        seedOrderItem(BrandOrder.State.NEW, quantity = 2L)
        seedOrderItem(BrandOrder.State.BRAND_CONTACTED, quantity = 3L)
        seedOrderItem(BrandOrder.State.PROCESSING, quantity = 4L)
        val fulfilledOrderToken = seedOrderItem(BrandOrder.State.PROCESSING, quantity = 5L)
        // Attaching a shipment to a PROCESSING brand order flips fulfillmentState to FULFILLED,
        // which should exclude it even though its state is otherwise included.
        attachShipment(fulfilledOrderToken)
        seedOrderItem(BrandOrder.State.SHIPPED, quantity = 6L)
        seedOrderItem(BrandOrder.State.DELIVERED, quantity = 7L)
        seedOrderItem(BrandOrder.State.CANCELED, quantity = 8L)
        seedOrderItem(BrandOrder.State.WAITING_ON_REVIEW, quantity = 1L)
        seedOrderItem(BrandOrder.State.PENDING_RETAILER_CONFIRMATION, quantity = 9L)

        val jobs = runBackfillWithParameters(dryRun = false, adjustOnHandInventory = false)

        // 1 (WAITING_ON_REVIEW) + 2 (NEW) + 3 (BRAND_CONTACTED) + 4 (PROCESSING, no shipments) = 10
        assertThat(jobs.committedAdjustments()).isEqualTo(mapOf(productOptionToken to 10L))
    }

    @Test
    fun `only adjusts inventory for order items waiting on shipping`() {
        val brandOrderToken = brandOrderDbSeeder.seed(
            retailerToken,
            brandToken,
            BrandOrderSeed(state = BrandOrder.State.BRAND_CONTACTED),
        ).brandOrderToken
        orderItemDbSeeder.seed(
            brandOrderToken = brandOrderToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            quantity = 4L,
            state = OrderItem.State.CANCELED,
        )
        orderItemDbSeeder.seed(
            brandOrderToken = brandOrderToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            quantity = 6L,
            state = OrderItem.State.WAITING_ON_SHIPPING,
        )

        val jobs = runBackfillWithParameters(dryRun = false, adjustOnHandInventory = false)

        assertThat(jobs.committedAdjustments()).isEqualTo(mapOf(productOptionToken to 6L))
    }

    @Test
    fun `adjusts committed inventory to 0`() {
        // No unfulfilled order items exist, so expected committed inventory is 0. Simulate
        // something having gone wrong and committed inventory being wrongly left at 10.
        seedCommittedUnits(productOptionToken, 10L)

        val jobs = runBackfillWithParameters(dryRun = false, adjustOnHandInventory = false)

        assertThat(jobs.committedAdjustments()).isEqualTo(mapOf(productOptionToken to -10L))
    }

    @Test
    fun `does not adjust inventory for testers`() {
        val brandOrderToken = seedOrderItem(BrandOrder.State.NEW, quantity = 10L)
        orderItemDbSeeder.seed(
            brandOrderToken = brandOrderToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            quantity = 1L,
            type = OrderItem.Type.TESTER,
        )
        // Simulate the tester unit having been wrongly counted as committed inventory (10 + 1).
        seedCommittedUnits(productOptionToken, 11L)

        val jobs = runBackfillWithParameters(dryRun = false, adjustOnHandInventory = false)

        // Expected committed units is 10 (the TESTER item is excluded), so the adjustment
        // corrects the wrongly-committed tester unit rather than replacing the whole total.
        assertThat(jobs.committedAdjustments()).isEqualTo(mapOf(productOptionToken to -1L))
    }

    @Test
    fun `adjusts inventory for backorders`() {
        seedOrderItem(BrandOrder.State.BACKORDERED, quantity = 9L, itemState = OrderItem.State.BACKORDERED)

        val jobs = runBackfillWithParameters(dryRun = false, adjustOnHandInventory = false)

        assertThat(jobs.committedAdjustments()).isEqualTo(mapOf(productOptionToken to 9L))
    }

    @Test
    fun `adjusts inventory for brand order state PENDING_RETAILER_SHIPPING_COST_ADJUSTMENT_CONFIRMATION`() {
        seedOrderItem(BrandOrder.State.PENDING_RETAILER_SHIPPING_COST_ADJUSTMENT_CONFIRMATION, quantity = 5L)

        val jobs = runBackfillWithParameters(dryRun = false, adjustOnHandInventory = false)

        assertThat(jobs.committedAdjustments()).isEqualTo(mapOf(productOptionToken to 5L))
    }

    @Test
    fun `adjusts inventory for replacement orders`() {
        // Replacement brand orders (created when a retailer reports a damaged/missing item) are
        // ordinary BrandOrder rows with a distinct creationReason; the backfill has no
        // special-casing for creationReason, so a replacement order in BRAND_CONTACTED with an
        // unfulfilled item should be counted just like any other order in that state.
        val brandOrderToken = brandOrderDbSeeder.seed(
            retailerToken,
            brandToken,
            BrandOrderSeed(state = BrandOrder.State.BRAND_CONTACTED, creationReason = REPLACE_DAMAGED_OR_MISSING_ITEMS),
        ).brandOrderToken
        orderItemDbSeeder.seed(
            brandOrderToken = brandOrderToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            quantity = 2L,
        )

        val jobs = runBackfillWithParameters(dryRun = false, adjustOnHandInventory = false)

        assertThat(jobs.committedAdjustments()).isEqualTo(mapOf(productOptionToken to 2L))
    }

    @Test
    fun `computes adjustment as the delta between current and expected committed units`() {
        seedOrderItem(BrandOrder.State.NEW, quantity = 5L)
        seedOrderItem(BrandOrder.State.NEW, quantity = 9L)
        // Simulate something having gone wrong, like failing to commit inventory for one of the
        // two orders above: only the first order's units (5) ended up committed.
        seedCommittedUnits(productOptionToken, 5L)

        val jobs = runBackfillWithParameters(dryRun = false, adjustOnHandInventory = false)

        // Expected committed units is 5 + 9 = 14; actual is 5, so the adjustment is the
        // delta (+9), not the raw expected total.
        assertThat(jobs.committedAdjustments()).isEqualTo(mapOf(productOptionToken to 9L))
    }

    @Test
    fun `does not release the commitment of an open order when the local committed replica is stale`() {
        seedOrderItem(BrandOrder.State.BRAND_CONTACTED, quantity = 2L)
        val catalogsCommittedEvent = serviceEventFixture.commitLocationInventory(
            brandToken = brandToken,
            productToken = productToken,
            optionToken = productOptionToken,
            inventoryLocationToken = brandLocationToken(),
            quantity = InventoryQuantity.Quantity(2L),
        )
        eventBus.simulatePublish(catalogsCommittedEvent.copy(committedQuantity = InventoryQuantity.Quantity(4L)))

        val jobs = runBackfillWithParameters(dryRun = false, adjustOnHandInventory = false)

        assertThat(jobs.committedAdjustments()).isEmpty()
    }

    @Test
    fun `does not release the commitment of an order placed while the brand is being synced`() {
        settingsMutator.writeSingleValue(
            OrderingProductInventorySetting.COMMITTED_INVENTORY_SYNC_PRODUCT_PAGE_SIZE,
            1,
        )
        val orderedProducts = listOf(
            productToken to productOptionToken,
            productWithOptionsToken to redSmallOptionToken,
        ).sortedBy { (product, _) -> product.id }
        val (firstPageProduct, firstPageOption) = orderedProducts[0]
        val (secondPageProduct, secondPageOption) = orderedProducts[1]

        serviceEventFixture.commitInventory(
            brandToken = brandToken,
            productToken = firstPageProduct,
            optionToken = firstPageOption,
            quantity = InventoryQuantity.Quantity(1L),
        )

        val orderPlacer = Executors.newSingleThreadExecutor()
        orderPlacedDuringSyncAdjuster.onBeforeAdjustCommittedUnits = {
            orderPlacer.submit {
                seedOrderItem(
                    state = BrandOrder.State.NEW,
                    quantity = 1L,
                    productToken = secondPageProduct,
                    productOptionToken = secondPageOption,
                )
                serviceEventFixture.commitInventory(
                    brandToken = brandToken,
                    productToken = secondPageProduct,
                    optionToken = secondPageOption,
                    quantity = InventoryQuantity.Quantity(1L),
                )
            }.get()
        }

        val jobs = try {
            runBackfillWithParameters(dryRun = false, adjustOnHandInventory = false)
        } finally {
            orderPlacedDuringSyncAdjuster.onBeforeAdjustCommittedUnits = null
            orderPlacer.shutdown()
        }

        assertThat(jobs.committedAdjustments()).doesNotContainKey(secondPageOption)
    }

    private fun seedOrderItem(
        state: BrandOrder.State,
        quantity: Long,
        itemState: OrderItem.State = OrderItem.State.WAITING_ON_ORDER,
        itemType: OrderItem.Type = OrderItem.Type.PRODUCT,
        brandToken: Token<BRAND> = this.brandToken,
        productToken: Token<PRODUCT> = this.productToken,
        productOptionToken: Token<PRODUCT_OPTION> = this.productOptionToken,
        inventoryLocationToken: Token<INVENTORY_LOCATION>? = null,
    ): Token<BRAND_ORDER> {
        val brandOrderToken = brandOrderDbSeeder.seed(
            retailerToken,
            brandToken,
            BrandOrderSeed(state = state, inventoryLocationToken = inventoryLocationToken),
        ).brandOrderToken
        orderItemDbSeeder.seed(
            brandOrderToken = brandOrderToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            quantity = quantity,
            state = itemState,
            type = itemType,
        )
        return brandOrderToken
    }

    private fun seedCommittedUnits(productOptionToken: Token<PRODUCT_OPTION>, committedUnits: Long) {
        serviceEventFixture.commitInventory(
            brandToken = brandToken,
            productToken = productToken,
            optionToken = productOptionToken,
            quantity = InventoryQuantity.Quantity(committedUnits),
        )
    }

    private fun seedLocationCommittedUnits(
        productOptionToken: Token<PRODUCT_OPTION>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
        committedUnits: Long,
        brandToken: Token<BRAND> = this.brandToken,
        productToken: Token<PRODUCT> = this.productToken,
    ) {
        serviceEventFixture.commitLocationInventory(
            brandToken = brandToken,
            productToken = productToken,
            optionToken = productOptionToken,
            inventoryLocationToken = inventoryLocationToken,
            quantity = InventoryQuantity.Quantity(committedUnits),
        )
    }

    private fun brandLocationToken(): Token<INVENTORY_LOCATION> =
        serviceEventFixture.getInventoryLocations(brandToken)
            .single { it.managedBy == InventoryLocationManagedBy.BRAND }
            .token

    private fun seedProduct(brandToken: Token<BRAND>): Token<PRODUCT> =
        serviceEventFixture.createProduct(brandToken = brandToken).token

    private fun seedProductOption(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        name: String = "Default Option",
    ): Token<PRODUCT_OPTION> {
        val optionToken = serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productToken,
            name = name,
        ).token
        owningBrandCache.setOwningBrandForOption(optionToken, brandToken)
        serviceEventFixture.commitInventory(
            brandToken = brandToken,
            productToken = productToken,
            optionToken = optionToken,
            quantity = InventoryQuantity.Quantity.Zero,
        )
        return optionToken
    }

    /**
     * Seeds [count] distinct products, each with one option carrying committed units but no
     * unfulfilled order items, so each one produces a zeroing adjustment when synced. Distinct
     * products (rather than options on one product) so the count exercises the products-keyset page
     * boundary rather than a single page's options fetch.
     */
    private fun seedProductsWithStaleCommittedUnits(count: Int): List<Token<PRODUCT_OPTION>> {
        return List(count) { index ->
            val bulkProductToken = seedProduct(brandToken)
            val optionToken = seedProductOption(brandToken, bulkProductToken, name = "bulk option $index")
            serviceEventFixture.commitInventory(
                brandToken = brandToken,
                productToken = bulkProductToken,
                optionToken = optionToken,
                quantity = InventoryQuantity.Quantity(1L),
            )
            optionToken
        }
    }

    /**
     * Attaches a shipment to [brandOrderToken] so [com.faire.orders.brand_orders.DbBrandOrder]
     * recomputes its `fulfillmentState`. [ShipmentPartialCostCalculator] is bound to a relaxed
     * mock (see the rule above) since this test doesn't exercise partial-cost calculation.
     */
    private fun attachShipment(brandOrderToken: Token<BRAND_ORDER>) {
        val shipmentToken = serviceEventFixture.createOutboundShipment().token
        brandOrderDbSeeder.seedShipmentItem(brandOrderToken = brandOrderToken, shipmentToken = shipmentToken)
    }

    private fun runBackfillWithParameters(
        dryRun: Boolean,
        adjustOnHandInventory: Boolean,
        brandTokens: List<Token<BRAND>> = listOf(),
    ): List<AdjustProductInventoryJob> {
        val adjustOnHandInventoryEncoded = adjustOnHandInventory.toString().encode()
        val brandTokensEncoded = brandTokens.joinToString(",").encode()
        backfila.runBackfill<SyncCommittedInventoryForBrandBackfill>(
            dryRun = dryRun,
            parameters = mapOf(
                SyncCommittedInventoryForBrandBackfill.UPDATE_ON_HAND_INVENTORY_PARAMETER to adjustOnHandInventoryEncoded,
                SyncCommittedInventoryForBrandBackfill.BRAND_TOKENS_PARAMETER to brandTokensEncoded,
            ),
        )
        return jobPublisher.takePublishedJobs()
    }

    private fun List<AdjustProductInventoryJob>.committedAdjustments(): Map<Token<PRODUCT_OPTION>, Long> =
        flatMap { it.adjustments }.associate { it.productOptionToken to it.committedAdjustment!!.quantity }

    private fun List<AdjustProductInventoryJob>.committedAdjustmentsByLocation():
        Map<Pair<Token<PRODUCT_OPTION>, Token<INVENTORY_LOCATION>?>, Long> =
        flatMap { it.adjustments }.associate {
            (it.productOptionToken to it.inventoryLocationToken) to it.committedAdjustment!!.quantity
        }

    private fun List<AdjustProductInventoryJob>.onHandAdjustments(): Map<Token<PRODUCT_OPTION>, Long?> =
        flatMap { it.adjustments }.associate { it.productOptionToken to it.onHandAdjustment?.quantity }
}

@Singleton
internal class OrderPlacedDuringSyncAdjuster @Inject constructor(
    private val delegate: RealProductInventoryAdjuster,
) : ProductInventoryAdjuster by delegate {
    var onBeforeAdjustCommittedUnits: (() -> Unit)? = null

    override fun adjustCommittedUnitsAsync(
        idempotenceToken: String,
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        adjustments: Map<Token<PRODUCT_OPTION>, InventoryAdjustment.Adjustment>,
        changeSource: ProductCreationSource?,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ) {
        val callback = onBeforeAdjustCommittedUnits
        onBeforeAdjustCommittedUnits = null
        callback?.invoke()
        delegate.adjustCommittedUnitsAsync(
            idempotenceToken = idempotenceToken,
            brandToken = brandToken,
            productToken = productToken,
            adjustments = adjustments,
            changeSource = changeSource,
            inventoryLocationToken = inventoryLocationToken,
        )
    }
}
