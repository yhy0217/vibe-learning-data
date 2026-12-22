package com.faire.catalogs.inventory

import com.faire.api.isPreconditionFailed
import com.faire.catalogs.brand.inventory.FakeBrandReferenceFetcher
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionLocationAvailableInventoryUnit
import com.faire.catalogs.inventory.persistence.entities.DbInventoryLocation
import com.faire.catalogs.inventory.persistence.queries.ProductOptionLocationAvailableInventoryUnitQueries
import com.faire.catalogs.inventory.persistence.queries.ProductOptionLocationCommittedInventoryUnitQueries
import com.faire.catalogs.inventory.persistence.queries.ProductOptionLocationOnHandInventoryUnitQueries
import com.faire.catalogs.inventory.service.LocationInventoryDataManipulator
import com.faire.catalogs.inventory.service.ProductInventoryReset
import com.faire.catalogs.inventory.service.ProductOptionInventoryAdjustment
import com.faire.catalogs.test.inventory.InventoryUnitEntitiesTestModule
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DisplayableEntityFinder
import com.faire.persistence.ReadSession
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.product.FakeOwningBrandCache
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryAdjustment.Adjustment
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.products.inventory.InventoryQuantityAdaptersModule
import com.faire.products.inventory.isQuantity
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.WebConfig
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val CATALOGS_APP_NAME = "catalogs"

@MiskTest(startService = false)
@TagProductArea(ProductArea.INVENTORY)
internal class FaireLocationRowCreationTest {
    private val owningBrandCache = FakeOwningBrandCache()
    private val changeSource = ProductCreationSource.FULFILLED_BY_FAIRE_SOURCE

    @MiskTestModule
    private val module = faireLocationRowCreationTestModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var locationAvailableFactory: DbCatalogsProductOptionLocationAvailableInventoryUnit.Factory

    @Inject
    private lateinit var inventoryLocationFactory: DbInventoryLocation.Factory

    private lateinit var manipulator: LocationInventoryDataManipulator
    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var productOptionToken: Token<PRODUCT_OPTION>
    private lateinit var brandLocationToken: Token<INVENTORY_LOCATION>
    private lateinit var faireLocationToken: Token<INVENTORY_LOCATION>

    @BeforeEach
    fun setUp() {
        brandToken = Token.generate()
        productToken = Token.generate()
        productOptionToken = Token.generate()
        owningBrandCache.setOwningBrand(productToken, brandToken)
        owningBrandCache.setOwningBrandForOption(productOptionToken, brandToken)
        brandLocationToken = seedInventoryLocation(InventoryLocationManagedBy.BRAND)
        faireLocationToken = seedInventoryLocation(InventoryLocationManagedBy.FAIRE)
        manipulator = LocationInventoryDataManipulator(
            owningBrandCache = owningBrandCache,
            brandReferenceFetcher = FakeBrandReferenceFetcher(),
            availableFactory = locationAvailableFactory,
        )
    }

    @Test
    fun `every write other than an on-hand reset to a quantity is rejected on a missing FAIRE row`() {
        val writes = listOf<(WriteSession) -> Unit>(
            { session -> adjustOnHand(session, faireLocationToken, 5) },
            { session -> adjustCommitted(session, faireLocationToken, 2) },
            { session -> resetCommitted(session, faireLocationToken, 2) },
            { session -> resetAvailable(session, Quantity(5)) },
            { session -> resetOnHand(session, faireLocationToken, InventoryQuantity.Untracked) },
            { session -> resetOnHandInSession(session, InventoryQuantity.Untracked) },
            { session -> resetUnitsForBrand(session, onHand = null, committed = Quantity(2)) },
            { session -> resetUnitsForBrand(session, onHand = InventoryQuantity.Untracked, committed = null) },
        )

        for (write in writes) {
            assertThatThrownBy {
                transactor.callPrimary { session -> write(session) }
            }.isPreconditionFailed()
        }

        assertNoRow(faireLocationToken)
    }

    @Test
    fun `on-hand reset to a quantity creates the FAIRE row`() {
        transactor.callPrimary { session -> resetOnHand(session, faireLocationToken, Quantity(5)) }

        assertRow(faireLocationToken, onHand = 5, committed = 0)
    }

    @Test
    fun `on-hand reset in session to a quantity creates the FAIRE row`() {
        transactor.callPrimary { session -> resetOnHandInSession(session, Quantity(5)) }

        assertRow(faireLocationToken, onHand = 5, committed = 0)
    }

    @Test
    fun `batch reset with an on-hand quantity creates the FAIRE row and sets committed`() {
        transactor.callPrimary { session ->
            resetUnitsForBrand(session, onHand = Quantity(5), committed = Quantity(2))
        }

        assertRow(faireLocationToken, onHand = 5, committed = 2)
    }

    @Test
    fun `any write is allowed once the FAIRE row exists`() {
        transactor.callPrimary { session -> resetOnHand(session, faireLocationToken, Quantity(5)) }

        transactor.callPrimary { session ->
            adjustOnHand(session, faireLocationToken, 3)
            adjustCommitted(session, faireLocationToken, 2)
        }

        assertRow(faireLocationToken, onHand = 8, committed = 2)
    }

    @Test
    fun `committed adjust still creates a missing BRAND row`() {
        transactor.callPrimary { session -> adjustCommitted(session, brandLocationToken, 2) }

        transactor.callPrimaryReadOnly { session ->
            val available = findAvailable(session, brandLocationToken)
            assertThat(available?.replicatedOnHandUnits).isEqualTo(InventoryQuantity.Untracked)
            assertThat(available?.replicatedCommittedUnits).isQuantity(2)
        }
    }

