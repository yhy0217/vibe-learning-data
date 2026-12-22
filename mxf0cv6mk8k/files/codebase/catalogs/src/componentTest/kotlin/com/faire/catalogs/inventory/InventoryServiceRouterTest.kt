package com.faire.catalogs.inventory

import com.faire.api.isIllegalArgumentException
import com.faire.api.isNotFound
import com.faire.catalogs.brand.inventory.FakeBrandReferenceFetcher
import com.faire.catalogs.inventory.api.LocationInventoryQuantities
import com.faire.catalogs.inventory.api.OptionInventoryQuantities
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionLocationAvailableInventoryUnit
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionLocationCommittedInventoryUnit
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionLocationOnHandInventoryUnit
import com.faire.catalogs.inventory.persistence.entities.DbInventoryLocation
import com.faire.catalogs.inventory.persistence.queries.ProductOptionLocationAvailableInventoryUnitQueries
import com.faire.catalogs.inventory.persistence.queries.ProductOptionLocationCommittedInventoryUnitQueries
import com.faire.catalogs.inventory.persistence.queries.ProductOptionLocationOnHandInventoryUnitQueries
import com.faire.catalogs.inventory.service.LocationInventoryDataManipulator
import com.faire.catalogs.inventory.service.ProductAvailableUnitsReset
import com.faire.catalogs.inventory.service.ProductInventoryReset
import com.faire.catalogs.inventory.service.ProductOptionInventoryAdjustment
import com.faire.catalogs.inventory.service.RealCombinedInventoryQuantityReader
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
import com.faire.product.FakeOwningBrandCache
import com.faire.product.ProductCreationSource
import com.faire.products.inventory.InventoryAdjustment.Adjustment
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.products.inventory.InventoryQuantityAdaptersModule
import com.faire.products.inventory.OptionInventoryKey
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

private const val FIRST_ON_HAND = 10L
private const val FIRST_COMMITTED = 4L
private const val SECOND_ON_HAND = 7L
private const val SECOND_COMMITTED = 5L
private const val UPDATED_ON_HAND = 2L
private const val UPDATED_COMMITTED = 3L

@MiskTest(startService = false)
@TagProductArea(ProductArea.INVENTORY)
internal class InventoryServiceRouterTest {
    private val owningBrandCache = FakeOwningBrandCache()

    @MiskTestModule
    private val module = inventoryServiceRouterTestModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var locationOnHandFactory: DbCatalogsProductOptionLocationOnHandInventoryUnit.Factory

    @Inject
    private lateinit var locationCommittedFactory: DbCatalogsProductOptionLocationCommittedInventoryUnit.Factory

    @Inject
    private lateinit var locationAvailableFactory: DbCatalogsProductOptionLocationAvailableInventoryUnit.Factory

    @Inject
    private lateinit var inventoryLocationFactory: DbInventoryLocation.Factory

    private lateinit var router: LocationInventoryDataManipulator
    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var productOptionToken: Token<PRODUCT_OPTION>
    private lateinit var inventoryLocationToken: Token<INVENTORY_LOCATION>

    @BeforeEach
    fun setUp() {
        brandToken = Token.generate()
        productToken = Token.generate()
        productOptionToken = Token.generate()
        inventoryLocationToken = Token.generate()
        owningBrandCache.setOwningBrand(productToken, brandToken)
        owningBrandCache.setOwningBrandForOption(productOptionToken, brandToken)
        router = LocationInventoryDataManipulator(
            owningBrandCache = owningBrandCache,
            brandReferenceFetcher = FakeBrandReferenceFetcher(),
            availableFactory = locationAvailableFactory,
        )
    }

