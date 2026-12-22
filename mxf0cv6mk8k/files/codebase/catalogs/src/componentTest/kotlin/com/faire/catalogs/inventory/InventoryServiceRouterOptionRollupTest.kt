package com.faire.catalogs.inventory

import com.faire.catalogs.brand.inventory.FakeBrandReferenceFetcher
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionAvailableInventoryUnit
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionLocationAvailableInventoryUnit
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionLocationCommittedInventoryUnit
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionLocationOnHandInventoryUnit
import com.faire.catalogs.inventory.persistence.entities.DbInventoryLocation
import com.faire.catalogs.inventory.persistence.queries.ProductOptionAvailableInventoryUnitQueries
import com.faire.catalogs.inventory.persistence.queries.ProductOptionLocationAvailableInventoryUnitQueries
import com.faire.catalogs.inventory.service.LocationInventoryDataManipulator
import com.faire.catalogs.inventory.service.ProductOptionInventoryAdjustment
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
import com.faire.persistence.inject.EntitiesModule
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

@MiskTest(startService = false)
@TagProductArea(ProductArea.INVENTORY)
internal class InventoryServiceRouterOptionRollupTest {
    private val owningBrandCache = FakeOwningBrandCache()

    @MiskTestModule
    private val module = inventoryServiceRouterTestModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var locationAvailableFactory: DbCatalogsProductOptionLocationAvailableInventoryUnit.Factory

    @Inject
    private lateinit var inventoryLocationFactory: DbInventoryLocation.Factory

    private lateinit var router: LocationInventoryDataManipulator
    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var productOptionToken: Token<PRODUCT_OPTION>

    @BeforeEach
    fun setUp() {
        brandToken = Token.generate()
        productToken = Token.generate()
        productOptionToken = Token.generate()
        owningBrandCache.setOwningBrand(productToken, brandToken)
        owningBrandCache.setOwningBrandForOption(productOptionToken, brandToken)
        router = LocationInventoryDataManipulator(
            owningBrandCache = owningBrandCache,
            brandReferenceFetcher = FakeBrandReferenceFetcher(),
            availableFactory = locationAvailableFactory,
        )
    }

    @Test
    fun `writes keep the option-level available row equal to the location totals`() {
        assertOptionAvailableRollsUpAfterWrites()
    }

