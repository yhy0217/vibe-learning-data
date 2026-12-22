package com.faire.products.inventory

import com.faire.brand.BrandDbSeeder
import com.faire.brand.DbBrand
import com.faire.catalogs.client.CatalogsServiceClient
import com.faire.catalogs.client.FakeCatalogsRPCServiceClient
import com.faire.catalogs.client.FakeCatalogsRPCServiceClientDependenciesModule
import com.faire.catalogs.client.FakeCatalogsServiceClientModule
import com.faire.catalogs.client.RPCCatalogsServiceClientAdapter
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.createProductVariationMap
import com.faire.catalogs.products.fulfillment.createProductOptionFulfillmentStrategy
import com.faire.catalogs.products.inventory.CatalogsServiceRPCInventoryClientModule
import com.faire.catalogs.products.inventory.FakeCatalogsInventoryServiceClientModule
import com.faire.catalogs.products.inventory.LocationOnHandInventoryChangeEvent
import com.faire.catalogs.products.inventory.getInventoryLocations
import com.faire.catalogs.proto.CatalogsRPCServiceClient
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.event.NoopEventPublisherModule
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.okhttp.FakeOkHttpClientModule
import com.faire.orders.OrderItemDbSeeder
import com.faire.orders.brand_orders.BrandOrderDbSeeder
import com.faire.orders.brand_orders.BrandOrderSeed
import com.faire.product.FakeOwningBrandCache
import com.faire.product.OwningBrandCache
import com.faire.product.TestBackendProductEventConsumerModule
import com.faire.product.TestBackendProductOptionFulfillmentStrategyEventConsumerModule
import com.faire.product.fulfillment.DbBackendProductOptionFulfillmentStrategy
import com.faire.product.inventory.DbBackendInventoryLocation
import com.faire.product.inventory.DbBackendProductOptionLocationAvailableInventoryUnit
import com.faire.product.inventory.DbBackendProductOptionLocationOnHandInventoryUnit
import com.faire.product.inventory.ProductOptionInventoryEntitiesModule
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.products.inventory.InventoryQuantity.Untracked
import com.faire.products.inventory.metrics.FulfilledByFaireMultiLocationProductMetric
import com.faire.products.inventory.metrics.FulfilledByFaireMultiLocationProductMetric.ProductResult
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.BrandOrder.FulfilledBy
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE_MULTI_LOCATION
import com.faire.settings.SettingsBinderModule
import com.faire.shipping.client.fulfillment.FakeShippingServiceFulfillmentClient
import com.faire.shipping.client.fulfillment.ShippingServiceFulfillmentClient
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.FaireTestRule
import com.faire.users.RetailerDbSeeder
import com.faire.users.retailerToken
import com.google.inject.util.Modules
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Before
import org.junit.Rule
import org.junit.Test

