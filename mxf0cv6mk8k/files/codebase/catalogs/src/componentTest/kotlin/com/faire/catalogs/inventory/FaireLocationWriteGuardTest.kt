package com.faire.catalogs.inventory

import com.faire.api.isForbidden
import com.faire.catalogs.brand.inventory.FakeBrandReferenceFetcher
import com.faire.catalogs.inventory.metrics.FaireLocationWriteBlockedMetric
import com.faire.catalogs.inventory.metrics.FaireLocationWriteBlockedMetric.Labels
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionLocationAvailableInventoryUnit
import com.faire.catalogs.inventory.persistence.entities.DbInventoryLocation
import com.faire.catalogs.inventory.persistence.queries.ProductOptionLocationAvailableInventoryUnitQueries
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
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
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
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.products.inventory.InventoryQuantityAdaptersModule
import com.faire.products.inventory.isQuantity
import com.faire.proto.data.Product
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.WebConfig
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private const val CATALOGS_APP_NAME = "catalogs"

private const val RESET_ON_HAND = 20L
private const val RESET_COMMITTED = 3L
private const val ADJUST_ON_HAND = 5L
private const val ADJUST_COMMITTED = 2L

@MiskTest(startService = false)
@TagProductArea(ProductArea.INVENTORY)
@ExtendWith(TestMetricsExtension::class)
internal class FaireLocationWriteGuardTest {
    private val owningBrandCache = FakeOwningBrandCache()

