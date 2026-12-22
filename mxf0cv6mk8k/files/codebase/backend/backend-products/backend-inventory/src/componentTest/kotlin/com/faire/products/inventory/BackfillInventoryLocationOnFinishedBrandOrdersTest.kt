package com.faire.products.inventory

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.BackfillModule
import com.faire.backfila.client.FakeFaireBackfilaModule
import com.faire.backfila.client.runBackfill
import com.faire.brand.BrandDbSeeder
import com.faire.brand.DbBrand
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.products.inventory.InventoryLocationEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.BRAND_SHIPPING_ORIGIN
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.orders.brand_orders.BrandOrderDbSeeder
import com.faire.orders.brand_orders.BrandOrderSeed
import com.faire.orders.brand_orders.DbBrandOrderTable
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.inventory.DbBackendInventoryLocation
import com.faire.product.inventory.ProductOptionInventoryEntitiesModule
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.BrandOrder.FulfilledBy
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.FaireTestRule
import com.faire.users.RetailerDbSeeder
import com.faire.users.retailerToken
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.INVENTORY)
internal class BackfillInventoryLocationOnFinishedBrandOrdersTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .withEntities(DbBrand::class, DbBackendInventoryLocation::class)
        .addModules(BackendDbInfraTestModule)
        .addModules(ProductOptionInventoryEntitiesModule)
        .addModules(FakeFaireBackfilaModule)
        .addModules(BackfillModule.create<BackfillInventoryLocationOnFinishedBrandOrders>())
        .build()

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    @Inject
    private lateinit var retailerDbSeeder: RetailerDbSeeder

    @Inject
    private lateinit var brandOrderDbSeeder: BrandOrderDbSeeder

    private lateinit var brandToken: Token<BRAND>
    private lateinit var retailerToken: Token<RETAILER>

    @Before
    fun setUp() {
        brandToken = brandDbSeeder.seed()
        retailerToken = retailerDbSeeder.seed().retailerToken()
    }

    @Test
    fun `tags finished Fulfilled by Faire orders with the FAIRE location`() {
        val faireLocationToken = seedFaireInventoryLocation()
        val deliveredByFaire = seedBrandOrder(BrandOrder.State.DELIVERED, FulfilledBy.FAIRE)
        val canceledByFaire = seedBrandOrder(BrandOrder.State.CANCELED, FulfilledBy.FAIRE)

        runBackfill(dryRun = false)

        assertThat(inventoryLocationTokenOf(deliveredByFaire)).isEqualTo(faireLocationToken)
        assertThat(inventoryLocationTokenOf(canceledByFaire)).isEqualTo(faireLocationToken)
    }

    @Test
    fun `leaves orders fulfilled by the brand without a location`() {
        seedFaireInventoryLocation()
        val shippedByBrand = seedBrandOrder(BrandOrder.State.SHIPPED, FulfilledBy.BRAND)

        runBackfill(dryRun = false)

        assertThat(inventoryLocationTokenOf(shippedByBrand)).isNull()
    }

    @Test
    fun `leaves open orders without a location`() {
        seedFaireInventoryLocation()
        val openOrder = seedBrandOrder(BrandOrder.State.PROCESSING, FulfilledBy.FAIRE)

        runBackfill(dryRun = false)

        assertThat(inventoryLocationTokenOf(openOrder)).isNull()
    }

    @Test
    fun `keeps a location an order already has`() {
        seedFaireInventoryLocation()
        val existingLocationToken = Token.generate<INVENTORY_LOCATION>()
        val taggedOrder = seedBrandOrder(BrandOrder.State.SHIPPED, FulfilledBy.FAIRE)
        setInventoryLocationToken(taggedOrder, existingLocationToken)

        runBackfill(dryRun = false)

        assertThat(inventoryLocationTokenOf(taggedOrder)).isEqualTo(existingLocationToken)
    }

    @Test
    fun `without brand tokens runs every brand and skips brands without a FAIRE location`() {
        val faireLocationToken = seedFaireInventoryLocation()
        val shippedByFaire = seedBrandOrder(BrandOrder.State.SHIPPED, FulfilledBy.FAIRE)
        val brandWithoutFaireLocationToken = brandDbSeeder.seed()
        val orderOfBrandWithoutFaireLocation = seedBrandOrder(
            state = BrandOrder.State.SHIPPED,
            fulfilledBy = FulfilledBy.FAIRE,
            brandToken = brandWithoutFaireLocationToken,
        )

        runBackfill(dryRun = false, brandTokens = listOf())

        assertThat(inventoryLocationTokenOf(shippedByFaire)).isEqualTo(faireLocationToken)
        assertThat(inventoryLocationTokenOf(orderOfBrandWithoutFaireLocation)).isNull()
    }

    @Test
    fun `only tags the requested brands`() {
        seedFaireInventoryLocation()
        val otherBrandToken = brandDbSeeder.seed()
        seedFaireInventoryLocation(otherBrandToken)
        val orderOfOtherBrand = seedBrandOrder(
            state = BrandOrder.State.SHIPPED,
            fulfilledBy = FulfilledBy.FAIRE,
            brandToken = otherBrandToken,
        )

        runBackfill(dryRun = false)

        assertThat(inventoryLocationTokenOf(orderOfOtherBrand)).isNull()
    }

    @Test
    fun `dry run writes nothing`() {
        seedFaireInventoryLocation()
        val shippedByFaire = seedBrandOrder(BrandOrder.State.SHIPPED, FulfilledBy.FAIRE)

        runBackfill(dryRun = true)

        assertThat(inventoryLocationTokenOf(shippedByFaire)).isNull()
    }

    private fun runBackfill(dryRun: Boolean, brandTokens: List<Token<BRAND>> = listOf(brandToken)) {
        backfila.runBackfill<
            BackfillInventoryLocationOnFinishedBrandOrders,
            BackfillInventoryLocationOnFinishedBrandOrders.Params,
            >(
            params = BackfillInventoryLocationOnFinishedBrandOrders.Params(
                brandTokens = brandTokens.joinToString(",") { it.id },
            ),
            dryRun = dryRun,
        )
    }

    private fun seedFaireInventoryLocation(
        brandToken: Token<BRAND> = this.brandToken,
    ): Token<INVENTORY_LOCATION> {
        val inventoryLocationToken = Token.generate<INVENTORY_LOCATION>()
        eventBus.simulatePublish(
            InventoryLocationEvent(
                token = inventoryLocationToken,
                version = 0,
                brandToken = brandToken,
                brandShippingOriginToken = Token.generate<BRAND_SHIPPING_ORIGIN>(),
                displayName = "Warehouse",
                managedBy = InventoryLocationManagedBy.FAIRE,
            ),
        )
        return inventoryLocationToken
    }

    private fun seedBrandOrder(
        state: BrandOrder.State,
        fulfilledBy: FulfilledBy,
        brandToken: Token<BRAND> = this.brandToken,
    ): Token<BRAND_ORDER> {
        return brandOrderDbSeeder.seed(
            retailerToken = retailerToken,
            brandToken = brandToken,
            params = BrandOrderSeed(state = state, fulfilledBy = fulfilledBy),
        ).brandOrderToken
    }

    private fun setInventoryLocationToken(
        brandOrderToken: Token<BRAND_ORDER>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
    ) {
        transactor.callPrimary { session ->
            val dbBrandOrder = session.createYawnCriteria(DbBrandOrderTable) { brandOrders ->
                addEq(brandOrders.token, brandOrderToken)
            }.uniqueResult()!!
            dbBrandOrder.inventoryLocationToken = inventoryLocationToken
            session.update(dbBrandOrder)
        }
    }

    private fun inventoryLocationTokenOf(brandOrderToken: Token<BRAND_ORDER>): Token<INVENTORY_LOCATION>? {
        return transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbBrandOrderTable) { brandOrders ->
                addEq(brandOrders.token, brandOrderToken)
            }.uniqueResult()!!.inventoryLocationToken
        }
    }
}
