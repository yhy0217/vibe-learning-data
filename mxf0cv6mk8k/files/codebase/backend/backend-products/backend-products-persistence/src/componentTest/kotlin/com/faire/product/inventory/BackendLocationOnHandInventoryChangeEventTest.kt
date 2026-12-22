package com.faire.product.inventory

import com.faire.catalogs.products.inventory.LocationAvailableInventoryChangeEvent
import com.faire.catalogs.products.inventory.LocationCommittedInventoryChangeEvent
import com.faire.catalogs.products.inventory.LocationOnHandInventoryChangeEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.InventoryQuantity.Quantity
import com.faire.products.inventory.InventoryQuantityAdaptersModule
import com.faire.products.inventory.isQuantity
import com.faire.products.inventory.isUntracked
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.misk.buildMiskTestModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.joda.time.DateTime
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INVENTORY)
@MiskTest(startService = true)
internal class BackendLocationOnHandInventoryChangeEventTest {
    @MiskTestModule
    private val module = BackendComponentTestRule.Builder()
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
        .buildMiskTestModule(BackendLocationOnHandInventoryChangeEventTest::class)

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var eventBus: TestEventBus

    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var optionToken: Token<PRODUCT_OPTION>
    private lateinit var locationToken: Token<INVENTORY_LOCATION>
    private lateinit var otherLocationToken: Token<INVENTORY_LOCATION>

    @BeforeEach
    fun setUp() {
        brandToken = Token.generate()
        productToken = Token.generate()
        optionToken = Token.generate()
        locationToken = Token.generate()
        otherLocationToken = Token.generate()
    }

    @Test
    fun `location on-hand inventory change events are consumed`() {
        transactor.callReplicaReadOnly { session ->
            assertThat(findOnHand(session)).isNull()
        }

        eventBus.simulatePublish(onHandEvent(version = 0, onHandQuantity = InventoryQuantity.Untracked))

        transactor.callReplicaReadOnly { session ->
            assertThat(findOnHand(session)!!.onHandUnits).isUntracked()
        }

        eventBus.simulatePublish(
            onHandEvent(version = 1, onHandQuantity = InventoryQuantity.Quantity(40)),
        )

        transactor.callReplicaReadOnly { session ->
            val onHand = findOnHand(session)!!
            with(onHand) {
                assertThat(brandToken).isEqualTo(this@BackendLocationOnHandInventoryChangeEventTest.brandToken)
                assertThat(productToken).isEqualTo(this@BackendLocationOnHandInventoryChangeEventTest.productToken)
                assertThat(productOptionToken).isEqualTo(optionToken)
                assertThat(inventoryLocationToken).isEqualTo(locationToken)
                assertThat(onHandUnits).isQuantity(40)
                assertThat(sourceVersion).isEqualTo(1L)
            }
        }
    }

