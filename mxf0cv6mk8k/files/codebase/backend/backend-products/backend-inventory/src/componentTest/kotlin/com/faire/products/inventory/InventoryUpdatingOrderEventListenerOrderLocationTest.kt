package com.faire.products.inventory

import com.faire.brand.BrandDbSeeder
import com.faire.brand.DbBrand
import com.faire.brand_orders.BrandOrderQueries
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.inventory.CatalogsServiceRPCInventoryClientModule
import com.faire.catalogs.products.inventory.FakeCatalogsInventoryServiceClientModule
import com.faire.catalogs.products.inventory.InventoryServiceClient
import com.faire.catalogs.products.inventory.createFaireInventoryLocation
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.ORDER_ITEM
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.jobqueue.TestJobPublisher
import com.faire.okhttp.FakeOkHttpClientModule
import com.faire.orders.OrderItemDbSeeder
import com.faire.orders.brand_orders.BrandOrderDbSeeder
import com.faire.orders.brand_orders.BrandOrderSeed
import com.faire.orders.brand_orders.OrderItemQueries
import com.faire.orders.brand_orders.ShipmentPartialCostCalculator
import com.faire.persistence.Transactor
import com.faire.product.FakeOwningBrandCache
import com.faire.product.OwningBrandCache
import com.faire.product.TestBackendProductEventConsumerModule
import com.faire.product.inventory.DbBackendInventoryLocation
import com.faire.product.inventory.DbBackendProductOptionInventoryUnit
import com.faire.product.inventory.InventoryLocationQueries
import com.faire.product.inventory.ProductOptionInventoryEntitiesModule
import com.faire.products.inventory.committed_inventory.AdjustProductInventoryJob
import com.faire.proto.data.BrandOrder
import com.faire.settings.SettingsBinderModule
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
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.INVENTORY)
internal class InventoryUpdatingOrderEventListenerOrderLocationTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .withEntities(
            DbBrand::class,
            DbBackendInventoryLocation::class,
            DbBackendProductOptionInventoryUnit::class,
        )
        .addModules(BackendDbInfraTestModule)
        .addModules(FakeOkHttpClientModule)
        .addModules(TestBackendProductEventConsumerModule)
        .addModules(TestBackendShipmentEventConsumerModule)
        .addModules(ProductOptionInventoryEntitiesModule)
        .addModules(InventoryQuantityAdaptersModule)
        .addModules(BackendInventoryRouterModule)
        .addModules(SettingsBinderModule.buildCollections(CatalogsInventorySetting))
        .addModules(
            object : KAbstractModule() {
                override fun configure() {
                    bind<ShipmentPartialCostCalculator>().toInstance(mockk(relaxed = true))
                    bind<OwningBrandCache>().to<FakeOwningBrandCache>()
                    install(
                        Modules.override(CatalogsServiceRPCInventoryClientModule)
                            .with(FakeCatalogsInventoryServiceClientModule),
                    )
                }
            },
        )
        .withClassUnderTest(InventoryUpdatingOrderEventListener::class)
        .build()

    @Inject
    private lateinit var inventoryUpdatingOrderEventListener: InventoryUpdatingOrderEventListener

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    @Inject
    private lateinit var retailerDbSeeder: RetailerDbSeeder

    @Inject
    private lateinit var brandOrderDbSeeder: BrandOrderDbSeeder

    @Inject
    private lateinit var orderItemDbSeeder: OrderItemDbSeeder

    @Inject
    private lateinit var owningBrandCache: FakeOwningBrandCache

    private lateinit var brandToken: Token<BRAND>
    private lateinit var retailerToken: Token<RETAILER>
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var productOptionToken: Token<PRODUCT_OPTION>

    @Before
    fun setUp() {
        brandToken = brandDbSeeder.seed()
        retailerToken = retailerDbSeeder.seed().retailerToken()
        productToken = serviceEventFixture.createProduct(brandToken = brandToken).token
        productOptionToken = serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productToken,
        ).token
        owningBrandCache.setOwningBrandForOption(productOptionToken, brandToken)
    }

    @Test
    fun `submitting an order commits inventory at the order's FAIRE location`() {
        val faireLocationToken = serviceEventFixture.createFaireInventoryLocation(brandToken).token
        val brandOrderToken = seedBrandOrder(inventoryLocationToken = faireLocationToken, quantity = 2L).first

        submitOrder(brandOrderToken)

        assertThat(jobPublisher.takePublishedJobs<AdjustProductInventoryJob>()).singleElement().satisfies({ job ->
            assertThat(job.adjustments).singleElement()
                .isEqualTo(committedAdjustment(quantity = 2L, inventoryLocationToken = faireLocationToken))
        })
    }

    @Test
    fun `submitting an order at another brand's location commits inventory without a location`() {
        val otherBrandLocationToken = serviceEventFixture.createFaireInventoryLocation(brandDbSeeder.seed()).token
        val brandOrderToken = seedBrandOrder(inventoryLocationToken = otherBrandLocationToken, quantity = 2L).first

        submitOrder(brandOrderToken)

        assertThat(jobPublisher.takePublishedJobs<AdjustProductInventoryJob>()).singleElement().satisfies({ job ->
            assertThat(job.adjustments).singleElement()
                .isEqualTo(committedAdjustment(quantity = 2L, inventoryLocationToken = null))
        })
    }

    @Test
    fun `submitting an order at a BRAND location commits inventory at the BRAND location`() {
        val brandLocationToken = transactor.callReplicaReadOnly { session ->
            InventoryLocationQueries.singleOrNullByBrandTokenAndManagedBy(
                session = session,
                brandToken = brandToken,
                managedBy = InventoryLocationManagedBy.BRAND,
            )!!.token
        }
        val brandOrderToken = seedBrandOrder(inventoryLocationToken = brandLocationToken, quantity = 2L).first

        submitOrder(brandOrderToken)

        assertThat(jobPublisher.takePublishedJobs<AdjustProductInventoryJob>()).singleElement().satisfies({ job ->
            assertThat(job.adjustments).singleElement()
                .isEqualTo(committedAdjustment(quantity = 2L, inventoryLocationToken = brandLocationToken))
        })
    }

    @Test
    fun `canceling an order item releases committed inventory at the order's FAIRE location`() {
        val faireLocationToken = serviceEventFixture.createFaireInventoryLocation(brandToken).token
        val orderItemToken = seedBrandOrder(inventoryLocationToken = faireLocationToken, quantity = 1L).second

        cancelOrderItem(orderItemToken, doNotRestockItem = false)

        assertThat(jobPublisher.takePublishedJobs<AdjustProductInventoryJob>()).singleElement().satisfies({ job ->
            assertThat(job.adjustments).singleElement()
                .isEqualTo(committedAdjustment(quantity = -1L, inventoryLocationToken = faireLocationToken))
        })
    }

    @Test
    fun `canceling an order item without restocking deducts on-hand and committed inventory at the FAIRE location`() {
        val faireLocationToken = serviceEventFixture.createFaireInventoryLocation(brandToken).token
        val orderItemToken = seedBrandOrder(inventoryLocationToken = faireLocationToken, quantity = 1L).second

        cancelOrderItem(orderItemToken, doNotRestockItem = true)

        assertThat(jobPublisher.takePublishedJobs<AdjustProductInventoryJob>()).singleElement().satisfies({ job ->
            assertThat(job.adjustments).singleElement().isEqualTo(
                optionAdjustment(
                    onHandQuantity = -1L,
                    committedQuantity = -1L,
                    inventoryLocationToken = faireLocationToken,
                ),
            )
        })
    }

    @Test
    fun `canceling a fulfilled order item restores on-hand inventory at the FAIRE location`() {
        val faireLocationToken = serviceEventFixture.createFaireInventoryLocation(brandToken).token
        val (brandOrderToken, orderItemToken) = seedBrandOrder(
            inventoryLocationToken = faireLocationToken,
            quantity = 1L,
            state = BrandOrder.State.PROCESSING,
        )
        brandOrderDbSeeder.seedShipmentItem(
            brandOrderToken = brandOrderToken,
            shipmentToken = serviceEventFixture.createOutboundShipment().token,
        )

        cancelOrderItem(orderItemToken, doNotRestockItem = false)

        assertThat(jobPublisher.takePublishedJobs<AdjustProductInventoryJob>()).singleElement().satisfies({ job ->
            assertThat(job.adjustments).singleElement().isEqualTo(
                optionAdjustment(onHandQuantity = 1L, inventoryLocationToken = faireLocationToken),
            )
        })
    }

    private fun seedBrandOrder(
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
        quantity: Long,
        state: BrandOrder.State = BrandOrder.State.NEW,
    ): Pair<Token<BRAND_ORDER>, Token<ORDER_ITEM>> {
        val brandOrderToken = brandOrderDbSeeder.seed(
            retailerToken = retailerToken,
            brandToken = brandToken,
            params = BrandOrderSeed(state = state, inventoryLocationToken = inventoryLocationToken),
        ).brandOrderToken
        val orderItemToken = orderItemDbSeeder.seed(
            brandOrderToken = brandOrderToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            quantity = quantity,
        )
        return brandOrderToken to orderItemToken
    }

    private fun submitOrder(brandOrderToken: Token<BRAND_ORDER>) {
        transactor.callPrimary { session ->
            val dbOrder = BrandOrderQueries.findByToken(session, brandOrderToken).order
            inventoryUpdatingOrderEventListener.onOrderSubmitted(session, dbOrder, context = null)
        }
    }

    private fun cancelOrderItem(orderItemToken: Token<ORDER_ITEM>, doNotRestockItem: Boolean) {
        transactor.callPrimary { session ->
            inventoryUpdatingOrderEventListener.onOrderItemCanceled(
                session = session,
                dbOrderItem = OrderItemQueries.findByToken(session, orderItemToken),
                doNotRestockItem = doNotRestockItem,
                committedInventoryPreviouslyReleased = false,
            )
        }
    }

    private fun committedAdjustment(
        quantity: Long,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ): InventoryServiceClient.OptionAdjustment {
        return optionAdjustment(committedQuantity = quantity, inventoryLocationToken = inventoryLocationToken)
    }

    private fun optionAdjustment(
        onHandQuantity: Long? = null,
        committedQuantity: Long? = null,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ): InventoryServiceClient.OptionAdjustment {
        return InventoryServiceClient.OptionAdjustment(
            productOptionToken = productOptionToken,
            onHandAdjustment = onHandQuantity?.let { InventoryAdjustment.Adjustment(it) },
            committedAdjustment = committedQuantity?.let { InventoryAdjustment.Adjustment(it) },
            inventoryLocationToken = inventoryLocationToken,
        )
    }
}
