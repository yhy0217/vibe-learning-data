package com.faire.catalogs.products.backfill

import app.cash.backfila.embedded.Backfila
import com.faire.backfila.client.runBackfill
import com.faire.brands.BrandEvent
import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.api.InventoryQuantityReader
import com.faire.catalogs.inventory.api.OnHandProductInventoryService
import com.faire.catalogs.inventory.persistence.queries.InventoryLocationQueries
import com.faire.catalogs.inventory.persistence.queries.ProductOptionLocationAvailableInventoryUnitQueries
import com.faire.catalogs.inventory.service.InventoryLocationService
import com.faire.catalogs.persistence.entities.DbCatalogProductOptionTable
import com.faire.catalogs.persistence.fulfillment.entities.DbCatalogProductOptionFulfillmentStrategy
import com.faire.catalogs.persistence.fulfillment.entities.DbCatalogProductOptionFulfillmentStrategyTable
import com.faire.catalogs.persistence.fulfillment.queries.ProductOptionFulfillmentStrategyQueries
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.products.fulfillment.ProductOptionFulfillmentStrategyEvent
import com.faire.catalogs.products.fulfillment.backfill.BackfillBrandProductOptionFulfillmentStrategiesToFulfilledByBrand
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_SHIPPING_ORIGIN
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.proto.data.Product.LifecycleState.SOFT_DELETED
import com.faire.proto.products.fulfillment.ProductOptionFulfillmentStrategy
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val NON_ZERO_ON_HAND_UNITS = 12L
private const val UNCHANGED_ON_HAND_UNITS = 7L

