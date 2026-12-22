package com.faire.catalogs.inventory

import com.faire.catalogs.TestCatalogsAppModule
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionAvailableInventoryUnit
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionLocationAvailableInventoryUnit
import com.faire.catalogs.inventory.persistence.entities.DbInventoryLocation
import com.faire.catalogs.inventory.persistence.queries.ProductOptionAvailableInventoryUnitQueries
import com.faire.catalogs.inventory.persistence.queries.ProductOptionLocationCommittedInventoryUnitQueries
import com.faire.catalogs.inventory.persistence.queries.ProductOptionLocationOnHandInventoryUnitQueries
import com.faire.catalogs.products.inventory.AvailableInventoryChangeEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.persistence.RegexQueryInterceptor
import com.faire.persistence.Transactor
import com.faire.persistence.UnsafeTransactor
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.isQuantity
import com.faire.products.inventory.isUntracked
import com.faire.test.RunJobs
import jakarta.inject.Inject
import jakarta.inject.Named
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.math.BigInteger

private val selectLocationInventoryUnitsPattern = Regex(
    "SELECT\\s+.+\\bFROM\\b\\s+product_option_location_(?:available|committed|on_hand)_inventory_units\\b",
    setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE),
)

private object DbCatalogsProductOptionAvailableInventoryUnitComponentTestModule : KAbstractModule() {
    override fun configure() {
        install(TestCatalogsAppModule)
        install(RegexQueryInterceptor.Module(Named("selectLocation"), selectLocationInventoryUnitsPattern))
    }
}

@MiskTest(startService = false)
@TagProductArea(ProductArea.INVENTORY)
internal class DbCatalogsProductOptionAvailableInventoryUnitComponentTest {
    @MiskTestModule
    private val module = DbCatalogsProductOptionAvailableInventoryUnitComponentTestModule

    @Inject
    lateinit var transactor: Transactor

    @Inject
    lateinit var unsafeTransactor: UnsafeTransactor

    @Inject
    lateinit var eventBus: TestEventBus

    @Inject
    @field:Named("selectLocation")
    private lateinit var selectLocationQueryInterceptor: RegexQueryInterceptor

    @Inject
    private lateinit var locationAvailableFactory: DbCatalogsProductOptionLocationAvailableInventoryUnit.Factory

    @Inject
    private lateinit var inventoryLocationFactory: DbInventoryLocation.Factory

    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()
    private val productOptionToken = Token.generate<PRODUCT_OPTION>()

    @BeforeEach
    fun setup() {
        eventBus.clearAllEvents()
    }

    @Test
    fun `findOrCreateForUpdate without location rows is untracked with zero committed`() {
        transactor.callPrimary { session ->
            val availableInventory = DbCatalogsProductOptionAvailableInventoryUnit.findOrCreateForUpdate(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
            )
            assertThat(availableInventory.availableUnits).isUntracked()
            assertThat(availableInventory.replicatedOnHandUnits).isUntracked()
            assertThat(availableInventory.replicatedCommittedUnits).isQuantity(0L)
        }
    }

    @Test
    fun `creating a location available row rolls up into the option-level row`() {
        val locationToken = createLocation()

        transactor.callPrimary { session ->
            val locationAvailable = locationAvailableFactory.create(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                inventoryLocationToken = locationToken,
                onHandUnits = InventoryQuantity.Quantity(7),
                committedUnits = InventoryQuantity.Quantity(2),
            )
            assertThat(locationAvailable.combinedInventory?.replicatedOnHandUnits).isQuantity(7)
        }

        transactor.callPrimary { session ->
            val availableInventory = ProductOptionAvailableInventoryUnitQueries.findByToken(session, productOptionToken)
            assertThat(availableInventory.replicatedOnHandUnits).isQuantity(7)
            assertThat(availableInventory.replicatedCommittedUnits).isQuantity(2)
            assertThat(availableInventory.availableUnits).isQuantity(5)
        }
    }