    @Test
    fun `resetUnitsForBrand batches writes across products and creates missing rows`() {
        val locationToken = seedInventoryLocation(InventoryLocationManagedBy.BRAND)
        val secondProductToken: Token<PRODUCT> = Token.generate()
        val secondProductOptionToken: Token<PRODUCT_OPTION> = Token.generate()
        owningBrandCache.setOwningBrand(secondProductToken, brandToken)
        owningBrandCache.setOwningBrandForOption(secondProductOptionToken, brandToken)

        // Neither option has a location row yet, so this exercises the create-missing fallback.
        transactor.callPrimary { session ->
            router.resetUnitsForBrand(
                session = session,
                changeSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE,
                brandToken = brandToken,
                resets = listOf(
                    ProductInventoryReset(
                        productToken = productToken,
                        onHandQuantitiesByProductOptionToken = mapOf(productOptionToken to Quantity(FIRST_ON_HAND)),
                        committedQuantitiesByProductOptionToken = mapOf(productOptionToken to Quantity(FIRST_COMMITTED)),
                    ),
                    ProductInventoryReset(
                        productToken = secondProductToken,
                        onHandQuantitiesByProductOptionToken = mapOf(secondProductOptionToken to Quantity(SECOND_ON_HAND)),
                        committedQuantitiesByProductOptionToken = mapOf(secondProductOptionToken to Quantity(SECOND_COMMITTED)),
                    ),
                ),
            )
        }

        assertLocationOnHand(productOptionToken, locationToken, Quantity(FIRST_ON_HAND))
        assertLocationCommitted(productOptionToken, locationToken, Quantity(FIRST_COMMITTED))
        assertLocationAvailable(productOptionToken, locationToken, Quantity(FIRST_ON_HAND), Quantity(FIRST_COMMITTED))
        assertLocationOnHand(secondProductOptionToken, locationToken, Quantity(SECOND_ON_HAND))
        assertLocationCommitted(secondProductOptionToken, locationToken, Quantity(SECOND_COMMITTED))
        assertLocationAvailable(secondProductOptionToken, locationToken, Quantity(SECOND_ON_HAND), Quantity(SECOND_COMMITTED))

        // Rows now exist, so this exercises the batched update path. Each reset touches only one component,
        // and the untouched component must be preserved in the replicated available row.
        transactor.callPrimary { session ->
            router.resetUnitsForBrand(
                session = session,
                changeSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE,
                brandToken = brandToken,
                resets = listOf(
                    ProductInventoryReset(
                        productToken = productToken,
                        onHandQuantitiesByProductOptionToken = mapOf(productOptionToken to Quantity(UPDATED_ON_HAND)),
                        committedQuantitiesByProductOptionToken = mapOf<Token<PRODUCT_OPTION>, Quantity>(),
                    ),
                    ProductInventoryReset(
                        productToken = secondProductToken,
                        onHandQuantitiesByProductOptionToken = mapOf<Token<PRODUCT_OPTION>, InventoryQuantity>(),
                        committedQuantitiesByProductOptionToken = mapOf(secondProductOptionToken to Quantity(UPDATED_COMMITTED)),
                    ),
                ),
            )
        }

        assertLocationOnHand(productOptionToken, locationToken, Quantity(UPDATED_ON_HAND))
        assertLocationCommitted(productOptionToken, locationToken, Quantity(FIRST_COMMITTED))
        assertLocationAvailable(productOptionToken, locationToken, Quantity(UPDATED_ON_HAND), Quantity(FIRST_COMMITTED))
        assertLocationOnHand(secondProductOptionToken, locationToken, Quantity(SECOND_ON_HAND))
        assertLocationCommitted(secondProductOptionToken, locationToken, Quantity(UPDATED_COMMITTED))
        assertLocationAvailable(secondProductOptionToken, locationToken, Quantity(SECOND_ON_HAND), Quantity(UPDATED_COMMITTED))
    }

    @Test
    fun `adjustCommittedUnits writes location committed`() {
        transactor.callPrimary { session ->
            router.adjustCommittedUnits(
                session = session,
                changeSource = ProductCreationSource.ORDER_MANAGEMENT_SOURCE,
                productToken = productToken,
                adjustments = listOf(
                    ProductOptionInventoryAdjustment(productOptionToken, Adjustment(2)),
                ),
                inventoryLocationToken = inventoryLocationToken,
            )
        }

        assertLocationCommitted(productOptionToken, inventoryLocationToken, Quantity(2))
        assertLocationAvailable(
            productOptionToken = productOptionToken,
            inventoryLocationToken = inventoryLocationToken,
            expectedOnHand = InventoryQuantity.Untracked,
            expectedCommitted = Quantity(2),
        )
    }

