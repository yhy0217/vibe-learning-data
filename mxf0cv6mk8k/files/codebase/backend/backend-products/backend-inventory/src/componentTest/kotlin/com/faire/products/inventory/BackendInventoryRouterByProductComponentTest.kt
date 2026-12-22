package com.faire.products.inventory

import com.faire.api.isNotFound
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting
import com.faire.catalogs.products.inventory.InventoryLocationEvent
import com.faire.catalogs.products.inventory.LocationOnHandInventoryChangeEvent
import com.faire.catalogs.products.inventory.resetOnHandInventory
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SHIPPING_ORIGIN
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.toToken
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.Transactor
import com.faire.product.FakeOwningBrandCache
import com.faire.product.OwningBrandCache
import com.faire.product.inventory.DbBackendInventoryLocation
import com.faire.product.inventory.DbBackendProductOptionInventoryUnit
import com.faire.product.inventory.DbBackendProductOptionLocationAvailableInventoryUnit
import com.faire.product.inventory.DbBackendProductOptionLocationCommittedInventoryUnit
import com.faire.product.inventory.DbBackendProductOptionLocationOnHandInventoryUnit
import com.faire.product.inventory.ProductOptionInventoryEntitiesModule
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.settings.SettingsBinderModule
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.FaireTestRule
import com.faire.test.asserts.containsExactly
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Before
import org.junit.Rule
import org.junit.Test

private const val PAGE_SIZE = 500
private val OPTION_LEVEL_ON_HAND = Quantity(10)
private val LOCATION_LEVEL_ON_HAND = Quantity(77)

@TagProductArea(ProductArea.INVENTORY)
internal class BackendInventoryRouterByProductComponentTest {
    @get:Rule
    val rule: FaireTestRule = BackendComponentTestRule.Builder()
        .withEntities(
            DbBackendProductOptionInventoryUnit::class,
            DbBackendInventoryLocation::class,
            DbBackendProductOptionLocationOnHandInventoryUnit::class,
            DbBackendProductOptionLocationCommittedInventoryUnit::class,
            DbBackendProductOptionLocationAvailableInventoryUnit::class,
        )
        .addModules(BackendDbInfraTestModule)
        .addModules(ProductOptionInventoryEntitiesModule)
        .addModules(InventoryQuantityAdaptersModule)
        .addModules(BackendInventoryRouterModule)
        .addModules(SettingsBinderModule.buildCollections(CatalogsInventorySetting))
        .addModules(
            object : KAbstractModule() {
                override fun configure() {
                    bind<OwningBrandCache>().to<FakeOwningBrandCache>()
                }
            },
        )
        .build()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var eventBus: TestEventBus

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    @Inject
    private lateinit var owningBrandCache: FakeOwningBrandCache

    @Inject
    private lateinit var router: BackendInventoryServiceRouter

    private val brandToken = Token.generate<BRAND>()
    private val productToken = "pa".toToken<PRODUCT>()
    private val laterProductToken = "pb".toToken<PRODUCT>()
    private val optionToken = Token.generate<PRODUCT_OPTION>()
    private val locationToken = Token.generate<INVENTORY_LOCATION>()
    private val inventoryKey = OptionInventoryKey(productToken, optionToken)

    @Before
    fun setUp() {
        owningBrandCache.setOwningBrand(productToken, brandToken)
        owningBrandCache.setOwningBrand(laterProductToken, brandToken)
    }

    @Test
    fun `reads location quantities and ignores option-level quantities`() {
        seedOptionLevelInventory()
        seedLocationInventory()

        assertThat(onHandByInventoryKey()).containsExactly(inventoryKey to LOCATION_LEVEL_ON_HAND)
    }

    @Test
    fun `reads the BRAND-managed location for a brand that also has a FAIRE-managed location`() {
        seedLocationInventory()
        val faireLocationToken = Token.generate<INVENTORY_LOCATION>()
        seedInventoryLocation(
            inventoryLocationToken = faireLocationToken,
            managedBy = InventoryLocationManagedBy.FAIRE,
            brandShippingOriginToken = Token.generate(),
        )
        seedLocationOnHand(inventoryLocationToken = faireLocationToken, onHandQuantity = Quantity(5))

        assertThat(onHandByInventoryKey()).containsExactly(inventoryKey to LOCATION_LEVEL_ON_HAND)
    }

    @Test
    fun `pages location rows across products in key order without repeating or dropping any`() {
        seedInventoryLocation()
        listOf("oa".toToken<PRODUCT_OPTION>(), "ob".toToken(), "oc".toToken())
            .forEach { seedLocationOnHand(it) }
        seedLocationOnHand("od".toToken(), laterProductToken)

        assertPagesAcrossProducts()
    }

    @Test
    fun `reads an option with no row at a FAIRE-managed location as zero`() {
        val optionWithoutInventoryToken = Token.generate<PRODUCT_OPTION>()
        owningBrandCache.setOwningBrandForOption(optionToken, brandToken)
        owningBrandCache.setOwningBrandForOption(optionWithoutInventoryToken, brandToken)
        seedInventoryLocation(managedBy = InventoryLocationManagedBy.FAIRE)
        seedLocationOnHand(onHandQuantity = Quantity(5))

        val quantities = quantitiesAtLocation(setOf(optionToken, optionWithoutInventoryToken))

        assertThat(quantities).containsExactly(
            optionToken to BackendOptionInventoryQuantities(onHand = Quantity(5), committed = Quantity.Zero),
            optionWithoutInventoryToken to
                BackendOptionInventoryQuantities(onHand = Quantity.Zero, committed = Quantity.Zero),
        )
    }

