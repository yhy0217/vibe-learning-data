package com.faire.catalogs.inventory

import com.faire.catalogs.brand.inventory.FakeBrandReferenceFetcher
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionLocationAvailableInventoryUnit
import com.faire.catalogs.inventory.persistence.entities.DbInventoryLocation
import com.faire.catalogs.inventory.persistence.queries.ProductOptionLocationAvailableInventoryUnitQueries
import com.faire.catalogs.inventory.service.LocationInventoryDataManipulator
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
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val CATALOGS_APP_NAME = "catalogs"
private const val ORDER_UNITS = 4L

@MiskTest(startService = false)
@TagProductArea(ProductArea.INVENTORY)
internal class OffboardedFaireLocationOnHandTest {
    private val owningBrandCache = FakeOwningBrandCache()
    private val brandReferenceFetcher = FakeBrandReferenceFetcher()
    private val changeSource = ProductCreationSource.ORDER_MANAGEMENT_SOURCE

    @MiskTestModule
    private val module = offboardedFaireLocationOnHandTestModule()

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
            brandReferenceFetcher = brandReferenceFetcher,
            availableFactory = locationAvailableFactory,
        )
    }

    @Test
    fun `shipping an open order after off-boarding keeps FAIRE on-hand at zero`() {
        offboardWithOpenOrder()

        ship(faireLocationToken)

        assertRow(faireLocationToken, onHand = 0, committed = 0)
    }

    @Test
    fun `canceling an open order after off-boarding leaves FAIRE at zero`() {
        offboardWithOpenOrder()

        transactor.callPrimary { session -> adjustCommitted(session, faireLocationToken, -ORDER_UNITS) }

        assertRow(faireLocationToken, onHand = 0, committed = 0)
    }

    @Test
    fun `unshipping and reshipping after off-boarding keeps FAIRE on-hand at zero`() {
        offboardWithOpenOrder()
        ship(faireLocationToken)

        unship(faireLocationToken)
        assertRow(faireLocationToken, onHand = 0, committed = ORDER_UNITS)

        ship(faireLocationToken)
        assertRow(faireLocationToken, onHand = 0, committed = 0)
    }

    @Test
    fun `unshipping then canceling after off-boarding does not leave FAIRE stock behind`() {
        offboardWithOpenOrder()
        ship(faireLocationToken)
        unship(faireLocationToken)

        transactor.callPrimary { session -> adjustCommitted(session, faireLocationToken, -ORDER_UNITS) }

        assertRow(faireLocationToken, onHand = 0, committed = 0)
    }

    @Test
    fun `adjustments move negative FAIRE on-hand toward zero but not past it`() {
        seedFaireRow(onHand = 0, committed = ORDER_UNITS)
        ship(faireLocationToken)
        brandReferenceFetcher.fbfBrand = false

        transactor.callPrimary { session -> adjustOnHand(session, faireLocationToken, -1) }
        assertRow(faireLocationToken, onHand = -ORDER_UNITS, committed = 0)

        transactor.callPrimary { session -> adjustOnHand(session, faireLocationToken, ORDER_UNITS + 1) }
        assertRow(faireLocationToken, onHand = 0, committed = 0)
    }

    @Test
    fun `adjustments move positive FAIRE on-hand toward zero but not past it`() {
        seedFaireRow(onHand = 5, committed = 0)
        brandReferenceFetcher.fbfBrand = false

        transactor.callPrimary { session -> adjustOnHand(session, faireLocationToken, 3) }
        assertRow(faireLocationToken, onHand = 5, committed = 0)

        transactor.callPrimary { session -> adjustOnHand(session, faireLocationToken, -3) }
        assertRow(faireLocationToken, onHand = 2, committed = 0)

        transactor.callPrimary { session -> adjustOnHand(session, faireLocationToken, -3) }
        assertRow(faireLocationToken, onHand = 0, committed = 0)
    }

    @Test
    fun `active FbF brands still take FAIRE on-hand below zero`() {
        seedFaireRow(onHand = 0, committed = ORDER_UNITS)

        ship(faireLocationToken)

        assertRow(faireLocationToken, onHand = -ORDER_UNITS, committed = 0)
    }

    @Test
    fun `BRAND location on-hand can still go below zero after off-boarding`() {
        transactor.callPrimary { session ->
            resetOnHand(session, brandLocationToken, Quantity(0))
            adjustCommitted(session, brandLocationToken, ORDER_UNITS)
        }
        brandReferenceFetcher.fbfBrand = false

        ship(brandLocationToken)

        assertRow(brandLocationToken, onHand = -ORDER_UNITS, committed = 0)
    }

    private fun offboardWithOpenOrder() {
        seedFaireRow(onHand = 0, committed = ORDER_UNITS)
        brandReferenceFetcher.fbfBrand = false
    }

    private fun seedFaireRow(onHand: Long, committed: Long) {
        transactor.callPrimary { session ->
            resetOnHand(session, faireLocationToken, Quantity(onHand))
            adjustCommitted(session, faireLocationToken, committed)
        }
    }

    private fun ship(inventoryLocationToken: Token<INVENTORY_LOCATION>) {
        transactor.callPrimary { session ->
            adjustOnHand(session, inventoryLocationToken, -ORDER_UNITS)
            adjustCommitted(session, inventoryLocationToken, -ORDER_UNITS)
        }
    }

    private fun unship(inventoryLocationToken: Token<INVENTORY_LOCATION>) {
        transactor.callPrimary { session ->
            adjustOnHand(session, inventoryLocationToken, ORDER_UNITS)
            adjustCommitted(session, inventoryLocationToken, ORDER_UNITS)
        }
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

    private fun adjustOnHand(
        session: WriteSession,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
        units: Long,
    ) {
        manipulator.adjustOnHandUnits(
            session = session,
            productToken = productToken,
            adjustments = listOf(ProductOptionInventoryAdjustment(productOptionToken, Adjustment(units))),
            changeSource = changeSource,
            inventoryLocationToken = inventoryLocationToken,
        )
    }

    private fun adjustCommitted(
        session: WriteSession,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
        units: Long,
    ) {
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
            val available = ProductOptionLocationAvailableInventoryUnitQueries
                .singleOrNullByProductOptionTokenAndInventoryLocationToken(
                    session = session,
                    productOptionToken = productOptionToken,
                    inventoryLocationToken = inventoryLocationToken,
                )
            assertThat(available?.replicatedOnHandUnits).isQuantity(onHand)
            assertThat(available?.replicatedCommittedUnits).isQuantity(committed)
        }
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

private fun offboardedFaireLocationOnHandTestModule(): KAbstractModule {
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
