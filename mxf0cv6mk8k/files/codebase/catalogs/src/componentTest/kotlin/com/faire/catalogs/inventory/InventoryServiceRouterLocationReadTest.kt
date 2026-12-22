package com.faire.catalogs.inventory

import com.faire.catalogs.brand.inventory.FakeBrandReferenceFetcher
import com.faire.catalogs.inventory.api.OptionInventoryQuantities
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionAvailableInventoryUnit
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionLocationAvailableInventoryUnit
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionLocationCommittedInventoryUnit
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionLocationOnHandInventoryUnit
import com.faire.catalogs.inventory.persistence.entities.DbInventoryLocation
import com.faire.catalogs.inventory.service.LocationInventoryDataManipulator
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
import com.faire.persistence.inject.EntitiesModule
import com.faire.product.FakeOwningBrandCache
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.products.inventory.InventoryQuantityAdaptersModule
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
internal class InventoryServiceRouterLocationReadTest {
    private val owningBrandCache = FakeOwningBrandCache()

    @MiskTestModule
    private val module = locationReadTestModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var locationAvailableFactory: DbCatalogsProductOptionLocationAvailableInventoryUnit.Factory

    @Inject
    private lateinit var inventoryLocationFactory: DbInventoryLocation.Factory

    private lateinit var router: LocationInventoryDataManipulator
    private val brandToken = Token.generate<BRAND>()
    private val productToken = Token.generate<PRODUCT>()
    private val stockedOptionToken = Token.generate<PRODUCT_OPTION>()
    private val unstockedOptionToken = Token.generate<PRODUCT_OPTION>()

    @BeforeEach
    fun setUp() {
        owningBrandCache.setOwningBrand(productToken, brandToken)
        owningBrandCache.setOwningBrandForOption(stockedOptionToken, brandToken)
        owningBrandCache.setOwningBrandForOption(unstockedOptionToken, brandToken)
        router = LocationInventoryDataManipulator(
            owningBrandCache = owningBrandCache,
            brandReferenceFetcher = FakeBrandReferenceFetcher(),
            availableFactory = locationAvailableFactory,
        )
    }

    @Test
    fun `reads an option with no row at a FAIRE-managed location as zero`() {
        seedInventoryLocation(InventoryLocationManagedBy.BRAND)
        val faireLocationToken = seedInventoryLocation(InventoryLocationManagedBy.FAIRE)
        seedAvailable(faireLocationToken, onHand = Quantity(7), committed = Quantity(2))

        val quantities = readQuantities(setOf(stockedOptionToken, unstockedOptionToken), faireLocationToken)

        assertThat(quantities).isEqualTo(
            mapOf(
                stockedOptionToken to OptionInventoryQuantities(onHand = Quantity(7), committed = Quantity(2)),
                unstockedOptionToken to OptionInventoryQuantities(onHand = Quantity.Zero, committed = Quantity.Zero),
            ),
        )
        assertThat(quantities.getValue(unstockedOptionToken).available).isEqualTo(Quantity.Zero)
    }

    @Test
    fun `omits an option with no row at a BRAND-managed location`() {
        val brandLocationToken = seedInventoryLocation(InventoryLocationManagedBy.BRAND)
        seedAvailable(brandLocationToken, onHand = Quantity(4), committed = Quantity(1))

        val quantities = readQuantities(setOf(stockedOptionToken, unstockedOptionToken), brandLocationToken)

        assertThat(quantities).isEqualTo(
            mapOf(stockedOptionToken to OptionInventoryQuantities(onHand = Quantity(4), committed = Quantity(1))),
        )
    }

    @Test
    fun `omits an option with no row at an unknown location`() {
        assertThat(readQuantities(setOf(unstockedOptionToken), Token.generate())).isEmpty()
    }

    @Test
    fun `omits another brand's option from a location read`() {
        val otherBrandOptionToken = Token.generate<PRODUCT_OPTION>()
        owningBrandCache.setOwningBrandForOption(otherBrandOptionToken, Token.generate())
        val faireLocationToken = seedInventoryLocation(InventoryLocationManagedBy.FAIRE)

        val quantities = readQuantities(setOf(unstockedOptionToken, otherBrandOptionToken), faireLocationToken)

        assertThat(quantities.keys).containsExactly(unstockedOptionToken)
    }

    @Test
    fun `still omits an option with no row when no location is given`() {
        seedInventoryLocation(InventoryLocationManagedBy.BRAND)

        assertThat(readQuantities(setOf(unstockedOptionToken), inventoryLocationToken = null)).isEmpty()
    }

    private fun readQuantities(
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ): Map<Token<PRODUCT_OPTION>, OptionInventoryQuantities> {
        return transactor.callPrimaryReadOnly { session ->
            router.getQuantitiesInSession(
                session = session,
                productOptionTokens = productOptionTokens,
                inventoryLocationToken = inventoryLocationToken,
            )
        }
    }

    private fun seedInventoryLocation(managedBy: InventoryLocationManagedBy): Token<INVENTORY_LOCATION> {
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

    private fun seedAvailable(
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
        onHand: Quantity,
        committed: Quantity,
    ) {
        transactor.callPrimary { session ->
            val locationAvailable = locationAvailableFactory.create(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = stockedOptionToken,
                inventoryLocationToken = inventoryLocationToken,
            )
            locationAvailable.replicatedOnHandUnits = onHand
            locationAvailable.replicatedCommittedUnits = committed
            session.update(locationAvailable)
        }
    }
}

private fun locationReadTestModule(): KAbstractModule {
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