@MiskTest(startService = true)
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class BackfillBrandProductOptionFulfillmentStrategiesToFulfilledByBrandTest {
    @MiskTestModule
    private val module = TestCatalogsAppModule

    @Inject
    private lateinit var backfila: Backfila

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var fulfillmentStrategyFactory: DbCatalogProductOptionFulfillmentStrategy.Factory

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var onHandProductInventoryService: OnHandProductInventoryService

    @Inject
    private lateinit var inventoryQuantityReader: InventoryQuantityReader

    private lateinit var brand: BrandEvent
    private lateinit var otherBrand: BrandEvent

    @Inject
    private lateinit var inventoryLocationService: InventoryLocationService

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().build()
        otherBrand = brandBuilderProvider.get().build()
        eventBus.clearAllEvents()
    }

    @Test
    fun `backfill sets FULFILLED_BY_FAIRE strategies to FULFILLED_BY_BRAND for target brand`() {
        val product = productBuilderProvider.get()
            .addVariations("size", "Small", "Large")
            .build(brand)
        val fulfilledByFaireOptionToken = product.options[0].token!!.toToken<PRODUCT_OPTION>()
        val noStrategyOptionToken = product.options[1].token!!.toToken<PRODUCT_OPTION>()

        createFulfillmentStrategy(fulfilledByFaireOptionToken, ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE)
        setOnHandInventory(fulfilledByFaireOptionToken, Quantity(NON_ZERO_ON_HAND_UNITS))
        setOnHandInventory(noStrategyOptionToken, Quantity(UNCHANGED_ON_HAND_UNITS))
        eventBus.clearAllEvents()

        runBackfill(brand.token.id)

        transactor.callPrimaryReadOnly { session ->
            assertThat(getFulfillmentStrategy(session, fulfilledByFaireOptionToken))
                .isEqualTo(ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND)
            assertThat(getOnHandInventory(session, fulfilledByFaireOptionToken)).isEqualTo(Quantity.Zero)
            assertThat(
                ProductOptionFulfillmentStrategyQueries.findByOptionTokens(session, listOf(noStrategyOptionToken)).singleOrNull(),
            )
                .isNull()
            assertThat(getOnHandInventory(session, noStrategyOptionToken)).isEqualTo(Quantity(UNCHANGED_ON_HAND_UNITS))
        }

        val events = eventBus.takeEvents<ProductOptionFulfillmentStrategyEvent>()
        assertThat(events).hasSize(1)
        assertThat(events.single().productOptionToken).isEqualTo(fulfilledByFaireOptionToken)
        assertThat(events.single().fulfillmentStrategy).isEqualTo(ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND)
    }

    @Test
    fun `backfill keeps multi-location options on that strategy and zeroes only the FAIRE location`() {
        val faireLocationToken = transactor.callPrimary { session ->
            inventoryLocationService.create(
                session = session,
                brandToken = brand.token,
                brandShippingOriginToken = Token.generate<BRAND_SHIPPING_ORIGIN>(),
                managedBy = InventoryLocationManagedBy.FAIRE,
            ).token
        }
        val product = productBuilderProvider.get().build(brand)
        val optionToken = product.options.first().token!!.toToken<PRODUCT_OPTION>()
        createFulfillmentStrategy(optionToken, ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE_MULTI_LOCATION)
        setOnHandInventory(optionToken, Quantity(UNCHANGED_ON_HAND_UNITS))
        setOnHandInventory(
            optionToken = optionToken,
            quantity = Quantity(NON_ZERO_ON_HAND_UNITS),
            changeSource = ProductCreationSource.FULFILLED_BY_FAIRE_SOURCE,
            inventoryLocationToken = faireLocationToken,
        )
        eventBus.clearAllEvents()

        runBackfill(brand.token.id)

        transactor.callPrimaryReadOnly { session ->
            assertThat(getFulfillmentStrategy(session, optionToken))
                .isEqualTo(ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE_MULTI_LOCATION)
            val brandLocationToken = InventoryLocationQueries.singleOrNullByBrandTokenAndManagedBy(
                session = session,
                brandToken = brand.token,
                managedBy = InventoryLocationManagedBy.BRAND,
            )!!.token
            assertThat(getLocationOnHandInventory(session, optionToken, faireLocationToken)).isEqualTo(Quantity.Zero)
            assertThat(getLocationOnHandInventory(session, optionToken, brandLocationToken))
                .isEqualTo(Quantity(UNCHANGED_ON_HAND_UNITS))
        }
        assertThat(eventBus.takeEvents<ProductOptionFulfillmentStrategyEvent>()).isEmpty()
    }

    @Test
    fun `backfill zeros on-hand inventory even when it is untracked`() {
        val product = productBuilderProvider.get().build(brand)
        val optionToken = product.options.first().token!!.toToken<PRODUCT_OPTION>()
        createFulfillmentStrategy(optionToken, ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE)
        setOnHandInventory(optionToken, InventoryQuantity.Untracked)

        runBackfill(brand.token.id)

        transactor.callPrimaryReadOnly { session ->
            assertThat(getFulfillmentStrategy(session, optionToken))
                .isEqualTo(ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND)
            assertThat(getOnHandInventory(session, optionToken)).isEqualTo(Quantity.Zero)
        }
    }

    @Test
    fun `backfill skips strategies for other brands`() {
        val product = productBuilderProvider.get().build(otherBrand)
        val optionToken = product.options.first().token!!.toToken<PRODUCT_OPTION>()
        createFulfillmentStrategy(optionToken, ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE)
        setOnHandInventory(optionToken, Quantity(NON_ZERO_ON_HAND_UNITS))

        runBackfill(brand.token.id)

        transactor.callPrimaryReadOnly { session ->
            assertThat(getFulfillmentStrategy(session, optionToken))
                .isEqualTo(ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE)
            assertThat(getOnHandInventory(session, optionToken)).isEqualTo(Quantity(NON_ZERO_ON_HAND_UNITS))
        }
    }

    @Test
    fun `backfill skips options already FULFILLED_BY_BRAND`() {
        val product = productBuilderProvider.get().build(brand)
        val optionToken = product.options.first().token!!.toToken<PRODUCT_OPTION>()
        createFulfillmentStrategy(optionToken, ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND)
        setOnHandInventory(optionToken, Quantity(NON_ZERO_ON_HAND_UNITS))
        eventBus.clearAllEvents()

        runBackfill(brand.token.id)

        transactor.callPrimaryReadOnly { session ->
            assertThat(getFulfillmentStrategy(session, optionToken))
                .isEqualTo(ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND)
            assertThat(getOnHandInventory(session, optionToken)).isEqualTo(Quantity(NON_ZERO_ON_HAND_UNITS))
        }
        assertThat(eventBus.takeEvents<ProductOptionFulfillmentStrategyEvent>()).isEmpty()
    }

    @Test
    fun `backfill skips soft deleted options`() {
        val product = productBuilderProvider.get()
            .addVariations("size", "Small", "Large")
            .build(brand)
        val activeOptionToken = product.options[0].token!!.toToken<PRODUCT_OPTION>()
        val softDeletedOptionToken = product.options[1].token!!.toToken<PRODUCT_OPTION>()

        createFulfillmentStrategy(activeOptionToken, ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE)
        createFulfillmentStrategy(softDeletedOptionToken, ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE)
        setOnHandInventory(activeOptionToken, Quantity(NON_ZERO_ON_HAND_UNITS))
        setOnHandInventory(softDeletedOptionToken, Quantity(UNCHANGED_ON_HAND_UNITS))
        softDeleteOption(softDeletedOptionToken)

        runBackfill(brand.token.id)

        transactor.callPrimaryReadOnly { session ->
            assertThat(getFulfillmentStrategy(session, activeOptionToken))
                .isEqualTo(ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND)
            assertThat(getOnHandInventory(session, activeOptionToken)).isEqualTo(Quantity.Zero)
            assertThat(getFulfillmentStrategy(session, softDeletedOptionToken))
                .isEqualTo(ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE)
            assertThat(getOnHandInventory(session, softDeletedOptionToken)).isEqualTo(Quantity(UNCHANGED_ON_HAND_UNITS))
        }
    }

    @Test
    fun `backfill supports comma separated brand tokens`() {
        val brand1Product = productBuilderProvider.get().build(brand)
        val brand2Product = productBuilderProvider.get().build(otherBrand)
        val brand1OptionToken = brand1Product.options.first().token!!.toToken<PRODUCT_OPTION>()
        val brand2OptionToken = brand2Product.options.first().token!!.toToken<PRODUCT_OPTION>()

        createFulfillmentStrategy(brand1OptionToken, ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE)
        createFulfillmentStrategy(brand2OptionToken, ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE)
        setOnHandInventory(brand1OptionToken, Quantity(NON_ZERO_ON_HAND_UNITS))
        setOnHandInventory(brand2OptionToken, Quantity(UNCHANGED_ON_HAND_UNITS))

        runBackfill("${brand.token.id},${otherBrand.token.id}")

        transactor.callPrimaryReadOnly { session ->
            assertThat(getFulfillmentStrategy(session, brand1OptionToken))
                .isEqualTo(ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND)
            assertThat(getOnHandInventory(session, brand1OptionToken)).isEqualTo(Quantity.Zero)
            assertThat(getFulfillmentStrategy(session, brand2OptionToken))
                .isEqualTo(ProductOptionFulfillmentStrategy.FULFILLED_BY_BRAND)
            assertThat(getOnHandInventory(session, brand2OptionToken)).isEqualTo(Quantity.Zero)
        }
    }

    @Test
    fun `dry run does not update strategies or inventory`() {
        val product = productBuilderProvider.get().build(brand)
        val optionToken = product.options.first().token!!.toToken<PRODUCT_OPTION>()
        createFulfillmentStrategy(optionToken, ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE)
        setOnHandInventory(optionToken, Quantity(NON_ZERO_ON_HAND_UNITS))
        eventBus.clearAllEvents()

        backfila.runBackfill<
            BackfillBrandProductOptionFulfillmentStrategiesToFulfilledByBrand,
            BackfillBrandProductOptionFulfillmentStrategiesToFulfilledByBrand.Params,
            >(
            dryRun = true,
            params = BackfillBrandProductOptionFulfillmentStrategiesToFulfilledByBrand.Params(
                brandTokens = brand.token.id,
            ),
        )

        transactor.callPrimaryReadOnly { session ->
            assertThat(getFulfillmentStrategy(session, optionToken))
                .isEqualTo(ProductOptionFulfillmentStrategy.FULFILLED_BY_FAIRE)
            assertThat(getOnHandInventory(session, optionToken)).isEqualTo(Quantity(NON_ZERO_ON_HAND_UNITS))
        }
        assertThat(eventBus.takeEvents<ProductOptionFulfillmentStrategyEvent>()).isEmpty()
    }

    private fun runBackfill(brandTokens: String) {
        backfila.runBackfill<
            BackfillBrandProductOptionFulfillmentStrategiesToFulfilledByBrand,
            BackfillBrandProductOptionFulfillmentStrategiesToFulfilledByBrand.Params,
            >(
            dryRun = false,
            params = BackfillBrandProductOptionFulfillmentStrategiesToFulfilledByBrand.Params(
                brandTokens = brandTokens,
            ),
        )
    }

    private fun createFulfillmentStrategy(
        optionToken: Token<PRODUCT_OPTION>,
        fulfillmentStrategy: ProductOptionFulfillmentStrategy,
    ) {
        transactor.callPrimary { session ->
            val productToken = ProductOptionQueries.findByToken(session, optionToken).productToken
            fulfillmentStrategyFactory.create(
                session = session,
                productOptionToken = optionToken,
                productToken = productToken,
                fulfillmentStrategy = fulfillmentStrategy,
            )
        }
    }

    private fun setOnHandInventory(
        optionToken: Token<PRODUCT_OPTION>,
        quantity: InventoryQuantity,
        changeSource: ProductCreationSource = ProductCreationSource.PRODUCT_MANAGEMENT_SYSTEM_SOURCE,
        inventoryLocationToken: Token<INVENTORY_LOCATION>? = null,
    ) {
        transactor.callPrimary { session ->
            val dbOption = ProductOptionQueries.findByToken(session, optionToken)
            onHandProductInventoryService.resetOnHandUnitsInSession(
                session = session,
                brandToken = dbOption.brandToken,
                productToken = dbOption.productToken,
                productOptionToken = optionToken,
                onHandQuantity = quantity,
                changeSource = changeSource,
                inventoryLocationToken = inventoryLocationToken,
            )
        }
    }

    private fun softDeleteOption(optionToken: Token<PRODUCT_OPTION>) {
        transactor.callPrimary { session ->
            val dbOption = session.createYawnCriteria(DbCatalogProductOptionTable) { option ->
                addEq(option.token, optionToken)
            }.uniqueResult()!!
            dbOption.states.lifecycleState = SOFT_DELETED
            session.update(dbOption)
        }
    }

    private fun getFulfillmentStrategy(
        session: ReadSession,
        optionToken: Token<PRODUCT_OPTION>,
    ): ProductOptionFulfillmentStrategy {
        return session.createYawnCriteria(DbCatalogProductOptionFulfillmentStrategyTable) { entity ->
            addEq(entity.productOptionToken, optionToken)
        }.uniqueResult()!!.fulfillmentStrategy
    }

    private fun getOnHandInventory(
        session: ReadSession,
        optionToken: Token<PRODUCT_OPTION>,
    ): InventoryQuantity {
        return inventoryQuantityReader.getQuantitiesInSession(session, setOf(optionToken)).getValue(optionToken).onHand
    }

    private fun getLocationOnHandInventory(
        session: ReadSession,
        optionToken: Token<PRODUCT_OPTION>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
    ): InventoryQuantity {
        return ProductOptionLocationAvailableInventoryUnitQueries.findByProductOptionTokensAndInventoryLocationToken(
            session = session,
            productOptionTokens = listOf(optionToken),
            inventoryLocationToken = inventoryLocationToken,
        ).single().replicatedOnHandUnits
    }
}