    @Test
    @RunJobs
    fun `updating two locations of the same option in one session rolls up both`() {
        val locationTokens = listOf(createLocation(), createLocation())
        for (locationToken in locationTokens) {
            createLocationAvailable(locationToken)
        }

        transactor.callPrimary { session ->
            for ((index, locationToken) in locationTokens.withIndex()) {
                ProductOptionLocationOnHandInventoryUnitQueries
                    .singleOrNullByProductOptionTokenAndInventoryLocationTokenForUpdate(
                        session = session,
                        productOptionToken = productOptionToken,
                        inventoryLocationToken = locationToken,
                    )!!
                    .onHandUnits = InventoryQuantity.Quantity(index + 3L)
            }
        }

        transactor.callPrimaryReadOnly { session ->
            val availableInventory = ProductOptionAvailableInventoryUnitQueries.findByToken(session, productOptionToken)
            assertThat(availableInventory.replicatedOnHandUnits).isQuantity(7)
        }
    }

    @Test
    fun `updating location inventory entities directly changes availableUnits`() {
        val locationToken = createLocation()
        createLocationAvailable(locationToken)
        eventBus.clearAllEvents()

        val unsafeAvailableUnitsQuery = """
                SELECT available_units FROM product_option_available_inventory_units
                WHERE product_option_token = '$productOptionToken'
        """.trimIndent()

        transactor.callPrimary { session ->
            val locationOnHand = ProductOptionLocationOnHandInventoryUnitQueries
                .singleOrNullByProductOptionTokenAndInventoryLocationTokenForUpdate(
                    session = session,
                    productOptionToken = productOptionToken,
                    inventoryLocationToken = locationToken,
                )!!
            locationOnHand.onHandUnits = InventoryQuantity.Quantity(10)

            val availableInventory = ProductOptionAvailableInventoryUnitQueries.findByToken(session, productOptionToken)
            assertThat(availableInventory.availableUnits).isQuantity(10)
            assertThat(availableInventory.replicatedOnHandUnits).isQuantity(10)
        }

        assertThat(eventBus.takeEvents<AvailableInventoryChangeEvent>().single()).satisfies { ev ->
            assertThat(ev.productOptionToken).isEqualTo(productOptionToken)
            assertThat(ev.availableQuantity).isQuantity(10)
        }

        transactor.callPrimary { session ->
            val locationCommitted = ProductOptionLocationCommittedInventoryUnitQueries
                .singleOrNullByProductOptionTokenAndInventoryLocationTokenForUpdate(
                    session = session,
                    productOptionToken = productOptionToken,
                    inventoryLocationToken = locationToken,
                )!!
            locationCommitted.committedUnits = InventoryQuantity.Quantity(6)

            val availableInventory = ProductOptionAvailableInventoryUnitQueries.findByToken(session, productOptionToken)
            assertThat(availableInventory.replicatedCommittedUnits).isQuantity(6)
            assertThat(availableInventory.availableUnits).isQuantity(4)
        }

        assertThat(eventBus.takeEvents<AvailableInventoryChangeEvent>().single()).satisfies { ev ->
            assertThat(ev.productOptionToken).isEqualTo(productOptionToken)
            assertThat(ev.availableQuantity).isQuantity(4)
        }

        val availableUnits = unsafeTransactor.callUnsafeReadOnlyTransaction { session ->
            InventoryQuantity.fromNullableLong(
                session.unsafeGetNativeSingleResult<BigInteger>(unsafeAvailableUnitsQuery).toLong(),
            )
        }
        assertThat(availableUnits).isQuantity(4)
    }

    @Test
    fun `reading option-level available units does not load location rows`() {
        createLocationAvailable(createLocation(), onHand = InventoryQuantity.Quantity(10))
        selectLocationQueryInterceptor.resetQueries()

        transactor.callPrimaryReadOnly { session ->
            val availableInventory = ProductOptionAvailableInventoryUnitQueries.findByToken(session, productOptionToken)

            assertThat(availableInventory.availableUnits).isQuantity(10)
            assertThat(selectLocationQueryInterceptor.queries).isEmpty()
        }
    }

    @Test
    fun `attachLocationInventory ignores a row that is already attached`() {
        val locationToken = createLocation()

        transactor.callPrimary { session ->
            val locationAvailable = locationAvailableFactory.create(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                inventoryLocationToken = locationToken,
                onHandUnits = InventoryQuantity.Quantity(7),
                committedUnits = InventoryQuantity.Quantity(2),
            )
            val availableInventory = locationAvailable.combinedInventory!!
            availableInventory.attachLocationInventory(locationAvailable)
            availableInventory.replicateInventoryComponents()

            assertThat(availableInventory.replicatedOnHandUnits).isQuantity(7)
            assertThat(availableInventory.replicatedCommittedUnits).isQuantity(2)
        }
    }