    @Test
    fun `resetOnHandUnits writes location on-hand`() {
        transactor.callPrimary { session ->
            router.resetOnHandUnits(
                session = session,
                changeSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE,
                productToken = productToken,
                quantitiesByProductOptionToken = mapOf(productOptionToken to Quantity(42)),
                inventoryLocationToken = inventoryLocationToken,
            )
        }

        assertLocationOnHand(productOptionToken, inventoryLocationToken, Quantity(42))
        assertLocationAvailable(
            productOptionToken = productOptionToken,
            inventoryLocationToken = inventoryLocationToken,
            expectedOnHand = Quantity(42),
            expectedCommitted = Quantity.Zero,
        )
    }

    @Test
    fun `resetOnHandUnits without inventoryLocationToken uses the brand's only location`() {
        val onlyLocationToken = seedInventoryLocation()

        transactor.callPrimary { session ->
            router.resetOnHandUnits(
                session = session,
                changeSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE,
                productToken = productToken,
                quantitiesByProductOptionToken = mapOf(productOptionToken to Quantity(42)),
            )
        }

        assertLocationOnHand(productOptionToken, onlyLocationToken, Quantity(42))
        assertLocationAvailable(
            productOptionToken = productOptionToken,
            inventoryLocationToken = onlyLocationToken,
            expectedOnHand = Quantity(42),
            expectedCommitted = Quantity.Zero,
        )
    }

    @Test
    fun `resetOnHandUnits without inventoryLocationToken fails when the brand has no locations`() {
        assertThatThrownBy {
            transactor.callPrimary { session ->
                router.resetOnHandUnits(
                    session = session,
                    changeSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE,
                    productToken = productToken,
                    quantitiesByProductOptionToken = mapOf(productOptionToken to Quantity(42)),
                )
            }
        }
            .isIllegalArgumentException("Expected a BRAND-managed inventory location for $brandToken")
    }

    @Test
    fun `resetOnHandUnits without inventoryLocationToken writes the BRAND-managed location`() {
        val brandLocationToken = seedInventoryLocation()
        val faireLocationToken = seedFaireLocationOnHand(Quantity(7))

        transactor.callPrimary { session ->
            router.resetOnHandUnits(
                session = session,
                changeSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE,
                productToken = productToken,
                quantitiesByProductOptionToken = mapOf(productOptionToken to Quantity(42)),
            )
        }

        assertLocationOnHand(productOptionToken, brandLocationToken, Quantity(42))
        assertLocationAvailable(
            productOptionToken = productOptionToken,
            inventoryLocationToken = faireLocationToken,
            expectedOnHand = Quantity(7),
            expectedCommitted = Quantity.Zero,
        )
    }

    @Test
    fun `resetOnHandUnits without inventoryLocationToken fails when the brand has only a FAIRE-managed location`() {
        seedInventoryLocation(InventoryLocationManagedBy.FAIRE)

        assertThatThrownBy {
            transactor.callPrimary { session ->
                router.resetOnHandUnits(
                    session = session,
                    changeSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE,
                    productToken = productToken,
                    quantitiesByProductOptionToken = mapOf(productOptionToken to Quantity(42)),
                )
            }
        }
            .isIllegalArgumentException("Expected a BRAND-managed inventory location for $brandToken")
    }

    @Test
    fun `getQuantitiesInSession returns location quantities`() {
        seedLocationQuantities()

        val quantities = readQuantities(setOf(productOptionToken))

        assertQuantities(quantities.getValue(productOptionToken), onHand = Quantity(4), committed = Quantity(1))
    }

    @Test
    fun `combined reader returns the rolled-up quantities`() {
        seedLocationQuantities()
        val combinedReader = RealCombinedInventoryQuantityReader()

        val quantities = transactor.callPrimaryReadOnly { session ->
            combinedReader.getCombinedQuantitiesInSession(session, setOf(productOptionToken))
        }

        assertQuantities(quantities.getValue(productOptionToken), onHand = Quantity(4), committed = Quantity(1))
    }

