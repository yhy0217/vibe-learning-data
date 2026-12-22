package com.faire.product.inventory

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
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INVENTORY)
@MiskTest(startService = true)
internal class BackendLocationCommittedInventoryChangeEventTest {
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
        .buildMiskTestModule(BackendLocationCommittedInventoryChangeEventTest::class)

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
    fun `location committed inventory change events are consumed`() {
        transactor.callReplicaReadOnly { session ->
            assertThat(findCommitted(session)).isNull()
        }

        eventBus.simulatePublish(committedEvent(version = 0, committedQuantity = Quantity.Zero))

        transactor.callReplicaReadOnly { session ->
            assertThat(findCommitted(session)!!.committedUnits).isQuantity(0L)
        }

        eventBus.simulatePublish(committedEvent(version = 1, committedQuantity = Quantity(40)))

        transactor.callReplicaReadOnly { session ->
            val committed = findCommitted(session)!!
            with(committed) {
                assertThat(brandToken).isEqualTo(this@BackendLocationCommittedInventoryChangeEventTest.brandToken)
                assertThat(productToken).isEqualTo(this@BackendLocationCommittedInventoryChangeEventTest.productToken)
                assertThat(productOptionToken).isEqualTo(optionToken)
                assertThat(inventoryLocationToken).isEqualTo(locationToken)
                assertThat(committedUnits).isQuantity(40)
                assertThat(sourceVersion).isEqualTo(1L)
            }
        }
    }

    @Test
    fun `two locations for the same option stay as separate rows`() {
        eventBus.simulatePublish(committedEvent(version = 0, committedQuantity = Quantity(10)))
        eventBus.simulatePublish(
            committedEvent(
                inventoryLocationToken = otherLocationToken,
                version = 0,
                committedQuantity = Quantity(20),
            ),
        )

        transactor.callReplicaReadOnly { session ->
            assertThat(findCommitted(session, locationToken)!!.committedUnits).isQuantity(10)
            assertThat(findCommitted(session, otherLocationToken)!!.committedUnits).isQuantity(20)
        }
    }

    @Test
    fun `available units stay untracked until on-hand is replicated`() {
        eventBus.simulatePublish(committedEvent(version = 0, committedQuantity = Quantity(10)))

        transactor.callReplicaReadOnly { session ->
            with(findAvailable(session)!!) {
                assertThat(replicatedOnHandUnits).isUntracked()
                assertThat(replicatedCommittedUnits).isQuantity(10)
                assertThat(availableUnits).isUntracked()
            }
        }

        eventBus.simulatePublish(
            LocationOnHandInventoryChangeEvent(
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = optionToken,
                inventoryLocationToken = locationToken,
                version = 0,
                onHandQuantity = InventoryQuantity.Quantity(40),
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

    private fun findCommitted(
        session: ReadSession,
        inventoryLocationToken: Token<INVENTORY_LOCATION> = locationToken,
    ): DbBackendProductOptionLocationCommittedInventoryUnit? {
        return session.createYawnCriteria(DbBackendProductOptionLocationCommittedInventoryUnitTable) { units ->
            addEq(units.productOptionToken, optionToken)
            addEq(units.inventoryLocationToken, inventoryLocationToken)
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