@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class FulfilledByFaireMultiLocationProductMigratorTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .withEntities(
            DbBrand::class,
            DbBackendInventoryLocation::class,
            DbBackendProductOptionLocationOnHandInventoryUnit::class,
            DbBackendProductOptionLocationAvailableInventoryUnit::class,
            DbBackendProductOptionFulfillmentStrategy::class,
        )
        .addModules(BackendDbInfraTestModule)
        .addModules(FakeOkHttpClientModule)
        .addModules(NoopEventPublisherModule)
        .addModules(TestBackendProductEventConsumerModule)
        .addModules(TestBackendProductOptionFulfillmentStrategyEventConsumerModule)
        .addModules(ProductOptionInventoryEntitiesModule)
        .addModules(InventoryQuantityAdaptersModule)
        .addModules(BackendInventoryRouterModule)
        .addModules(FakeCatalogsServiceClientModule)
        .addModules(FakeCatalogsRPCServiceClientDependenciesModule)
        .addModules(SettingsBinderModule.buildCollections(CatalogsInventorySetting))
        .addModules(
            object : KAbstractModule() {
                override fun configure() {
                    bind<OwningBrandCache>().to<FakeOwningBrandCache>()
                    bind<CatalogsServiceClient>().to<RPCCatalogsServiceClientAdapter>()
                    bind<ShippingServiceFulfillmentClient>().to<FakeShippingServiceFulfillmentClient>()
                    install(
                        Modules.override(CatalogsServiceRPCInventoryClientModule)
                            .with(FakeCatalogsInventoryServiceClientModule),
                    )
                }
            },
        )
        .withClassUnderTest(FulfilledByFaireMultiLocationProductMigrator::class)
        .build()

    @Inject
    private lateinit var migrator: FulfilledByFaireMultiLocationProductMigrator

    @Inject
    private lateinit var catalogsRPCServiceClient: FakeCatalogsRPCServiceClient

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var owningBrandCache: FakeOwningBrandCache

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    @Inject
    private lateinit var retailerDbSeeder: RetailerDbSeeder

    @Inject
    private lateinit var brandOrderDbSeeder: BrandOrderDbSeeder

    @Inject
    private lateinit var orderItemDbSeeder: OrderItemDbSeeder

    private lateinit var brandLocationToken: Token<INVENTORY_LOCATION>

    private lateinit var brandToken: Token<BRAND>

    @Before
    fun setUp() {
        brandToken = brandDbSeeder.seed()
        brandLocationToken = serviceEventFixture.getInventoryLocations(brandToken).single().token
    }

    @Test
    fun `fulfilled by Faire option that continues selling moves its count to the Faire location and untracks the brand location`() {
        val productToken = seedProduct(allowSalesWhenOutOfStock = true)
        val optionToken = seedOption(productToken, FULFILLED_BY_FAIRE, brandLocationOnHand = Quantity(7))

        migrateBrand()

        assertThat(optionMoves()).containsExactlyEntriesOf(
            mapOf(optionToken to OptionMoveTarget(faireOnHand = Quantity(7), brandOnHand = Untracked)),
        )
        assertThat(continueSellingTurnedOffProductTokens()).containsExactly(productToken)
    }

    @Test
    fun `fulfilled by Faire option that stops selling moves its count to the Faire location and zeroes the brand location`() {
        val productToken = seedProduct(allowSalesWhenOutOfStock = false)
        val optionToken = seedOption(productToken, FULFILLED_BY_FAIRE, brandLocationOnHand = Quantity(7))

        migrateBrand()

        assertThat(optionMoves()).containsExactlyEntriesOf(
            mapOf(optionToken to OptionMoveTarget(faireOnHand = Quantity(7), brandOnHand = Quantity.Zero)),
        )
        assertThat(continueSellingTurnedOffProductTokens()).isEmpty()
        assertProductMetric(ProductResult.UPDATED)
    }

    @Test
    fun `fulfilled by Faire option that stops selling keeps its open brand order units on the brand location`() {
        val warehouseOnHand = 7L
        val productToken = seedProduct(allowSalesWhenOutOfStock = false)
        val optionToken = seedOption(productToken, FULFILLED_BY_FAIRE, brandLocationOnHand = Quantity(warehouseOnHand))
        val retailerToken = retailerDbSeeder.seed().retailerToken()
        // Counted on BRAND: open FbB orders, which the brand ships from its own stock.
        val openBrandOrderQuantities = listOf(2L, 1L)
        for (quantity in openBrandOrderQuantities) {
            seedOpenOrder(retailerToken, productToken, optionToken, FulfilledBy.BRAND, quantity = quantity)
        }
        // Not counted: open FbF orders move to FAIRE in the open-order step, and shipped orders are no longer open.
        seedOpenOrder(retailerToken, productToken, optionToken, FulfilledBy.FAIRE, quantity = 4)
        seedOpenOrder(
            retailerToken,
            productToken,
            optionToken,
            FulfilledBy.BRAND,
            quantity = 5,
            state = BrandOrder.State.SHIPPED,
        )

        migrateBrand()

        // FAIRE gets the warehouse count (7). BRAND keeps 2 + 1 = 3, so it lands at 0 once those orders ship.
        assertThat(optionMoves()).containsExactlyEntriesOf(
            mapOf(
                optionToken to OptionMoveTarget(
                    faireOnHand = Quantity(warehouseOnHand),
                    brandOnHand = Quantity(openBrandOrderQuantities.sum()),
                ),
            ),
        )
    }

    @Test
    fun `brand options zero the Faire location and leave the brand location and continue selling unchanged`() {
        val productToken = seedProduct(allowSalesWhenOutOfStock = true)
        val brandOptionToken = seedOption(productToken, FULFILLED_BY_BRAND, brandLocationOnHand = Quantity(7))
        val noStrategyOptionToken = seedOption(productToken, fulfillmentStrategy = null, brandLocationOnHand = Quantity(7))

        migrateBrand()

        assertThat(optionMoves()).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                brandOptionToken to OptionMoveTarget(faireOnHand = Quantity.Zero, brandOnHand = null),
                noStrategyOptionToken to OptionMoveTarget(faireOnHand = Quantity.Zero, brandOnHand = null),
            ),
        )
        assertThat(continueSellingTurnedOffProductTokens()).isEmpty()
    }

    @Test
    fun `mixed product applies each option's rule and turns off continue selling`() {
        val productToken = seedProduct(allowSalesWhenOutOfStock = true)
        val faireOptionToken = seedOption(productToken, FULFILLED_BY_FAIRE, brandLocationOnHand = Quantity(7))
        val brandOptionToken = seedOption(productToken, FULFILLED_BY_BRAND, brandLocationOnHand = Quantity(7))

        migrateBrand()

        assertThat(optionMoves()).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                faireOptionToken to OptionMoveTarget(faireOnHand = Quantity(7), brandOnHand = Untracked),
                brandOptionToken to OptionMoveTarget(faireOnHand = Quantity.Zero, brandOnHand = null),
            ),
        )
        assertThat(continueSellingTurnedOffProductTokens()).containsExactly(productToken)
    }

    @Test
    fun `options already on multi-location are skipped but still make the product fulfilled by Faire`() {
        val productToken = seedProduct(allowSalesWhenOutOfStock = true)
        seedOption(productToken, FULFILLED_BY_FAIRE_MULTI_LOCATION, brandLocationOnHand = Quantity(7))
        val brandOptionToken = seedOption(productToken, FULFILLED_BY_BRAND, brandLocationOnHand = Quantity(7))

        migrateBrand()

        assertThat(optionMoves()).containsExactlyEntriesOf(
            mapOf(brandOptionToken to OptionMoveTarget(faireOnHand = Quantity.Zero, brandOnHand = null)),
        )
        assertThat(continueSellingTurnedOffProductTokens()).containsExactly(productToken)
    }

    @Test
    fun `product with every option already on multi-location keeps continue selling on`() {
        val productToken = seedProduct(allowSalesWhenOutOfStock = true)
        seedOption(productToken, FULFILLED_BY_FAIRE_MULTI_LOCATION, brandLocationOnHand = Quantity(7))

        migrateBrand()

        assertThat(optionMoves()).isEmpty()
        assertThat(continueSellingTurnedOffProductTokens()).isEmpty()
        assertProductMetric(ProductResult.UNCHANGED)
    }

    @Test
    fun `product with every option already on multi-location and continue selling off has no writes`() {
        val productToken = seedProduct(allowSalesWhenOutOfStock = false)
        seedOption(productToken, FULFILLED_BY_FAIRE_MULTI_LOCATION, brandLocationOnHand = Quantity(7))

        migrateBrand()

        assertThat(optionMoves()).isEmpty()
        assertThat(continueSellingTurnedOffProductTokens()).isEmpty()
        assertProductMetric(ProductResult.UNCHANGED)
    }

    @Test
    fun `Faire count is zero when the brand location count is missing, untracked, or oversold`() {
        val productToken = seedProduct(allowSalesWhenOutOfStock = false)
        val missingOptionToken = seedOption(productToken, FULFILLED_BY_FAIRE, brandLocationOnHand = null)
        val untrackedOptionToken = seedOption(productToken, FULFILLED_BY_FAIRE, brandLocationOnHand = Untracked)
        val oversoldOptionToken = seedOption(productToken, FULFILLED_BY_FAIRE, brandLocationOnHand = Quantity(-3))

        migrateBrand()

        assertThat(optionMoves().mapValues { (_, target) -> target.faireOnHand }).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                missingOptionToken to Quantity.Zero,
                untrackedOptionToken to Quantity.Zero,
                oversoldOptionToken to Quantity.Zero,
            ),
        )
    }

    private fun migrateBrand() {
        migrator.migrateBrand(
            brandToken = brandToken,
            brandLocationToken = brandLocationToken,
            dryRun = false,
            lockRefresher = {},
        )
    }

    private fun seedProduct(allowSalesWhenOutOfStock: Boolean): Token<PRODUCT> {
        val productToken = serviceEventFixture.createProduct(
            brandToken = brandToken,
            allowSalesWhenOutOfStock = allowSalesWhenOutOfStock,
        ).token
        serviceEventFixture.createProductVariationMap(productToken, brandToken)
        owningBrandCache.setOwningBrand(productToken, brandToken)
        return productToken
    }

    private fun seedOption(
        productToken: Token<PRODUCT>,
        fulfillmentStrategy: ProductOptionFulfillmentStrategy?,
        brandLocationOnHand: InventoryQuantity?,
    ): Token<PRODUCT_OPTION> {
        val optionToken = serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productToken,
            name = "Option ${Token.generate<PRODUCT_OPTION>().id}",
        ).token
        owningBrandCache.setOwningBrandForOption(optionToken, brandToken)
        if (fulfillmentStrategy != null) {
            serviceEventFixture.createProductOptionFulfillmentStrategy(optionToken, fulfillmentStrategy)
        }
        if (brandLocationOnHand != null) {
            seedOnHand(productToken, optionToken, brandLocationToken, brandLocationOnHand)
        }
        return optionToken
    }

    private fun seedOpenOrder(
        retailerToken: Token<RETAILER>,
        productToken: Token<PRODUCT>,
        optionToken: Token<PRODUCT_OPTION>,
        fulfilledBy: FulfilledBy,
        quantity: Long,
        state: BrandOrder.State = BrandOrder.State.NEW,
    ) {
        val brandOrderToken = brandOrderDbSeeder.seed(
            retailerToken,
            brandToken,
            BrandOrderSeed(state = state, fulfilledBy = fulfilledBy),
        ).brandOrderToken
        orderItemDbSeeder.seed(
            brandOrderToken = brandOrderToken,
            productToken = productToken,
            productOptionToken = optionToken,
            quantity = quantity,
        )
    }

    private fun seedOnHand(
        productToken: Token<PRODUCT>,
        optionToken: Token<PRODUCT_OPTION>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
        onHand: InventoryQuantity,
    ) {
        eventBus.simulatePublish(
            LocationOnHandInventoryChangeEvent(
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = optionToken,
                inventoryLocationToken = inventoryLocationToken,
                version = 0,
                onHandQuantity = onHand,
            ),
        )
    }

    private fun optionMoves(): Map<Token<PRODUCT_OPTION>, OptionMoveTarget> =
        catalogsRPCServiceClient
            .takeRequests(CatalogsRPCServiceClient::InternalMoveProductOptionsToMultiLocationInventory)
            .flatMap { request -> request.optionMoves }
            .associate { move ->
                move.productOptionToken!!.toToken<PRODUCT_OPTION>() to OptionMoveTarget(
                    faireOnHand = move.faireLocationOnHand!!.toData(),
                    brandOnHand = move.brandLocationOnHand?.toData(),
                )
            }

    private data class OptionMoveTarget(val faireOnHand: InventoryQuantity, val brandOnHand: InventoryQuantity?)

    private fun continueSellingTurnedOffProductTokens(): List<Token<PRODUCT>> =
        catalogsRPCServiceClient.takeRequests(CatalogsRPCServiceClient::UpdateProduct)
            .asSequence()
            .map { request -> request.product!! }
            .filter { product -> product.allowSalesWhenOutOfStock == false }
            .map { product -> product.token!!.toToken<PRODUCT>() }
            .toList()

    private fun assertProductMetric(result: ProductResult) {
        assertThatMetric(FulfilledByFaireMultiLocationProductMetric)
            .withLabels(
                FulfilledByFaireMultiLocationProductMetric.Labels.RESULT withValue result,
                FulfilledByFaireMultiLocationProductMetric.Labels.DRY_RUN withValue false,
            )
            .hasCountOf(1)
    }
}