    @Test
    fun `combined reader returns the rolled-up available inventory when location quantities differ`() {
        seedLocationQuantities()
        val combinedReader = RealCombinedInventoryQuantityReader()

        val inventoryInfo = transactor.callPrimaryReadOnly { session ->
            combinedReader.getCombinedAvailableInventoryInfoInSession(session, setOf(productOptionToken))
        }

        assertThat(inventoryInfo.getValue(productOptionToken).availableQuantity).isEqualTo(Quantity(3))
    }

    @Test
    fun `combined reader omits an option with no available inventory row`() {
        seedLocationQuantities()
        val optionWithoutInventoryToken = Token.generate<PRODUCT_OPTION>()

        val inventoryInfo = transactor.callPrimaryReadOnly { session ->
            RealCombinedInventoryQuantityReader().getCombinedAvailableInventoryInfoInSession(
                session,
                setOf(productOptionToken, optionWithoutInventoryToken),
            )
        }

        assertThat(inventoryInfo.keys).containsExactly(productOptionToken)
    }

    @Test
    fun `getQuantitiesInSession omits an option with no inventory row`() {
        seedLocationQuantities()
        val optionWithoutInventoryToken = Token.generate<PRODUCT_OPTION>()
        owningBrandCache.setOwningBrandForOption(optionWithoutInventoryToken, brandToken)

        val quantities = readQuantities(setOf(productOptionToken, optionWithoutInventoryToken))

        assertThat(quantities.keys).containsExactly(productOptionToken)
    }

    @Test
    fun `getQuantitiesInSession throws for an option with no owning brand`() {
        val unknownOptionToken = Token.generate<PRODUCT_OPTION>()

        assertThatThrownBy {
            readQuantities(setOf(productOptionToken, unknownOptionToken))
        }.isNotFound()
    }

    @Test
    fun `getQuantitiesInSession reads the given location`() {
        val locationToken = seedLocationQuantities()
        seedInventoryLocation()

        val quantities = transactor.callPrimaryReadOnly { session ->
            router.getQuantitiesInSession(
                session = session,
                productOptionTokens = setOf(productOptionToken),
                inventoryLocationToken = locationToken,
            )
        }

        assertQuantities(quantities.getValue(productOptionToken), onHand = Quantity(4), committed = Quantity(1))
    }

    @Test
    fun `getQuantitiesInSession throws when the brand has no location`() {
        assertThatThrownBy {
            readQuantities(setOf(productOptionToken))
        }.isIllegalArgumentException("Expected a BRAND-managed inventory location for $brandToken")
    }

    @Test
    fun `getQuantitiesInSession without inventoryLocationToken reads the BRAND-managed location`() {
        seedLocationQuantities()
        seedFaireLocationOnHand(Quantity(7))

        val quantities = readQuantities(setOf(productOptionToken))

        assertQuantities(quantities.getValue(productOptionToken), onHand = Quantity(4), committed = Quantity(1))
    }

    @Test
    fun `getQuantitiesByLocationInSession returns each location's quantities`() {
        val brandLocationToken = seedLocationQuantities()
        val faireLocationToken = seedFaireLocationOnHand(Quantity(7))

        val entriesByLocation = readQuantitiesByLocation().associateBy { it.inventoryLocationToken }

        assertThat(entriesByLocation.keys).containsExactlyInAnyOrder(brandLocationToken, faireLocationToken)
        with(entriesByLocation.getValue(brandLocationToken)) {
            assertThat(managedBy).isEqualTo(InventoryLocationManagedBy.BRAND)
            assertQuantities(quantitiesByOption.getValue(productOptionToken), onHand = Quantity(4), committed = Quantity(1))
        }
        with(entriesByLocation.getValue(faireLocationToken)) {
            assertThat(managedBy).isEqualTo(InventoryLocationManagedBy.FAIRE)
            assertQuantities(quantitiesByOption.getValue(productOptionToken), onHand = Quantity(7), committed = Quantity(0))
        }
    }