    private fun resetOnHandInSession(session: WriteSession, onHand: InventoryQuantity) {
        manipulator.resetOnHandUnitsInSession(
            session = session,
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            onHandQuantity = onHand,
            changeSource = changeSource,
            inventoryLocationToken = faireLocationToken,
        )
    }

    private fun resetAvailable(session: WriteSession, available: InventoryQuantity) {
        manipulator.resetAvailableUnits(
            session = session,
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            availableQuantity = available,
            changeSource = changeSource,
            inventoryLocationToken = faireLocationToken,
        )
    }

    private fun resetUnitsForBrand(session: WriteSession, onHand: InventoryQuantity?, committed: Quantity?) {
        manipulator.resetUnitsForBrand(
            session = session,
            brandToken = brandToken,
            resets = listOf(
                ProductInventoryReset(
                    productToken = productToken,
                    onHandQuantitiesByProductOptionToken = listOfNotNull(onHand?.let { productOptionToken to it })
                        .toMap(),
                    committedQuantitiesByProductOptionToken = listOfNotNull(
                        committed?.let { productOptionToken to it },
                    ).toMap(),
                ),
            ),
            changeSource = changeSource,
            inventoryLocationToken = faireLocationToken,
        )
    }

    private fun resetOnHand(
        session: WriteSession,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
        onHand: InventoryQuantity,
    ) {
        manipulator.resetOnHandUnits(
            session = session,
            productToken = productToken,
            quantitiesByProductOptionToken = mapOf(productOptionToken to onHand),
            changeSource = changeSource,
            inventoryLocationToken = inventoryLocationToken,
        )
    }

    private fun resetCommitted(session: WriteSession, inventoryLocationToken: Token<INVENTORY_LOCATION>, units: Long) {
        manipulator.resetCommittedUnits(
            session = session,
            productToken = productToken,
            quantitiesByProductOptionToken = mapOf(productOptionToken to Quantity(units)),
            changeSource = changeSource,
            inventoryLocationToken = inventoryLocationToken,
        )
    }

    private fun adjustOnHand(session: WriteSession, inventoryLocationToken: Token<INVENTORY_LOCATION>, units: Long) {
        manipulator.adjustOnHandUnits(
            session = session,
            productToken = productToken,
            adjustments = listOf(ProductOptionInventoryAdjustment(productOptionToken, Adjustment(units))),
            changeSource = changeSource,
            inventoryLocationToken = inventoryLocationToken,
        )
    }

    private fun adjustCommitted(session: WriteSession, inventoryLocationToken: Token<INVENTORY_LOCATION>, units: Long) {
        manipulator.adjustCommittedUnits(
            session = session,
            productToken = productToken,
            adjustments = listOf(ProductOptionInventoryAdjustment(productOptionToken, Adjustment(units))),
            changeSource = changeSource,
            inventoryLocationToken = inventoryLocationToken,
        )
    }

    private fun assertRow(inventoryLocationToken: Token<INVENTORY_LOCATION>, onHand: Long, committed: Long) {
        transactor.callPrimaryReadOnly { session ->
            val available = findAvailable(session, inventoryLocationToken)
            assertThat(available?.replicatedOnHandUnits).isQuantity(onHand)
            assertThat(available?.replicatedCommittedUnits).isQuantity(committed)
        }
    }

    private fun assertNoRow(inventoryLocationToken: Token<INVENTORY_LOCATION>) {
        transactor.callPrimaryReadOnly { session ->
            assertThat(findAvailable(session, inventoryLocationToken)).isNull()
            assertThat(
                ProductOptionLocationOnHandInventoryUnitQueries
                    .singleOrNullByProductOptionTokenAndInventoryLocationToken(
                        session = session,
                        productOptionToken = productOptionToken,
                        inventoryLocationToken = inventoryLocationToken,
                    ),
            ).isNull()
            assertThat(
                ProductOptionLocationCommittedInventoryUnitQueries
                    .singleOrNullByProductOptionTokenAndInventoryLocationToken(
                        session = session,
                        productOptionToken = productOptionToken,
                        inventoryLocationToken = inventoryLocationToken,
                    ),
            ).isNull()
        }
    }

    private fun findAvailable(
        session: ReadSession,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
    ): DbCatalogsProductOptionLocationAvailableInventoryUnit? {
        return ProductOptionLocationAvailableInventoryUnitQueries
            .singleOrNullByProductOptionTokenAndInventoryLocationToken(
                session = session,
                productOptionToken = productOptionToken,
                inventoryLocationToken = inventoryLocationToken,
            )
    }

    private fun seedInventoryLocation(managedBy: InventoryLocationManagedBy): Token<INVENTORY_LOCATION> {
        return transactor.callPrimary { session ->
            inventoryLocationFactory.create(
                session = session,
                brandToken = brandToken,
                brandShippingOriginToken = Token.generate(),
                displayName = "$managedBy location",
                managedBy = managedBy,
            ).token
        }
    }
}

private fun faireLocationRowCreationTestModule(): KAbstractModule {
    return object : KAbstractModule() {
        override fun configure() {
            install(
                BaseFaireMiskTestModule(
                    serviceName = CATALOGS_APP_NAME,
                    webConfig = WebConfig(port = 0),
                    installSettings = true,
                    installNoopStringTranslator = true,
                ),
            )
            install(TestCockroachDbModule(CATALOGS_APP_NAME))
            install(InventoryQuantityAdaptersModule)
            install(InventoryUnitEntitiesTestModule)
            bindSet<DisplayableEntityFinder<DbDisplayableEntity<DbImageEntity>, DbImageEntity>>()
        }
    }
}