    @MiskTestModule
    private val module = faireLocationWriteGuardTestModule()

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
        router = LocationInventoryDataManipulator(
            owningBrandCache = owningBrandCache,
            brandReferenceFetcher = FakeBrandReferenceFetcher(),
            availableFactory = locationAvailableFactory,
        )
    }

    @Test
    fun `FULFILLED_BY_FAIRE source can write on-hand and committed at a FAIRE location`() {
        writeAllKinds(faireLocationToken, ProductCreationSource.FULFILLED_BY_FAIRE_SOURCE)

        assertQuantitiesAt(faireLocationToken)
    }

    @Test
    fun `ORDER_MANAGEMENT source can write on-hand and committed at a FAIRE location`() {
        writeAllKinds(faireLocationToken, ProductCreationSource.ORDER_MANAGEMENT_SOURCE)

        assertQuantitiesAt(faireLocationToken)
    }

    @Test
    fun `brand source can write on-hand and committed at an explicit BRAND location`() {
        writeAllKinds(brandLocationToken, ProductCreationSource.SHOP_INTEGRATION_SOURCE)

        assertQuantitiesAt(brandLocationToken)
    }

    @Test
    fun `brand source can write without a location token`() {
        writeAllKinds(null, ProductCreationSource.SHOP_INTEGRATION_SOURCE)

        assertQuantitiesAt(brandLocationToken)
    }

    @Test
    fun `brand source can write at an explicit token with no inventory location`() {
        val unknownLocationToken = Token.generate<INVENTORY_LOCATION>()

        writeAllKinds(unknownLocationToken, ProductCreationSource.SHOP_INTEGRATION_SOURCE)

        assertQuantitiesAt(unknownLocationToken)
    }

    @Test
    fun `brand source is rejected by every write method at a FAIRE location`() {
        val brandSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE
        val writes = listOf<(WriteSession) -> Unit>(
            { session -> resetOnHandInSession(session, brandSource) },
            { session -> resetAvailable(session, brandSource) },
            { session -> adjustOnHand(session, faireLocationToken, brandSource) },
            { session -> adjustCommitted(session, faireLocationToken, brandSource) },
            { session -> resetOnHand(session, faireLocationToken, brandSource) },
            { session -> resetCommitted(session, faireLocationToken, brandSource) },
            { session -> resetUnitsForBrand(session, brandSource) },
        )

        for (write in writes) {
            assertThatThrownBy {
                transactor.callPrimary { session -> write(session) }
            }.isForbidden()
        }
    }

    @Test
    fun `brand source rejection names the location and records the change source`() {
        assertThatThrownBy {
            transactor.callPrimary { session ->
                resetOnHand(session, faireLocationToken, ProductCreationSource.SHOP_INTEGRATION_SOURCE)
            }
        }.isForbidden(
            "Inventory location ${faireLocationToken.id} is managed by Faire and cannot be written " +
                "with change source ${Product.CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY}",
        )

        assertThatMetric(FaireLocationWriteBlockedMetric)
            .withLabels(Labels.CREATED_WITH withValue Product.CreatedWith.BRAND_PORTAL_IMPORT_FROM_SHOPIFY)
            .hasCountOf(1)
    }

    @Test
    fun `missing source is rejected at a FAIRE location`() {
        assertThatThrownBy {
            transactor.callPrimary { session -> resetOnHand(session, faireLocationToken, changeSource = null) }
        }.isForbidden()

        assertThatMetric(FaireLocationWriteBlockedMetric)
            .withLabels(Labels.CREATED_WITH withValue null)
            .hasCountOf(1)
    }

    private fun writeAllKinds(
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
        changeSource: ProductCreationSource,
    ) {
        transactor.callPrimary { session ->
            resetOnHand(session, inventoryLocationToken, changeSource)
            resetCommitted(session, inventoryLocationToken, changeSource)
            adjustOnHand(session, inventoryLocationToken, changeSource)
            adjustCommitted(session, inventoryLocationToken, changeSource)
        }
    }

    private fun assertQuantitiesAt(inventoryLocationToken: Token<INVENTORY_LOCATION>) {
        transactor.callPrimaryReadOnly { session ->
            val available = ProductOptionLocationAvailableInventoryUnitQueries
                .findByProductOptionTokensAndInventoryLocationToken(
                    session = session,
                    productOptionTokens = listOf(productOptionToken),
                    inventoryLocationToken = inventoryLocationToken,
                )
                .single()
            assertThat(available.replicatedOnHandUnits).isQuantity(RESET_ON_HAND + ADJUST_ON_HAND)
            assertThat(available.replicatedCommittedUnits).isQuantity(RESET_COMMITTED + ADJUST_COMMITTED)
        }
    }

    private fun resetOnHandInSession(session: WriteSession, changeSource: ProductCreationSource?) {
        router.resetOnHandUnitsInSession(
            session = session,
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            onHandQuantity = Quantity(RESET_ON_HAND),
            changeSource = changeSource,
            inventoryLocationToken = faireLocationToken,
        )
    }

    private fun resetAvailable(session: WriteSession, changeSource: ProductCreationSource?) {
        router.resetAvailableUnits(
            session = session,
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            availableQuantity = Quantity(RESET_ON_HAND),
            changeSource = changeSource,
            inventoryLocationToken = faireLocationToken,
        )
    }

    private fun resetUnitsForBrand(session: WriteSession, changeSource: ProductCreationSource?) {
        router.resetUnitsForBrand(
            session = session,
            brandToken = brandToken,
            resets = listOf(
                ProductInventoryReset(
                    productToken = productToken,
                    onHandQuantitiesByProductOptionToken = mapOf(productOptionToken to Quantity(RESET_ON_HAND)),
                    committedQuantitiesByProductOptionToken = mapOf(productOptionToken to Quantity(RESET_COMMITTED)),
                ),
            ),
            changeSource = changeSource,
            inventoryLocationToken = faireLocationToken,
        )
    }

    private fun resetOnHand(
        session: WriteSession,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
        changeSource: ProductCreationSource?,
    ) {
        router.resetOnHandUnits(
            session = session,
            productToken = productToken,
            quantitiesByProductOptionToken = mapOf(productOptionToken to Quantity(RESET_ON_HAND)),
            changeSource = changeSource,
            inventoryLocationToken = inventoryLocationToken,
        )
    }

    private fun resetCommitted(
        session: WriteSession,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
        changeSource: ProductCreationSource?,
    ) {
        router.resetCommittedUnits(
            session = session,
            productToken = productToken,
            quantitiesByProductOptionToken = mapOf(productOptionToken to Quantity(RESET_COMMITTED)),
            changeSource = changeSource,
            inventoryLocationToken = inventoryLocationToken,
        )
    }

    private fun adjustOnHand(
        session: WriteSession,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
        changeSource: ProductCreationSource?,
    ) {
        router.adjustOnHandUnits(
            session = session,
            productToken = productToken,
            adjustments = listOf(ProductOptionInventoryAdjustment(productOptionToken, Adjustment(ADJUST_ON_HAND))),
            changeSource = changeSource,
            inventoryLocationToken = inventoryLocationToken,
        )
    }

    private fun adjustCommitted(
        session: WriteSession,
        inventoryLocationToken: Token<INVENTORY_LOCATION>?,
        changeSource: ProductCreationSource?,
    ) {
        router.adjustCommittedUnits(
            session = session,
            productToken = productToken,
            adjustments = listOf(ProductOptionInventoryAdjustment(productOptionToken, Adjustment(ADJUST_COMMITTED))),
            changeSource = changeSource,
            inventoryLocationToken = inventoryLocationToken,
        )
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
}

private fun faireLocationWriteGuardTestModule(): KAbstractModule {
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