    @Test
    fun `getQuantitiesByLocationInSession reads an option with no FAIRE row as zero`() {
        seedLocationQuantities()
        val faireLocationToken = seedInventoryLocation(InventoryLocationManagedBy.FAIRE)

        val faireQuantities = readQuantitiesByLocation().single { it.inventoryLocationToken == faireLocationToken }

        assertQuantities(faireQuantities.quantitiesByOption.getValue(productOptionToken), Quantity(0), Quantity(0))
    }

    @Test
    fun `getQuantitiesByLocationInSession throws when the brand has no location`() {
        assertThatThrownBy {
            readQuantitiesByLocation()
        }.isIllegalArgumentException("Expected an inventory location for $brandToken")
    }

    @Test
    fun `getQuantitiesByLocationInSession drops another brand's option`() {
        val otherBrandToken = Token.generate<BRAND>()
        val otherProductToken = Token.generate<PRODUCT>()
        val otherOptionToken = Token.generate<PRODUCT_OPTION>()
        owningBrandCache.setOwningBrand(otherProductToken, otherBrandToken)
        owningBrandCache.setOwningBrandForOption(otherOptionToken, otherBrandToken)
        seedLocationQuantities()
        seedOptionQuantities(
            brandToken = otherBrandToken,
            productToken = otherProductToken,
            productOptionToken = otherOptionToken,
            onHand = Quantity(8),
            committed = Quantity(2),
        )

        val quantitiesByOption = readQuantitiesByLocation(setOf(productOptionToken, otherOptionToken))
            .single()
            .quantitiesByOption

        assertThat(quantitiesByOption.keys).containsExactly(productOptionToken)
    }

    @Test
    fun `getQuantitiesInSession across brands returns each brand's quantities`() {
        val otherBrandToken = Token.generate<BRAND>()
        val otherProductToken = Token.generate<PRODUCT>()
        val otherOptionToken = Token.generate<PRODUCT_OPTION>()
        owningBrandCache.setOwningBrand(otherProductToken, otherBrandToken)
        owningBrandCache.setOwningBrandForOption(productOptionToken, brandToken)
        owningBrandCache.setOwningBrandForOption(otherOptionToken, otherBrandToken)
        seedLocationQuantities()
        seedOptionQuantities(
            brandToken = otherBrandToken,
            productToken = otherProductToken,
            productOptionToken = otherOptionToken,
            onHand = Quantity(8),
            committed = Quantity(2),
        )

        val quantities = transactor.callPrimaryReadOnly { session ->
            router.getQuantitiesForKeysInSession(
                session = session,
                keys = setOf(
                    OptionInventoryKey(productToken, productOptionToken),
                    OptionInventoryKey(otherProductToken, otherOptionToken),
                ),
            )
        }

        assertQuantities(
            quantities.getValue(OptionInventoryKey(productToken, productOptionToken)),
            onHand = Quantity(4),
            committed = Quantity(1),
        )
        assertQuantities(
            quantities.getValue(OptionInventoryKey(otherProductToken, otherOptionToken)),
            onHand = Quantity(8),
            committed = Quantity(2),
        )
    }

    @Test
    fun `getQuantitiesInSession returns an empty map for no tokens`() {
        val quantities = readQuantities(setOf())

        assertThat(quantities).isEmpty()
    }
    @Test
    fun `adjustOnHandUnits writes to location only`() {
        val testProductToken = Token.generate<PRODUCT>()
        val testProductOptionToken = Token.generate<PRODUCT_OPTION>()
        val testInventoryLocationToken = Token.generate<INVENTORY_LOCATION>()
        owningBrandCache.setOwningBrand(testProductToken, brandToken)

        transactor.callPrimary { session ->
            locationOnHandFactory.create(
                session = session,
                brandToken = brandToken,
                productToken = testProductToken,
                productOptionToken = testProductOptionToken,
                inventoryLocationToken = testInventoryLocationToken,
                onHandUnits = Quantity(99),
            )
        }

        transactor.callPrimary { session ->
            router.adjustOnHandUnits(
                session = session,
                changeSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE,
                productToken = testProductToken,
                adjustments = listOf(
                    ProductOptionInventoryAdjustment(testProductOptionToken, Adjustment(5)),
                ),
                inventoryLocationToken = testInventoryLocationToken,
            )
        }

        assertLocationOnHand(
            productOptionToken = testProductOptionToken,
            inventoryLocationToken = testInventoryLocationToken,
            expected = Quantity(104),
        )
        assertLocationAvailable(
            productOptionToken = testProductOptionToken,
            inventoryLocationToken = testInventoryLocationToken,
            expectedOnHand = Quantity(104),
            expectedCommitted = Quantity.Zero,
        )
    }

