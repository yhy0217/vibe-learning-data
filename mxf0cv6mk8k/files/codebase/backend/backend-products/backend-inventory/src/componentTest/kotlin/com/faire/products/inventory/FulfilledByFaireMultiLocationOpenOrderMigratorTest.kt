package com.faire.products.inventory

import com.faire.api.isIllegalStateException
import com.faire.brand.BrandDbSeeder
import com.faire.brand.DbBrand
import com.faire.brand_orders.BrandOrderQueries
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.inventory.CatalogsServiceRPCInventoryClientModule
import com.faire.catalogs.products.inventory.FakeCatalogsInventoryRPCServiceClient
import com.faire.catalogs.products.inventory.FakeCatalogsInventoryServiceClientModule
import com.faire.catalogs.proto.inventory.AdjustInventoryUnitsRequest
import com.faire.catalogs.proto.inventory.CatalogsInventoryRPCServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestErrorAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.okhttp.FakeOkHttpClientModule
import com.faire.orders.OrderItemDbSeeder
import com.faire.orders.brand_orders.BrandOrderDbSeeder
import com.faire.orders.brand_orders.BrandOrderSeed
import com.faire.persistence.Transactor
import com.faire.product.FakeOwningBrandCache
import com.faire.product.OwningBrandCache
import com.faire.product.ProductCreationSource
import com.faire.product.TestBackendProductEventConsumerModule
import com.faire.product.inventory.DbBackendProductOptionInventoryUnit
import com.faire.product.inventory.ProductOptionInventoryEntitiesModule
import com.faire.products.inventory.metrics.FulfilledByFaireMultiLocationOpenOrderMetric
import com.faire.products.inventory.metrics.FulfilledByFaireMultiLocationOpenOrderMetric.OpenOrderResult
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.BrandOrder.FulfilledBy
import com.faire.proto.data.InventoryAdjustment
import com.faire.proto.data.OrderItem
import com.faire.settings.SettingsBinderModule
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.FaireTestRule
import com.faire.users.RetailerDbSeeder
import com.faire.users.retailerToken
import com.google.inject.util.Modules
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfilledByFaireMultiLocationOpenOrderMigratorTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .withEntities(
            DbBrand::class,
            DbBackendProductOptionInventoryUnit::class,
        )
        .addModules(BackendDbInfraTestModule)
        .addModules(FakeOkHttpClientModule)
        .addModules(TestBackendProductEventConsumerModule)
        .addModules(ProductOptionInventoryEntitiesModule)
        .addModules(InventoryQuantityAdaptersModule)
        .addModules(BackendInventoryRouterModule)
        .addModules(SettingsBinderModule.buildCollections(CatalogsInventorySetting))
        .addModules(
            object : KAbstractModule() {
                override fun configure() {
                    bind<OwningBrandCache>().to<FakeOwningBrandCache>()
                    install(
                        Modules.override(CatalogsServiceRPCInventoryClientModule)
                            .with(FakeCatalogsInventoryServiceClientModule),
                    )
                }
            },
        )
        .withClassUnderTest(FulfilledByFaireMultiLocationOpenOrderMigrator::class)
        .build()

    @Inject
    private lateinit var migrator: FulfilledByFaireMultiLocationOpenOrderMigrator

    @Inject
    private lateinit var catalogsInventoryRPCServiceClient: FakeCatalogsInventoryRPCServiceClient

    @Inject
    private lateinit var transactor: Transactor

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

    private val faireLocationToken = "il_faire".toToken<INVENTORY_LOCATION>()
    private val brandLocationToken = "il_brand".toToken<INVENTORY_LOCATION>()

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
            name = "Default Option",
        ).token
        owningBrandCache.setOwningBrandForOption(productOptionToken, brandToken)
    }

    @Test
    fun `moves committed units of a fulfilled by Faire order to the Faire location before tagging it`() {
        val faireOrderToken = seedOrder(fulfilledBy = FulfilledBy.FAIRE, quantity = 5L)
        orderItemDbSeeder.seed(
            brandOrderToken = faireOrderToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            quantity = 2L,
        )
        orderItemDbSeeder.seed(
            brandOrderToken = faireOrderToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            quantity = 1L,
            type = OrderItem.Type.TESTER,
        )

        migrateBrand(dryRun = false)

        assertThat(takeAdjustRequests()).containsExactly(
            moveRequest(faireOrderToken, committed = 7L),
        )
        assertThat(inventoryLocationToken(faireOrderToken)).isEqualTo(faireLocationToken)
        assertOpenOrderMetric(InventoryLocationManagedBy.FAIRE, OpenOrderResult.TAGGED, count = 1)
    }

    @Test
    fun `tags orders fulfilled by the brand with the brand location without moving inventory`() {
        val brandOrderToken = seedOrder(fulfilledBy = FulfilledBy.BRAND, quantity = 5L)

        migrateBrand(dryRun = false)

        assertThat(takeAdjustRequests()).isEmpty()
        assertThat(inventoryLocationToken(brandOrderToken)).isEqualTo(brandLocationToken)
        assertOpenOrderMetric(InventoryLocationManagedBy.BRAND, OpenOrderResult.TAGGED, count = 1)
    }

    @Test
    fun `moves a fulfilled by Faire order already tagged with the brand location`() {
        val faireOrderToken = seedOrder(fulfilledBy = FulfilledBy.FAIRE, quantity = 5L)
        tagOrder(faireOrderToken, brandLocationToken)

        migrateBrand(dryRun = false)

        assertThat(takeAdjustRequests()).containsExactly(
            moveRequest(faireOrderToken, committed = 5L),
        )
        assertThat(inventoryLocationToken(faireOrderToken)).isEqualTo(faireLocationToken)
        assertOpenOrderMetric(InventoryLocationManagedBy.FAIRE, OpenOrderResult.TAGGED, count = 1)
    }

    @Test
    fun `leaves closed orders, brand orders already tagged and orders at the Faire location alone`() {
        val closedOrderToken = seedOrder(
            fulfilledBy = FulfilledBy.FAIRE,
            quantity = 5L,
            state = BrandOrder.State.DELIVERED,
            itemState = OrderItem.State.DELIVERED,
        )
        val taggedBrandOrderToken = seedOrder(fulfilledBy = FulfilledBy.BRAND, quantity = 5L)
        tagOrder(taggedBrandOrderToken, brandLocationToken)
        val taggedFaireOrderToken = seedOrder(fulfilledBy = FulfilledBy.FAIRE, quantity = 5L)
        tagOrder(taggedFaireOrderToken, faireLocationToken)

        migrateBrand(dryRun = false)

        assertThat(takeAdjustRequests()).isEmpty()
        assertThat(inventoryLocationToken(closedOrderToken)).isNull()
        assertThat(inventoryLocationToken(taggedBrandOrderToken)).isEqualTo(brandLocationToken)
        assertThat(inventoryLocationToken(taggedFaireOrderToken)).isEqualTo(faireLocationToken)
        assertOpenOrderMetric(InventoryLocationManagedBy.BRAND, OpenOrderResult.TAGGED, count = 0)
    }

    @Test
    fun `dry run without a FAIRE location writes nothing and counts the orders it would move`() {
        val faireOrderToken = seedOrder(fulfilledBy = FulfilledBy.FAIRE, quantity = 5L)
        val brandOrderToken = seedOrder(fulfilledBy = FulfilledBy.BRAND, quantity = 5L)

        migrator.migrateBrand(
            brandToken = brandToken,
            faireLocationToken = null,
            brandLocationToken = brandLocationToken,
            dryRun = true,
            lockRefresher = {},
        )

        assertThat(takeAdjustRequests()).isEmpty()
        assertThat(inventoryLocationToken(faireOrderToken)).isNull()
        assertThat(inventoryLocationToken(brandOrderToken)).isNull()
        assertOpenOrderMetric(InventoryLocationManagedBy.FAIRE, OpenOrderResult.TAGGED, count = 1, dryRun = true)
        assertOpenOrderMetric(InventoryLocationManagedBy.BRAND, OpenOrderResult.TAGGED, count = 1, dryRun = true)
    }

    @Test
    fun `does not tag the order when moving its committed units fails`() {
        val faireOrderToken = seedOrder(fulfilledBy = FulfilledBy.FAIRE, quantity = 5L)
        catalogsInventoryRPCServiceClient.throwException(CatalogsInventoryRPCServiceClient::AdjustInventoryUnits) {
            IllegalStateException("catalogs unavailable")
        }

        assertThatThrownBy {
            migrateBrand(dryRun = false)
        }.isIllegalStateException()

        assertThat(takeAdjustRequests()).containsExactly(
            moveRequest(faireOrderToken, committed = 5L),
        )
        assertThat(inventoryLocationToken(faireOrderToken)).isNull()
        assertThat(TestErrorAppender.takeLastMessage())
            .isEqualTo("Failed to move open order's committed units to the FAIRE inventory location")
        assertOpenOrderMetric(InventoryLocationManagedBy.FAIRE, OpenOrderResult.FAILED, count = 1)
    }

    private fun assertOpenOrderMetric(
        location: InventoryLocationManagedBy,
        result: OpenOrderResult,
        count: Int,
        dryRun: Boolean = false,
    ) {
        assertThatMetric(FulfilledByFaireMultiLocationOpenOrderMetric)
            .withLabels(
                FulfilledByFaireMultiLocationOpenOrderMetric.Labels.LOCATION withValue location,
                FulfilledByFaireMultiLocationOpenOrderMetric.Labels.RESULT withValue result,
                FulfilledByFaireMultiLocationOpenOrderMetric.Labels.DRY_RUN withValue dryRun,
            )
            .hasCountOf(count)
    }

    private fun migrateBrand(dryRun: Boolean) {
        migrator.migrateBrand(
            brandToken = brandToken,
            faireLocationToken = faireLocationToken,
            brandLocationToken = brandLocationToken,
            dryRun = dryRun,
            lockRefresher = {},
        )
    }

    private fun seedOrder(
        fulfilledBy: FulfilledBy,
        quantity: Long,
        state: BrandOrder.State = BrandOrder.State.NEW,
        itemState: OrderItem.State = OrderItem.State.WAITING_ON_ORDER,
    ): Token<BRAND_ORDER> {
        val brandOrderToken = brandOrderDbSeeder.seed(
            retailerToken,
            brandToken,
            BrandOrderSeed(state = state, fulfilledBy = fulfilledBy),
        ).brandOrderToken
        orderItemDbSeeder.seed(
            brandOrderToken = brandOrderToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            quantity = quantity,
            state = itemState,
        )
        return brandOrderToken
    }

    private fun takeAdjustRequests(): List<AdjustInventoryUnitsRequest> =
        catalogsInventoryRPCServiceClient.takeRequests(CatalogsInventoryRPCServiceClient::AdjustInventoryUnits)

    private fun moveRequest(
        brandOrderToken: Token<BRAND_ORDER>,
        committed: Long,
    ) = AdjustInventoryUnitsRequest(
        idempotenceToken = FulfilledByFaireOpenOrderMigrationResolver.idempotenceToken(
            brandOrderToken = brandOrderToken,
            productToken = productToken,
            toLocationToken = faireLocationToken,
        ),
        productToken = productToken.id,
        adjustments = mapOf(
            productOptionToken.id to AdjustInventoryUnitsRequest.Adjustment(
                locationAdjustments = listOf(
                    AdjustInventoryUnitsRequest.LocationAdjustment(
                        inventoryLocationToken = faireLocationToken.id,
                        committed = InventoryAdjustment.Adjustment(committed),
                    ),
                    AdjustInventoryUnitsRequest.LocationAdjustment(
                        inventoryLocationToken = brandLocationToken.id,
                        committed = InventoryAdjustment.Adjustment(-committed),
                    ),
                ),
            ),
        ),
        changeSource = ProductCreationSource.FULFILLED_BY_FAIRE_SOURCE.toProto(),
    )

    private fun tagOrder(brandOrderToken: Token<BRAND_ORDER>, inventoryLocationToken: Token<INVENTORY_LOCATION>) {
        transactor.callPrimary { session ->
            BrandOrderQueries.findByToken(session, brandOrderToken).inventoryLocationToken = inventoryLocationToken
        }
    }

    private fun inventoryLocationToken(brandOrderToken: Token<BRAND_ORDER>): Token<INVENTORY_LOCATION>? =
        transactor.callPrimaryReadOnly { session ->
            BrandOrderQueries.findByToken(session, brandOrderToken).inventoryLocationToken
        }
}