    @Test
    fun `two locations for the same option stay as separate rows`() {
        eventBus.simulatePublish(
            onHandEvent(version = 0, onHandQuantity = InventoryQuantity.Quantity(10)),
        )
        eventBus.simulatePublish(
            onHandEvent(
                inventoryLocationToken = otherLocationToken,
                version = 0,
                onHandQuantity = InventoryQuantity.Quantity(20),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            assertThat(findOnHand(session, locationToken)!!.onHandUnits).isQuantity(10)
            assertThat(findOnHand(session, otherLocationToken)!!.onHandUnits).isQuantity(20)
        }
    }

    @Test
    fun `available units are denormalized from on-hand and committed replicas`() {
        eventBus.simulatePublish(
            onHandEvent(version = 0, onHandQuantity = InventoryQuantity.Quantity(40)),
        )

        transactor.callReplicaReadOnly { session ->
            with(findAvailable(session)!!) {
                assertThat(replicatedOnHandUnits).isQuantity(40)
                assertThat(replicatedCommittedUnits).isQuantity(0)
                assertThat(availableUnits).isQuantity(40)
            }
        }

        eventBus.simulatePublish(
            LocationCommittedInventoryChangeEvent(
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = optionToken,
                inventoryLocationToken = locationToken,
                version = 0,
                committedQuantity = Quantity(10),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            with(findAvailable(session)!!) {
                assertThat(replicatedOnHandUnits).isQuantity(40)
                assertThat(replicatedCommittedUnits).isQuantity(10)
                assertThat(availableUnits).isQuantity(30)
            }
        }
    }

    @Test
    fun `location available events do not write replica rows`() {
        eventBus.simulatePublish(
            LocationAvailableInventoryChangeEvent(
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = optionToken,
                inventoryLocationToken = locationToken,
                version = 0,
                availableQuantity = InventoryQuantity.Quantity(40),
                updatedAt = DateTime.parse("2020-01-01T00:00:00.000Z"),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            assertThat(findOnHand(session)).isNull()
            assertThat(findAvailable(session)).isNull()
            assertThat(findCommitted(session)).isNull()
        }
    }

    @Test
    fun `first location replica creates the combined option inventory`() {
        transactor.callReplicaReadOnly { session ->
            assertThat(ProductOptionInventoryUnitQueries.findByTokenOrNull(session, optionToken)).isNull()
        }

        eventBus.simulatePublish(
            onHandEvent(version = 0, onHandQuantity = InventoryQuantity.Quantity(40)),
        )

        transactor.callReplicaReadOnly { session ->
            with(ProductOptionInventoryUnitQueries.findByToken(session, optionToken)) {
                assertThat(brandToken).isEqualTo(this@BackendLocationOnHandInventoryChangeEventTest.brandToken)
                assertThat(productToken).isEqualTo(this@BackendLocationOnHandInventoryChangeEventTest.productToken)
                assertThat(replicatedOnHandUnits).isQuantity(40)
                assertThat(replicatedCommittedUnits).isQuantity(0)
                assertThat(availableUnits).isQuantity(40)
            }
        }
    }

    @Test
    fun `combined option inventory sums tracked locations`() {
        eventBus.simulatePublish(onHandEvent(version = 0, onHandQuantity = InventoryQuantity.Quantity(10)))
        eventBus.simulatePublish(
            onHandEvent(
                inventoryLocationToken = otherLocationToken,
                version = 0,
                onHandQuantity = InventoryQuantity.Quantity(20),
            ),
        )
        eventBus.simulatePublish(committedEvent(version = 0, committedQuantity = Quantity(3)))
        eventBus.simulatePublish(
            committedEvent(
                inventoryLocationToken = otherLocationToken,
                version = 0,
                committedQuantity = Quantity(4),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            with(ProductOptionInventoryUnitQueries.findByToken(session, optionToken)) {
                assertThat(replicatedOnHandUnits).isQuantity(30)
                assertThat(replicatedCommittedUnits).isQuantity(7)
                assertThat(availableUnits).isQuantity(23)
            }
        }
    }

    @Test
    fun `combined option inventory is untracked when any location is untracked`() {
        eventBus.simulatePublish(onHandEvent(version = 0, onHandQuantity = InventoryQuantity.Quantity(10)))
        eventBus.simulatePublish(
            onHandEvent(
                inventoryLocationToken = otherLocationToken,
                version = 0,
                onHandQuantity = InventoryQuantity.Untracked,
            ),
        )
        eventBus.simulatePublish(committedEvent(version = 0, committedQuantity = Quantity(3)))

        transactor.callReplicaReadOnly { session ->
            with(ProductOptionInventoryUnitQueries.findByToken(session, optionToken)) {
                assertThat(replicatedOnHandUnits).isUntracked()
                assertThat(replicatedCommittedUnits).isQuantity(3)
                assertThat(availableUnits).isUntracked()
            }
        }
    }

    @Test
    fun `two locations of one option loaded and updated in one session roll up to the combined row`() {
        eventBus.simulatePublish(onHandEvent(version = 0, onHandQuantity = InventoryQuantity.Quantity(10)))
        eventBus.simulatePublish(
            onHandEvent(
                inventoryLocationToken = otherLocationToken,
                version = 0,
                onHandQuantity = InventoryQuantity.Quantity(20),
            ),
        )

        transactor.callPrimary { session ->
            val locationUnits = ProductOptionLocationAvailableInventoryUnitQueries
                .listByProductOptionToken(session, optionToken)
            assertThat(locationUnits).hasSize(2)
            for (locationUnit in locationUnits) {
                val current = locationUnit.replicatedOnHandUnits.getQuantityOrNull() ?: 0L
                locationUnit.onHandInventory.onHandUnits = Quantity(current + 1)
                locationUnit.replicateInventoryComponents()
            }
        }

        transactor.callReplicaReadOnly { session ->
            assertThat(ProductOptionInventoryUnitQueries.findByToken(session, optionToken).replicatedOnHandUnits)
                .isQuantity(32)
        }

        eventBus.simulatePublishBatch(
            listOf(
                onHandEvent(version = 2, onHandQuantity = InventoryQuantity.Quantity(100)),
                onHandEvent(
                    inventoryLocationToken = otherLocationToken,
                    version = 2,
                    onHandQuantity = InventoryQuantity.Quantity(200),
                ),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            assertThat(ProductOptionInventoryUnitQueries.findByToken(session, optionToken).replicatedOnHandUnits)
                .isQuantity(300)
        }
    }

    private fun committedEvent(
        inventoryLocationToken: Token<INVENTORY_LOCATION> = locationToken,
        version: Long,
        committedQuantity: Quantity,
    ): LocationCommittedInventoryChangeEvent {
        return LocationCommittedInventoryChangeEvent(
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = optionToken,
            inventoryLocationToken = inventoryLocationToken,
            version = version,
            committedQuantity = committedQuantity,
        )
    }

    private fun onHandEvent(
        inventoryLocationToken: Token<INVENTORY_LOCATION> = locationToken,
        version: Long,
        onHandQuantity: InventoryQuantity,
    ): LocationOnHandInventoryChangeEvent {
        return LocationOnHandInventoryChangeEvent(
            brandToken = brandToken,
            productToken = productToken,
            productOptionToken = optionToken,
            inventoryLocationToken = inventoryLocationToken,
            version = version,
            onHandQuantity = onHandQuantity,
        )
    }

    private fun findOnHand(
        session: ReadSession,
        inventoryLocationToken: Token<INVENTORY_LOCATION> = locationToken,
    ): DbBackendProductOptionLocationOnHandInventoryUnit? {
        return session.createYawnCriteria(DbBackendProductOptionLocationOnHandInventoryUnitTable) { units ->
            addEq(units.productOptionToken, optionToken)
            addEq(units.inventoryLocationToken, inventoryLocationToken)
        }.uniqueResult()
    }

    private fun findCommitted(session: ReadSession): DbBackendProductOptionLocationCommittedInventoryUnit? {
        return session.createYawnCriteria(DbBackendProductOptionLocationCommittedInventoryUnitTable) { units ->
            addEq(units.productOptionToken, optionToken)
            addEq(units.inventoryLocationToken, locationToken)
        }.uniqueResult()
    }

    private fun findAvailable(
        session: ReadSession,
    ): DbBackendProductOptionLocationAvailableInventoryUnit? {
        return ProductOptionLocationAvailableInventoryUnitQueries
            .singleOrNullByProductOptionTokenAndInventoryLocationToken(
                session = session,
                productOptionToken = optionToken,
                inventoryLocationToken = locationToken,
            )
    }
}