    private fun readQuantities(
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, OptionInventoryQuantities> {
        return transactor.callPrimaryReadOnly { session ->
            router.getQuantitiesInSession(
                session = session,
                productOptionTokens = productOptionTokens,
            )
        }
    }

    private fun assertQuantities(
        actual: OptionInventoryQuantities,
        onHand: InventoryQuantity,
        committed: Quantity,
    ) {
        when (onHand) {
            is InventoryQuantity.Untracked -> assertThat(actual.onHand).isEqualTo(InventoryQuantity.Untracked)
            is Quantity -> assertThat(actual.onHand).isQuantity(onHand.quantity)
        }
        assertThat(actual.committed).isQuantity(committed.quantity)
        val expectedAvailable = when (onHand) {
            is InventoryQuantity.Untracked -> InventoryQuantity.Untracked
            is Quantity -> onHand - committed
        }
        when (expectedAvailable) {
            is InventoryQuantity.Untracked -> assertThat(actual.available).isEqualTo(InventoryQuantity.Untracked)
            is Quantity -> assertThat(actual.available).isQuantity(expectedAvailable.quantity)
        }
    }

    private fun seedLocationQuantities(): Token<INVENTORY_LOCATION> {
        return seedOptionQuantities(
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = productOptionToken,
            onHand = Quantity(4),
            committed = Quantity(1),
        )
    }

    private fun seedOptionQuantities(
        brandToken: Token<BRAND>,
        productToken: Token<PRODUCT>,
        productOptionToken: Token<PRODUCT_OPTION>,
        onHand: Quantity,
        committed: Quantity,
    ): Token<INVENTORY_LOCATION> {
        val locationToken = seedInventoryLocation(brandToken = brandToken)
        transactor.callPrimary { session ->
            locationAvailableFactory.create(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                inventoryLocationToken = locationToken,
                onHandUnits = onHand,
                committedUnits = committed,
            )
        }
        return locationToken
    }

    private fun seedInventoryLocation(
        managedBy: InventoryLocationManagedBy = InventoryLocationManagedBy.BRAND,
        brandToken: Token<BRAND> = this.brandToken,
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

    private fun seedFaireLocationOnHand(onHand: Quantity): Token<INVENTORY_LOCATION> {
        val locationToken = seedInventoryLocation(InventoryLocationManagedBy.FAIRE)
        transactor.callPrimary { session ->
            val locationAvailable = locationAvailableFactory.create(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                inventoryLocationToken = locationToken,
            )
            locationAvailable.replicatedOnHandUnits = onHand
            locationAvailable.replicatedCommittedUnits = Quantity(0)
            session.update(locationAvailable)
        }
        return locationToken
    }

    private fun readQuantitiesByLocation(
        productOptionTokens: Set<Token<PRODUCT_OPTION>> = setOf(productOptionToken),
    ): List<LocationInventoryQuantities> {
        return transactor.callPrimaryReadOnly { session ->
            router.getQuantitiesByLocationInSession(
                session = session,
                brandToken = brandToken,
                productOptionTokens = productOptionTokens,
            )
        }
    }

    private fun assertLocationOnHand(
        productOptionToken: Token<PRODUCT_OPTION>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
        expected: Quantity,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val locationOnHand = ProductOptionLocationOnHandInventoryUnitQueries
                .singleOrNullByProductOptionTokenAndInventoryLocationToken(
                    session = session,
                    productOptionToken = productOptionToken,
                    inventoryLocationToken = inventoryLocationToken,
                )!!
            assertThat(locationOnHand.onHandUnits).isQuantity(expected.quantity)
        }
    }

    private fun assertLocationCommitted(
        productOptionToken: Token<PRODUCT_OPTION>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
        expected: Quantity,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val locationCommitted = ProductOptionLocationCommittedInventoryUnitQueries
                .singleOrNullByProductOptionTokenAndInventoryLocationToken(
                    session = session,
                    productOptionToken = productOptionToken,
                    inventoryLocationToken = inventoryLocationToken,
                )!!
            assertThat(locationCommitted.committedUnits).isQuantity(expected.quantity)
        }
    }