    @Test
    fun `first write for a new option creates the option-level available row`() {
        val locationToken = seedInventoryLocation()

        transactor.callPrimary { session ->
            assertThat(ProductOptionAvailableInventoryUnitQueries.findByTokenOrNull(session, productOptionToken))
                .isNull()
            router.resetOnHandUnits(
                session = session,
                productToken = productToken,
                quantitiesByProductOptionToken = mapOf(productOptionToken to Quantity(12)),
                inventoryLocationToken = locationToken,
                changeSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val available = ProductOptionAvailableInventoryUnitQueries.findByToken(session, productOptionToken)
            assertThat(available.replicatedOnHandUnits).isQuantity(12)
            assertThat(available.replicatedCommittedUnits).isQuantity(0)
        }
    }

    @Test
    fun `option-level available row is untracked with no committed units when the option has no location rows`() {
        transactor.callPrimary { session ->
            val available = DbCatalogsProductOptionAvailableInventoryUnit.findOrCreateForUpdate(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
            )
            assertThat(available.replicatedOnHandUnits).isEqualTo(InventoryQuantity.Untracked)
            assertThat(available.replicatedCommittedUnits).isQuantity(0)
        }
    }

    @Test
    fun `option-level available row is untracked when any location is untracked`() {
        val trackedLocationToken = seedInventoryLocation()
        val untrackedLocationToken = seedInventoryLocation(InventoryLocationManagedBy.FAIRE)

        transactor.callPrimary { session ->
            createLocationAvailable(session, trackedLocationToken, Quantity(5), Quantity(1))
            createLocationAvailable(session, untrackedLocationToken, InventoryQuantity.Untracked, Quantity(2))
        }

        transactor.callPrimaryReadOnly { session ->
            val available = ProductOptionAvailableInventoryUnitQueries.findByToken(session, productOptionToken)
            assertThat(available.replicatedOnHandUnits).isEqualTo(InventoryQuantity.Untracked)
            assertThat(available.replicatedCommittedUnits).isQuantity(3)
        }
    }

    @Test
    fun `option-level available row sums tracked locations`() {
        val firstLocationToken = seedInventoryLocation()
        val secondLocationToken = seedInventoryLocation(InventoryLocationManagedBy.FAIRE)

        transactor.callPrimary { session ->
            createLocationAvailable(session, firstLocationToken, Quantity(5), Quantity(1))
            createLocationAvailable(session, secondLocationToken, Quantity(7), Quantity(2))
        }

        transactor.callPrimaryReadOnly { session ->
            val available = ProductOptionAvailableInventoryUnitQueries.findByToken(session, productOptionToken)
            assertThat(available.replicatedOnHandUnits).isQuantity(12)
            assertThat(available.replicatedCommittedUnits).isQuantity(3)
            assertThat(available.availableUnits).isQuantity(9)
        }
    }

    private fun createLocationAvailable(
        session: WriteSession,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
        onHand: InventoryQuantity,
        committed: Quantity,
    ) {
        locationAvailableFactory.create(
            session = session,
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            inventoryLocationToken = inventoryLocationToken,
            onHandUnits = onHand,
            committedUnits = committed,
        )
    }

    private fun assertOptionAvailableRollsUpAfterWrites() {
        val locationToken = seedInventoryLocation()

        transactor.callPrimary { session ->
            router.resetOnHandUnitsInSession(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                onHandQuantity = Quantity(10),
                inventoryLocationToken = locationToken,
                changeSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE,
            )
            assertOptionAvailableEqualsLocationTotals(session)
            assertThat(optionAvailable(session).replicatedOnHandUnits).isQuantity(10)

            router.adjustOnHandUnits(
                session = session,
                productToken = productToken,
                adjustments = listOf(ProductOptionInventoryAdjustment(productOptionToken, Adjustment(5))),
                inventoryLocationToken = locationToken,
                changeSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE,
            )
            assertOptionAvailableEqualsLocationTotals(session)
            assertThat(optionAvailable(session).replicatedOnHandUnits).isQuantity(15)

            router.adjustCommittedUnits(
                session = session,
                productToken = productToken,
                adjustments = listOf(ProductOptionInventoryAdjustment(productOptionToken, Adjustment(3))),
                inventoryLocationToken = locationToken,
                changeSource = ProductCreationSource.ORDER_MANAGEMENT_SOURCE,
            )
            assertOptionAvailableEqualsLocationTotals(session)

            router.resetCommittedUnits(
                session = session,
                productToken = productToken,
                quantitiesByProductOptionToken = mapOf(productOptionToken to Quantity(4)),
                inventoryLocationToken = locationToken,
                changeSource = ProductCreationSource.ORDER_MANAGEMENT_SOURCE,
            )
            assertOptionAvailableEqualsLocationTotals(session)
            assertThat(optionAvailable(session).replicatedCommittedUnits).isQuantity(4)

            router.resetOnHandUnits(
                session = session,
                productToken = productToken,
                quantitiesByProductOptionToken = mapOf(productOptionToken to Quantity(20)),
                inventoryLocationToken = locationToken,
                changeSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE,
            )
            assertOptionAvailableEqualsLocationTotals(session)
            assertThat(optionAvailable(session).replicatedOnHandUnits).isQuantity(20)

            router.resetAvailableUnits(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                availableQuantity = Quantity(7),
                inventoryLocationToken = locationToken,
                changeSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE,
            )
            assertOptionAvailableEqualsLocationTotals(session)
        }

        transactor.callPrimaryReadOnly { session ->
            val available = optionAvailable(session)
            assertThat(available.replicatedOnHandUnits).isQuantity(11)
            assertThat(available.replicatedCommittedUnits).isQuantity(4)
            assertThat(available.availableUnits).isQuantity(7)
        }
    }

    private fun optionAvailable(session: ReadSession): DbCatalogsProductOptionAvailableInventoryUnit {
        return ProductOptionAvailableInventoryUnitQueries.findByToken(session, productOptionToken)
    }

    private fun assertOptionAvailableEqualsLocationTotals(session: ReadSession) {
        val locationUnits = ProductOptionLocationAvailableInventoryUnitQueries
            .findByProductOptionToken(session, productOptionToken)
        val expectedOnHand = locationUnits.map { it.replicatedOnHandUnits }
            .fold<InventoryQuantity, InventoryQuantity>(Quantity.Zero) { total, units ->
                when (total) {
                    is InventoryQuantity.Untracked -> total
                    is Quantity -> when (units) {
                        is InventoryQuantity.Untracked -> units
                        is Quantity -> total + units
                    }
                }
            }
        val expectedCommitted = locationUnits.fold(Quantity.Zero) { total, units ->
            total + units.replicatedCommittedUnits
        }

        val available = optionAvailable(session)
        assertThat(available.replicatedOnHandUnits).isEqualTo(expectedOnHand)
        assertThat(available.replicatedCommittedUnits).isEqualTo(expectedCommitted)
    }

    private fun seedInventoryLocation(
        managedBy: InventoryLocationManagedBy = InventoryLocationManagedBy.BRAND,
    ): Token<INVENTORY_LOCATION> {
        return transactor.callPrimary { session ->
            inventoryLocationFactory.create(
                session = session,
                brandToken = brandToken,
                brandShippingOriginToken = Token.generate(),
                displayName = "Warehouse",
                managedBy = managedBy,
            ).token
        }
    }
}

private fun inventoryServiceRouterTestModule(): KAbstractModule {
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
            install(
                EntitiesModule(
                    DbCatalogsProductOptionAvailableInventoryUnit::class,
                    DbCatalogsProductOptionLocationAvailableInventoryUnit::class,
                    DbCatalogsProductOptionLocationCommittedInventoryUnit::class,
                    DbCatalogsProductOptionLocationOnHandInventoryUnit::class,
                    DbInventoryLocation::class,
                ),
            )
            bindSet<DisplayableEntityFinder<DbDisplayableEntity<DbImageEntity>, DbImageEntity>>()
        }
    }
}
