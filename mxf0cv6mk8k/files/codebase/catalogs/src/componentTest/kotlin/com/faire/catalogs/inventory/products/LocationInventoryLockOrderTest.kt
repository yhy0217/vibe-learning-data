package com.faire.catalogs.inventory.products

import com.faire.brands.BrandEvent
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.api.OnHandProductInventoryService
import com.faire.catalogs.inventory.api.ProductInventoryManager
import com.faire.catalogs.inventory.client.service.LocalInventoryServiceClient
import com.faire.catalogs.inventory.persistence.entities.DbInventoryLocation
import com.faire.catalogs.inventory.persistence.queries.InventoryLocationQueries
import com.faire.catalogs.inventory.persistence.queries.ProductOptionAvailableInventoryUnitQueries
import com.faire.catalogs.inventory.service.InventoryServiceRouter
import com.faire.catalogs.inventory.service.ProductAvailableUnitsReset
import com.faire.catalogs.inventory.service.ProductInventoryReset
import com.faire.catalogs.inventory.service.ProductOptionInventoryAdjustment
import com.faire.catalogs.products.inventory.InventoryServiceClient.OptionAdjustment
import com.faire.catalogs.products.inventory.InventoryServiceClient.OptionQuantity
import com.faire.catalogs.test.brands.BrandBuilder
import com.faire.catalogs.test.inventory.InventoryLockRecorder
import com.faire.catalogs.test.inventory.InventoryLockRecorderModule
import com.faire.catalogs.test.inventory.InventoryLockStatement
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.mapToSet
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.product.ProductBuilder
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryAdjustment.Adjustment
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.proto.data.ProductOption
import com.faire.proto.data.ProductVariation
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private object LocationInventoryLockOrderTestModule : KAbstractModule() {
    override fun configure() {
        install(OptionInventoryComponentTestModule)
        install(InventoryLockRecorderModule)
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.INVENTORY)
internal class LocationInventoryLockOrderTest {
    @MiskTestModule
    private val module = LocationInventoryLockOrderTestModule

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var router: InventoryServiceRouter

    @Inject
    private lateinit var localInventoryServiceClient: LocalInventoryServiceClient

    @Inject
    private lateinit var onHandProductInventoryService: OnHandProductInventoryService

    @Inject
    private lateinit var productInventoryManager: ProductInventoryManager

    @Inject
    private lateinit var inventoryLockRecorder: InventoryLockRecorder

    @Inject
    private lateinit var brandBuilderProvider: Provider<BrandBuilder>

    @Inject
    private lateinit var productBuilderProvider: Provider<ProductBuilder>

    @Inject
    private lateinit var inventoryLocationFactory: DbInventoryLocation.Factory

    private lateinit var brand: BrandEvent
    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var firstOptionToken: Token<PRODUCT_OPTION>
    private lateinit var secondOptionToken: Token<PRODUCT_OPTION>
    private lateinit var brandLocationToken: Token<INVENTORY_LOCATION>
    private lateinit var faireLocationToken: Token<INVENTORY_LOCATION>

    @BeforeEach
    fun setUp() {
        brand = brandBuilderProvider.get().setName("Lock Order Goods").build()
        brandToken = brand.token
        val product = productBuilderProvider.get()
            .setPricesByWholesale(10_00L)
            .setUnitMultiplier(1L)
            .addProductOptions(
                ProductOption(variations = listOf(ProductVariation("Size", "S"))),
                ProductOption(variations = listOf(ProductVariation("Size", "M"))),
            )
            .build(brand)
        productToken = product.token!!.toToken()
        firstOptionToken = product.options[0].token!!.toToken()
        secondOptionToken = product.options[1].token!!.toToken()

        brandLocationToken = createLocation(InventoryLocationManagedBy.BRAND)
        faireLocationToken = createLocation(InventoryLocationManagedBy.FAIRE)
        seedRows(brandLocationToken, changeSource = null)
        seedRows(faireLocationToken, changeSource = ProductCreationSource.FULFILLED_BY_FAIRE_SOURCE)
    }

    @Test
    fun `adjustOnHandUnits locks the rollup first, then available and on hand`() {
        assertLocksRollupFirst(tables = InventoryLockRecorder.ON_HAND_WRITE_LOCK_ORDER) { session ->
            router.adjustOnHandUnits(
                session = session,
                productToken = productToken,
                adjustments = listOf(ProductOptionInventoryAdjustment(firstOptionToken, Adjustment(-1))),
                changeSource = null,
                inventoryLocationToken = brandLocationToken,
            )
        }
    }

    @Test
    fun `adjustCommittedUnits locks the rollup first, then available and committed`() {
        assertLocksRollupFirst(tables = InventoryLockRecorder.COMMITTED_WRITE_LOCK_ORDER) { session ->
            router.adjustCommittedUnits(
                session = session,
                productToken = productToken,
                adjustments = listOf(ProductOptionInventoryAdjustment(firstOptionToken, Adjustment(1))),
                changeSource = null,
                inventoryLocationToken = brandLocationToken,
            )
        }
    }

    @Test
    fun `resetOnHandUnits locks the rollup first, then available and on hand`() {
        assertLocksRollupFirst(tables = InventoryLockRecorder.ON_HAND_WRITE_LOCK_ORDER) { session ->
            router.resetOnHandUnits(
                session = session,
                productToken = productToken,
                quantitiesByProductOptionToken = mapOf(firstOptionToken to Quantity(5)),
                changeSource = null,
                inventoryLocationToken = brandLocationToken,
            )
        }
    }

    @Test
    fun `resetCommittedUnits locks the rollup first, then available and committed`() {
        assertLocksRollupFirst(tables = InventoryLockRecorder.COMMITTED_WRITE_LOCK_ORDER) { session ->
            router.resetCommittedUnits(
                session = session,
                productToken = productToken,
                quantitiesByProductOptionToken = mapOf(firstOptionToken to Quantity(2)),
                changeSource = null,
                inventoryLocationToken = brandLocationToken,
            )
        }
    }

    @Test
    fun `resetOnHandUnitsInSession locks the rollup first, then available and on hand`() {
        assertLocksRollupFirst(tables = InventoryLockRecorder.ON_HAND_WRITE_LOCK_ORDER) { session ->
            router.resetOnHandUnitsInSession(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = firstOptionToken,
                onHandQuantity = Quantity(5),
                changeSource = null,
                inventoryLocationToken = brandLocationToken,
            )
        }
    }

    @Test
    fun `resetAvailableUnits locks the rollup first, then available, on hand and committed`() {
        assertLocksRollupFirst(tables = InventoryLockRecorder.TABLES_IN_LOCK_ORDER) { session ->
            router.resetAvailableUnits(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = firstOptionToken,
                availableQuantity = Quantity(5),
                changeSource = null,
                inventoryLocationToken = brandLocationToken,
            )
        }
    }

    @Test
    fun `resetAvailableUnitsForBrand locks the rollup first, then available, on hand and committed`() {
        assertLocksRollupFirst(
            tables = InventoryLockRecorder.TABLES_IN_LOCK_ORDER,
            productOptionTokens = setOf(firstOptionToken, secondOptionToken),
        ) { session ->
            router.resetAvailableUnitsForBrand(
                session = session,
                brandToken = brandToken,
                resets = listOf(
                    ProductAvailableUnitsReset(
                        productToken = productToken,
                        availableQuantitiesByProductOptionToken = mapOf(
                            firstOptionToken to Quantity(5),
                            secondOptionToken to Quantity(3),
                        ),
                    ),
                ),
                changeSource = null,
            )
        }
    }

    @Test
    fun `resetUnitsForBrand locks the rollup first, then available, on hand and committed`() {
        assertLocksRollupFirst(tables = InventoryLockRecorder.TABLES_IN_LOCK_ORDER) { session ->
            router.resetUnitsForBrand(
                session = session,
                brandToken = brandToken,
                resets = listOf(
                    ProductInventoryReset(
                        productToken = productToken,
                        onHandQuantitiesByProductOptionToken = mapOf(firstOptionToken to Quantity(5)),
                        committedQuantitiesByProductOptionToken = mapOf(firstOptionToken to Quantity(2)),
                    ),
                ),
                changeSource = null,
                inventoryLocationToken = brandLocationToken,
            )
        }
    }

    @Test
    fun `rollups already loaded in the session are still locked in one batch`() {
        val lastOptionToken = listOf(firstOptionToken, secondOptionToken).maxBy { it.id }
        assertLocksRollupFirst(
            tables = InventoryLockRecorder.ON_HAND_WRITE_LOCK_ORDER,
            productOptionTokens = setOf(firstOptionToken, secondOptionToken),
        ) { session ->
            ProductOptionAvailableInventoryUnitQueries.findByToken(session, lastOptionToken)
            router.adjustOnHandUnits(
                session = session,
                productToken = productToken,
                adjustments = listOf(
                    ProductOptionInventoryAdjustment(firstOptionToken, Adjustment(-1)),
                    ProductOptionInventoryAdjustment(secondOptionToken, Adjustment(-1)),
                ),
                changeSource = null,
                inventoryLocationToken = brandLocationToken,
            )
        }
    }

    @Test
    fun `adjustInventoryUnits locks every option's rollup before any location row`() {
        val locks = inventoryLockRecorder.record {
            localInventoryServiceClient.adjustInventoryUnits(
                idempotenceToken = "i_lock_order_two_locations",
                productToken = productToken,
                adjustments = listOf(
                    OptionAdjustment(
                        productOptionToken = firstOptionToken,
                        onHandAdjustment = Adjustment(-1),
                        committedAdjustment = null,
                        inventoryLocationToken = brandLocationToken,
                    ),
                    OptionAdjustment(
                        productOptionToken = secondOptionToken,
                        onHandAdjustment = null,
                        committedAdjustment = Adjustment(1),
                        inventoryLocationToken = faireLocationToken,
                    ),
                ),
                changeSource = ProductCreationSource.ORDER_MANAGEMENT_SOURCE,
            )
        }

        assertRollupLockedFirst(locks, setOf(firstOptionToken, secondOptionToken))
    }

    @Test
    fun `resetMultiLocationOnHandUnitsInSession locks every option's rollup before any location row`() {
        assertLocksRollupFirst(
            tables = InventoryLockRecorder.ON_HAND_WRITE_LOCK_ORDER,
            productOptionTokens = setOf(firstOptionToken, secondOptionToken),
        ) { session ->
            onHandProductInventoryService.resetMultiLocationOnHandUnitsInSession(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                faireLocationOnHand = mapOf(secondOptionToken to Quantity(4)),
                brandLocationOnHand = mapOf(firstOptionToken to Quantity(6)),
                changeSource = ProductCreationSource.FULFILLED_BY_FAIRE_SOURCE,
            )
        }
    }

    @Test
    fun `updateAvailableInventory locks the rollup of every option on the product before any location row`() {
        val locks = inventoryLockRecorder.record {
            productInventoryManager.updateAvailableInventory(
                productToken = productToken,
                quantities = mapOf(firstOptionToken to Quantity(3)),
                changeSource = null,
            )
        }

        assertRollupLockedFirst(locks, setOf(firstOptionToken, secondOptionToken))
    }

    @Test
    fun `updateOnHandInventory locks the rollup of every option on the product before any location row`() {
        val locks = inventoryLockRecorder.record {
            productInventoryManager.updateOnHandInventory(
                productToken = productToken,
                quantities = mapOf(firstOptionToken to Quantity(3)),
                changeSource = null,
            )
        }

        assertRollupLockedFirst(locks, setOf(firstOptionToken, secondOptionToken))
    }

    @Test
    fun `resetInventoryUnits locks every option's rollup before any location row`() {
        val locks = inventoryLockRecorder.record {
            localInventoryServiceClient.resetInventoryUnits(
                idempotenceToken = "i_lock_order_reset",
                productToken = productToken,
                quantities = listOf(
                    OptionQuantity(
                        productOptionToken = firstOptionToken,
                        onHandQuantity = Quantity(7),
                        committedQuantity = null,
                    ),
                    OptionQuantity(
                        productOptionToken = secondOptionToken,
                        onHandQuantity = null,
                        committedQuantity = Quantity(3),
                    ),
                ),
                changeSource = null,
                inventoryLocationToken = brandLocationToken,
            )
        }

        assertRollupLockedFirst(locks, setOf(firstOptionToken, secondOptionToken))
    }

    private fun assertLocksRollupFirst(
        tables: List<String>,
        productOptionTokens: Set<Token<PRODUCT_OPTION>> = setOf(firstOptionToken),
        write: (WriteSession) -> Unit,
    ) {
        val locks = inventoryLockRecorder.record {
            transactor.callPrimary { session -> write(session) }
        }

        assertRollupLockedFirst(locks, productOptionTokens)
        assertThat(locks.map { it.table }.distinct()).containsExactlyElementsOf(tables)
    }

    private fun assertRollupLockedFirst(
        locks: List<InventoryLockStatement>,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ) {
        assertThat(locks.first()).isEqualTo(
            InventoryLockStatement(
                table = InventoryLockRecorder.ROLLUP_TABLE,
                productOptionTokens = productOptionTokens.mapToSet { it.id },
            ),
        )
    }

    private fun createLocation(managedBy: InventoryLocationManagedBy): Token<INVENTORY_LOCATION> =
        transactor.callPrimary { session ->
            InventoryLocationQueries.singleOrNullByBrandTokenAndManagedBy(session, brandToken, managedBy)?.token
                ?: inventoryLocationFactory.create(
                    session = session,
                    brandToken = brandToken,
                    brandShippingOriginToken = Token.generate(),
                    displayName = managedBy.name,
                    managedBy = managedBy,
                ).token
        }

    private fun seedRows(inventoryLocationToken: Token<INVENTORY_LOCATION>, changeSource: ProductCreationSource?) {
        localInventoryServiceClient.resetInventoryUnits(
            idempotenceToken = "i_seed_${inventoryLocationToken.id}",
            productToken = productToken,
            quantities = listOf(firstOptionToken, secondOptionToken).map { optionToken ->
                OptionQuantity(
                    productOptionToken = optionToken,
                    onHandQuantity = Quantity(10),
                    committedQuantity = Quantity(1),
                )
            },
            changeSource = changeSource,
            inventoryLocationToken = inventoryLocationToken,
        )
    }
}