    private fun assertLocationAvailable(
        productOptionToken: Token<PRODUCT_OPTION>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
        expectedOnHand: InventoryQuantity,
        expectedCommitted: Quantity,
    ) {
        transactor.callPrimaryReadOnly { session ->
            val locationAvailable = ProductOptionLocationAvailableInventoryUnitQueries
                .singleOrNullByProductOptionTokenAndInventoryLocationToken(
                    session = session,
                    productOptionToken = productOptionToken,
                    inventoryLocationToken = inventoryLocationToken,
                )!!
            with(locationAvailable) {
                when (expectedOnHand) {
                    is InventoryQuantity.Untracked -> assertThat(replicatedOnHandUnits)
                        .isEqualTo(InventoryQuantity.Untracked)
                    is Quantity -> assertThat(replicatedOnHandUnits).isQuantity(expectedOnHand.quantity)
                }
                assertThat(replicatedCommittedUnits).isQuantity(expectedCommitted.quantity)
            }
        }
    }

    @Test
    fun `resetAvailableUnits adds only the BRAND location's committed units`() {
        val brandLocationToken = seedInventoryLocation()
        val faireLocationToken = seedInventoryLocation(InventoryLocationManagedBy.FAIRE)
        transactor.callPrimary { session ->
            router.resetOnHandUnits(
                session = session,
                productToken = productToken,
                quantitiesByProductOptionToken = mapOf(productOptionToken to Quantity(5)),
                changeSource = ProductCreationSource.FULFILLED_BY_FAIRE_SOURCE,
                inventoryLocationToken = faireLocationToken,
            )
            router.adjustCommittedUnits(
                session = session,
                productToken = productToken,
                adjustments = listOf(ProductOptionInventoryAdjustment(productOptionToken, Adjustment(3))),
                changeSource = ProductCreationSource.ORDER_MANAGEMENT_SOURCE,
                inventoryLocationToken = faireLocationToken,
            )
            router.adjustCommittedUnits(
                session = session,
                productToken = productToken,
                adjustments = listOf(ProductOptionInventoryAdjustment(productOptionToken, Adjustment(2))),
                changeSource = ProductCreationSource.ORDER_MANAGEMENT_SOURCE,
                inventoryLocationToken = brandLocationToken,
            )
        }

        transactor.callPrimary { session ->
            router.resetAvailableUnits(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                availableQuantity = Quantity(10),
                changeSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE,
            )
        }

        assertLocationAvailable(
            productOptionToken = productOptionToken,
            inventoryLocationToken = brandLocationToken,
            expectedOnHand = Quantity(12),
            expectedCommitted = Quantity(2),
        )
        assertLocationAvailable(
            productOptionToken = productOptionToken,
            inventoryLocationToken = faireLocationToken,
            expectedOnHand = Quantity(5),
            expectedCommitted = Quantity(3),
        )
    }