    @Test
    fun `omits an option with no row at a BRAND-managed location`() {
        owningBrandCache.setOwningBrandForOption(optionToken, brandToken)
        seedInventoryLocation()

        assertThat(quantitiesAtLocation(setOf(optionToken))).isEmpty()
    }

    @Test
    fun `omits an option with no row at a location that has not replicated`() {
        owningBrandCache.setOwningBrandForOption(optionToken, brandToken)

        assertThat(quantitiesAtLocation(setOf(optionToken))).isEmpty()
    }

    @Test
    fun `omits another brand's option from a location read`() {
        val otherBrandOptionToken = Token.generate<PRODUCT_OPTION>()
        owningBrandCache.setOwningBrandForOption(optionToken, brandToken)
        owningBrandCache.setOwningBrandForOption(otherBrandOptionToken, Token.generate())
        seedInventoryLocation(managedBy = InventoryLocationManagedBy.FAIRE)

        assertThat(quantitiesAtLocation(setOf(optionToken, otherBrandOptionToken)).keys).containsExactly(optionToken)
    }

    @Test
    fun `rejects an option with no owning brand`() {
        assertThatThrownBy { quantitiesAtLocation(setOf(optionToken)) }.isNotFound()
    }

    /**
     * The second page straddles the product boundary, so it exercises both halves of the keyset predicate: the
     * same-product half returns "oc" and the later-product half returns "od".
     */
    private fun assertPagesAcrossProducts() {
        val firstPage = rowsForProducts(limit = 2)
        val secondPage = rowsForProducts(limit = 2, after = firstPage.last().inventoryKey)
        val thirdPage = rowsForProducts(limit = 2, after = secondPage.last().inventoryKey)

        assertThat(firstPage.map { it.inventoryKey }).containsExactly(
            OptionInventoryKey(productToken, "oa".toToken()),
            OptionInventoryKey(productToken, "ob".toToken()),
        )
        assertThat(secondPage.map { it.inventoryKey }).containsExactly(
            OptionInventoryKey(productToken, "oc".toToken()),
            OptionInventoryKey(laterProductToken, "od".toToken()),
        )
        assertThat(thirdPage).isEmpty()
    }

    private fun rowsForProducts(
        limit: Int = PAGE_SIZE,
        after: OptionInventoryKey? = null,
    ): List<BackendOptionOnHandInventoryQuantityRow> {
        return transactor.callReplicaReadOnly { session ->
            router.getOnHandQuantitiesForBrandProductsPaginatedInSession(
                session = session,
                brandToken = brandToken,
                productTokens = setOf(productToken, laterProductToken),
                limit = limit,
                after = after,
            )
        }
    }

    private fun quantitiesAtLocation(
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, BackendOptionInventoryQuantities> {
        return transactor.callReplicaReadOnly { session ->
            router.getQuantitiesInSession(session, productOptionTokens, locationToken)
        }
    }

    private fun onHandByInventoryKey(): Map<OptionInventoryKey, InventoryQuantity> {
        return rowsForProducts().associate { row -> row.inventoryKey to row.onHand }
    }

    private fun seedOptionLevelInventory(
        productOptionToken: Token<PRODUCT_OPTION> = optionToken,
        owningProductToken: Token<PRODUCT> = productToken,
    ) {
        serviceEventFixture.resetOnHandInventory(
            brandToken = brandToken,
            productToken = owningProductToken,
            productOptionToken = productOptionToken,
            onHandQuantity = OPTION_LEVEL_ON_HAND,
        )
    }

    private fun seedLocationInventory() {
        seedInventoryLocation()
        seedLocationOnHand()
    }

    private fun seedInventoryLocation(
        inventoryLocationToken: Token<INVENTORY_LOCATION> = locationToken,
        managedBy: InventoryLocationManagedBy = InventoryLocationManagedBy.BRAND,
        brandShippingOriginToken: Token<BRAND_SHIPPING_ORIGIN>? = null,
    ) {
        eventBus.simulatePublish(
            InventoryLocationEvent(
                token = inventoryLocationToken,
                version = 0,
                brandToken = brandToken,
                brandShippingOriginToken = brandShippingOriginToken,
                displayName = "Warehouse A",
                managedBy = managedBy,
            ),
        )
    }

    private fun seedLocationOnHand(
        productOptionToken: Token<PRODUCT_OPTION> = optionToken,
        owningProductToken: Token<PRODUCT> = productToken,
        inventoryLocationToken: Token<INVENTORY_LOCATION> = locationToken,
        onHandQuantity: Quantity = LOCATION_LEVEL_ON_HAND,
    ) {
        eventBus.simulatePublish(
            LocationOnHandInventoryChangeEvent(
                brandToken = brandToken,
                productToken = owningProductToken,
                productOptionToken = productOptionToken,
                inventoryLocationToken = inventoryLocationToken,
                version = 0,
                onHandQuantity = onHandQuantity,
            ),
        )
    }
}