    @Test
    fun `option-level row stays untracked until every location is tracked`() {
        val untrackedLocation = createLocation()
        val trackedLocation = createLocation()
        createLocationAvailable(untrackedLocation)
        createLocationAvailable(trackedLocation, onHand = InventoryQuantity.Quantity(4))
        assertThat(optionOnHandUnits()).isUntracked()

        setLocationOnHand(trackedLocation, InventoryQuantity.Quantity(6))
        assertThat(optionOnHandUnits()).isUntracked()

        setLocationOnHand(untrackedLocation, InventoryQuantity.Quantity(3))
        assertThat(optionOnHandUnits()).isQuantity(9)

        setLocationOnHand(trackedLocation, InventoryQuantity.Quantity(1))
        assertThat(optionOnHandUnits()).isQuantity(4)

        setLocationOnHand(untrackedLocation, InventoryQuantity.Untracked)
        assertThat(optionOnHandUnits()).isUntracked()
    }

    @Test
    fun `a location created in the same session is included when a later write rescans`() {
        val trackedLocation = createLocation()
        val newLocation = createLocation()
        createLocationAvailable(trackedLocation, onHand = InventoryQuantity.Quantity(5))

        transactor.callPrimary { session ->
            locationAvailableFactory.create(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                inventoryLocationToken = newLocation,
            )
            ProductOptionLocationOnHandInventoryUnitQueries
                .singleOrNullByProductOptionTokenAndInventoryLocationTokenForUpdate(
                    session = session,
                    productOptionToken = productOptionToken,
                    inventoryLocationToken = newLocation,
                )!!
                .onHandUnits = InventoryQuantity.Quantity(3)
        }

        assertThat(optionOnHandUnits()).isQuantity(8)
    }

    @Test
    fun `location committed changes apply their difference to the option-level row`() {
        val locationTokens = listOf(createLocation(), createLocation())
        for (locationToken in locationTokens) {
            createLocationAvailable(locationToken)
        }

        setLocationCommitted(locationTokens[0], InventoryQuantity.Quantity(5))
        setLocationCommitted(locationTokens[1], InventoryQuantity.Quantity(2))
        setLocationCommitted(locationTokens[0], InventoryQuantity.Quantity(1))

        transactor.callPrimaryReadOnly { session ->
            val availableInventory = ProductOptionAvailableInventoryUnitQueries.findByToken(session, productOptionToken)
            assertThat(availableInventory.replicatedCommittedUnits).isQuantity(3)
        }
    }

    private fun optionOnHandUnits(): InventoryQuantity = transactor.callPrimaryReadOnly { session ->
        ProductOptionAvailableInventoryUnitQueries.findByToken(session, productOptionToken).replicatedOnHandUnits
    }

    private fun setLocationOnHand(locationToken: Token<INVENTORY_LOCATION>, onHand: InventoryQuantity) {
        transactor.callPrimary { session ->
            ProductOptionLocationOnHandInventoryUnitQueries
                .singleOrNullByProductOptionTokenAndInventoryLocationTokenForUpdate(
                    session = session,
                    productOptionToken = productOptionToken,
                    inventoryLocationToken = locationToken,
                )!!
                .onHandUnits = onHand
        }
    }

    private fun setLocationCommitted(locationToken: Token<INVENTORY_LOCATION>, committed: InventoryQuantity.Quantity) {
        transactor.callPrimary { session ->
            ProductOptionLocationCommittedInventoryUnitQueries
                .singleOrNullByProductOptionTokenAndInventoryLocationTokenForUpdate(
                    session = session,
                    productOptionToken = productOptionToken,
                    inventoryLocationToken = locationToken,
                )!!
                .committedUnits = committed
        }
    }

    private fun createLocation(): Token<INVENTORY_LOCATION> {
        return transactor.callPrimary { session ->
            inventoryLocationFactory.create(
                session = session,
                brandToken = brandToken,
                brandShippingOriginToken = Token.generate(),
                displayName = "Warehouse",
                managedBy = InventoryLocationManagedBy.BRAND,
            ).token
        }
    }

    private fun createLocationAvailable(
        locationToken: Token<INVENTORY_LOCATION>,
        onHand: InventoryQuantity = InventoryQuantity.Untracked,
    ) {
        transactor.callPrimary { session ->
            locationAvailableFactory.create(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                inventoryLocationToken = locationToken,
                onHandUnits = onHand,
            )
        }
    }
}