    @Test
    fun `resetAvailableUnitsForBrand batches writes across products at the BRAND location`() {
        val brandLocationToken = seedInventoryLocation()
        val faireLocationToken = seedInventoryLocation(InventoryLocationManagedBy.FAIRE)
        val secondProductToken: Token<PRODUCT> = Token.generate()
        val secondProductOptionToken: Token<PRODUCT_OPTION> = Token.generate()
        val untrackedProductOptionToken: Token<PRODUCT_OPTION> = Token.generate()
        owningBrandCache.setOwningBrand(secondProductToken, brandToken)
        owningBrandCache.setOwningBrandForOption(secondProductOptionToken, brandToken)
        owningBrandCache.setOwningBrandForOption(untrackedProductOptionToken, brandToken)
        transactor.callPrimary { session ->
            router.resetOnHandUnits(
                session = session,
                productToken = productToken,
                quantitiesByProductOptionToken = mapOf(productOptionToken to Quantity(5)),
                changeSource = ProductCreationSource.FULFILLED_BY_FAIRE_SOURCE,
                inventoryLocationToken = faireLocationToken,
            )
            router.adjustCommittedUnits(
                session = session,
                productToken = productToken,
                adjustments = listOf(ProductOptionInventoryAdjustment(productOptionToken, Adjustment(2))),
                changeSource = ProductCreationSource.ORDER_MANAGEMENT_SOURCE,
                inventoryLocationToken = brandLocationToken,
            )
        }

        transactor.callPrimary { session ->
            router.resetAvailableUnitsForBrand(
                session = session,
                brandToken = brandToken,
                resets = listOf(
                    ProductAvailableUnitsReset(
                        productToken = productToken,
                        availableQuantitiesByProductOptionToken = mapOf(productOptionToken to Quantity(10)),
                    ),
                    ProductAvailableUnitsReset(
                        productToken = secondProductToken,
                        availableQuantitiesByProductOptionToken = mapOf(
                            secondProductOptionToken to Quantity(4),
                            untrackedProductOptionToken to InventoryQuantity.Untracked,
                        ),
                    ),
                ),
                changeSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE,
            )
        }

        assertLocationAvailable(productOptionToken, brandLocationToken, Quantity(12), Quantity(2))
        assertLocationAvailable(productOptionToken, faireLocationToken, Quantity(5), Quantity.Zero)
        assertLocationAvailable(secondProductOptionToken, brandLocationToken, Quantity(4), Quantity.Zero)
        assertLocationAvailable(
            productOptionToken = untrackedProductOptionToken,
            inventoryLocationToken = brandLocationToken,
            expectedOnHand = InventoryQuantity.Untracked,
            expectedCommitted = Quantity.Zero,
        )
    }

    @Test
    fun `resetAvailableUnits writes to location only`() {
        val testProductToken = Token.generate<PRODUCT>()
        val testProductOptionToken = Token.generate<PRODUCT_OPTION>()
        val testInventoryLocationToken = Token.generate<INVENTORY_LOCATION>()
        owningBrandCache.setOwningBrand(testProductToken, brandToken)

        transactor.callPrimary { session ->
            locationOnHandFactory.create(
                session = session,
                brandToken = brandToken,
                productToken = testProductToken,
                productOptionToken = testProductOptionToken,
                inventoryLocationToken = testInventoryLocationToken,
            ).onHandUnits = Quantity(99)

            locationCommittedFactory.create(
                session = session,
                brandToken = brandToken,
                productToken = testProductToken,
                productOptionToken = testProductOptionToken,
                inventoryLocationToken = testInventoryLocationToken,
            )

            locationAvailableFactory.create(
                session = session,
                brandToken = brandToken,
                productToken = testProductToken,
                productOptionToken = testProductOptionToken,
                inventoryLocationToken = testInventoryLocationToken,
            )
        }

        transactor.callPrimary { session ->
            router.resetAvailableUnits(
                session = session,
                changeSource = ProductCreationSource.SHOP_INTEGRATION_SOURCE,
                brandToken = brandToken,
                productToken = testProductToken,
                productOptionToken = testProductOptionToken,
                availableQuantity = Quantity(10),
                inventoryLocationToken = testInventoryLocationToken,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val locationOnHand = ProductOptionLocationOnHandInventoryUnitQueries
                .singleOrNullByProductOptionTokenAndInventoryLocationToken(
                    session = session,
                    productOptionToken = testProductOptionToken,
                    inventoryLocationToken = testInventoryLocationToken,
                )!!
            assertThat(locationOnHand.onHandUnits).isQuantity(10)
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
            install(InventoryUnitEntitiesTestModule)
            bindSet<DisplayableEntityFinder<DbDisplayableEntity<DbImageEntity>, DbImageEntity>>()
        }
    }
}
