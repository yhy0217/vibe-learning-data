package com.faire.catalogs.inventory

import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionAvailableInventoryUnit
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionLocationAvailableInventoryUnit
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionLocationCommittedInventoryUnit
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionLocationOnHandInventoryUnit
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionLocationOnHandInventoryUnitTable
import com.faire.catalogs.inventory.persistence.queries.ProductOptionAvailableInventoryUnitQueries
import com.faire.catalogs.inventory.persistence.queries.ProductOptionLocationAvailableInventoryUnitQueries
import com.faire.catalogs.inventory.persistence.queries.ProductOptionLocationCommittedInventoryUnitQueries
import com.faire.catalogs.inventory.persistence.queries.ProductOptionLocationOnHandInventoryUnitQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.cache.FakeWireAdapter
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.misk.common.BaseFaireMiskTestModule
import com.faire.persistence.DbDisplayableEntity
import com.faire.persistence.DbImageEntity
import com.faire.persistence.DisplayableEntityFinder
import com.faire.persistence.TestCockroachDbModule
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.inject.EntitiesModule
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.InventoryQuantityAdaptersModule
import com.faire.products.inventory.isQuantity
import com.faire.products.inventory.isUntracked
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import misk.web.WebConfig
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.hibernate.exception.ConstraintViolationException
import org.junit.jupiter.api.Test
import javax.persistence.PersistenceException

private const val CATALOGS_APP_NAME = "catalogs"

@MiskTest(startService = false)
@TagProductArea(ProductArea.INVENTORY)
internal class DbCatalogsProductOptionLocationInventoryUnitTest {
    @MiskTestModule
    private val module = dbCatalogsProductOptionLocationInventoryUnitTestModule()

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var onHandFactory: DbCatalogsProductOptionLocationOnHandInventoryUnit.Factory

    @Inject
    private lateinit var committedFactory: DbCatalogsProductOptionLocationCommittedInventoryUnit.Factory

    @Inject
    private lateinit var availableFactory: DbCatalogsProductOptionLocationAvailableInventoryUnit.Factory

    @Test
    fun `persists two location on-hand rows for the same option`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val locationToken1 = Token.generate<INVENTORY_LOCATION>()
        val locationToken2 = Token.generate<INVENTORY_LOCATION>()

        transactor.callPrimary { session ->
            onHandFactory.create(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                inventoryLocationToken = locationToken1,
                onHandUnits = InventoryQuantity.Quantity(10),
            )
            onHandFactory.create(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                inventoryLocationToken = locationToken2,
                onHandUnits = InventoryQuantity.Quantity(5),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val rows = ProductOptionLocationOnHandInventoryUnitQueries.findByProductOptionToken(
                session = session,
                productOptionToken = productOptionToken,
            )
            assertThat(rows).hasSize(2)
            assertThat(rows.map { it.inventoryLocationToken }).containsExactlyInAnyOrder(locationToken1, locationToken2)

            val location1 = ProductOptionLocationOnHandInventoryUnitQueries
                .singleOrNullByProductOptionTokenAndInventoryLocationToken(
                    session = session,
                    productOptionToken = productOptionToken,
                    inventoryLocationToken = locationToken1,
                )!!
            assertThat(location1.onHandUnits).isQuantity(10)
            assertThat(location1.brandToken).isEqualTo(brandToken)
            assertThat(location1.productToken).isEqualTo(productToken)
        }
    }

    @Test
    fun `duplicate option and location on-hand violates unique constraint`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val inventoryLocationToken = Token.generate<INVENTORY_LOCATION>()

        transactor.callPrimary { session ->
            onHandFactory.create(
                session = session,
                brandToken = Token.generate(),
                productToken = Token.generate(),
                productOptionToken = productOptionToken,
                inventoryLocationToken = inventoryLocationToken,
            )
        }

        assertThatThrownBy {
            transactor.callPrimary { session ->
                onHandFactory.create(
                    session = session,
                    brandToken = Token.generate(),
                    productToken = Token.generate(),
                    productOptionToken = productOptionToken,
                    inventoryLocationToken = inventoryLocationToken,
                )
            }
        }
            .isInstanceOf(PersistenceException::class.java)
            .hasCauseInstanceOf(ConstraintViolationException::class.java)
    }

    @Test
    fun `persists committed and available per location with computed available units`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val inventoryLocationToken = Token.generate<INVENTORY_LOCATION>()

        transactor.callPrimary { session ->
            onHandFactory.create(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                inventoryLocationToken = inventoryLocationToken,
                onHandUnits = InventoryQuantity.Quantity(10),
            )
            committedFactory.create(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                inventoryLocationToken = inventoryLocationToken,
                committedUnits = InventoryQuantity.Quantity(3),
            )
            availableFactory.create(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                inventoryLocationToken = inventoryLocationToken,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val committed = ProductOptionLocationCommittedInventoryUnitQueries
                .singleOrNullByProductOptionTokenAndInventoryLocationToken(
                    session = session,
                    productOptionToken = productOptionToken,
                    inventoryLocationToken = inventoryLocationToken,
                )!!
            assertThat(committed.committedUnits).isQuantity(3)

            val available = ProductOptionLocationAvailableInventoryUnitQueries
                .singleOrNullByProductOptionTokenAndInventoryLocationToken(
                    session = session,
                    productOptionToken = productOptionToken,
                    inventoryLocationToken = inventoryLocationToken,
                )!!
            with(available) {
                assertThat(replicatedOnHandUnits).isQuantity(10)
                assertThat(replicatedCommittedUnits).isQuantity(3)
                assertThat(availableUnits).isQuantity(7)
                assertThat(onHandInventory.onHandUnits).isQuantity(10)
                assertThat(committedInventory.committedUnits).isQuantity(3)
            }
        }
    }

    @Test
    fun `duplicate option and location available violates unique constraint`() {
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val inventoryLocationToken = Token.generate<INVENTORY_LOCATION>()

        transactor.callPrimary { session ->
            availableFactory.create(
                session = session,
                brandToken = Token.generate(),
                productToken = Token.generate(),
                productOptionToken = productOptionToken,
                inventoryLocationToken = inventoryLocationToken,
            )
        }

        assertThatThrownBy {
            transactor.callPrimary { session ->
                availableFactory.create(
                    session = session,
                    brandToken = Token.generate(),
                    productToken = Token.generate(),
                    productOptionToken = productOptionToken,
                    inventoryLocationToken = inventoryLocationToken,
                )
            }
        }
            .isInstanceOf(PersistenceException::class.java)
            .hasCauseInstanceOf(ConstraintViolationException::class.java)
    }

    @Test
    fun `persists multiple option on-hand rows for the same location for separate options`() {
        val locationToken = Token.generate<INVENTORY_LOCATION>()
        val otherLocationToken = Token.generate<INVENTORY_LOCATION>()
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val optionTokenOne = Token.generate<PRODUCT_OPTION>()
        val optionTokenTwo = Token.generate<PRODUCT_OPTION>()

        transactor.callPrimary { session ->
            onHandFactory.create(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = optionTokenOne,
                inventoryLocationToken = locationToken,
                onHandUnits = InventoryQuantity.Quantity(1),
            )
            onHandFactory.create(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = optionTokenTwo,
                inventoryLocationToken = locationToken,
                onHandUnits = InventoryQuantity.Quantity(2),
            )
            onHandFactory.create(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = Token.generate(),
                inventoryLocationToken = otherLocationToken,
                onHandUnits = InventoryQuantity.Quantity(99),
            )
        }

        transactor.callPrimaryReadOnly { session ->
            session.withoutIndexChecking {
                val rows = session.createYawnCriteria(DbCatalogsProductOptionLocationOnHandInventoryUnitTable) { units ->
                    addEq(units.inventoryLocationToken, locationToken)
                }.list()
                assertThat(rows).hasSize(2)
                assertThat(rows.map { it.productOptionToken }).containsExactlyInAnyOrder(
                    optionTokenOne,
                    optionTokenTwo,
                )
                assertThat(rows.map { it.onHandUnits }).containsExactlyInAnyOrder(
                    InventoryQuantity.Quantity(1),
                    InventoryQuantity.Quantity(2),
                )
            }
        }
    }

    @Test
    fun `option-level available row rolls up location rows`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val inventoryLocationToken = Token.generate<INVENTORY_LOCATION>()

        transactor.callPrimary { session ->
            val optionLevel = DbCatalogsProductOptionAvailableInventoryUnit.findOrCreateForUpdate(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
            )
            assertThat(optionLevel.availableUnits).isUntracked()

            onHandFactory.create(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                inventoryLocationToken = inventoryLocationToken,
                onHandUnits = InventoryQuantity.Quantity(4),
            )
            availableFactory.create(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                inventoryLocationToken = inventoryLocationToken,
            )
        }

        transactor.callPrimaryReadOnly { session ->
            val optionLevel = ProductOptionAvailableInventoryUnitQueries.findByToken(session, productOptionToken)
            assertThat(optionLevel.availableUnits).isQuantity(4)
            assertThat(optionLevel.replicatedOnHandUnits).isQuantity(4)

            val locationOnHand = ProductOptionLocationOnHandInventoryUnitQueries
                .singleOrNullByProductOptionTokenAndInventoryLocationToken(
                    session = session,
                    productOptionToken = productOptionToken,
                    inventoryLocationToken = inventoryLocationToken,
                )!!
            assertThat(locationOnHand.onHandUnits).isQuantity(4)

            val locationAvailable = ProductOptionLocationAvailableInventoryUnitQueries
                .singleOrNullByProductOptionTokenAndInventoryLocationToken(
                    session = session,
                    productOptionToken = productOptionToken,
                    inventoryLocationToken = inventoryLocationToken,
                )!!
            assertThat(locationAvailable.availableUnits).isQuantity(4)
        }
    }

    @Test
    fun `available create creates on-hand and committed inventory units`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val inventoryLocationToken = Token.generate<INVENTORY_LOCATION>()

        transactor.callPrimary { session ->
            val availableInventory = availableFactory.create(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                inventoryLocationToken = inventoryLocationToken,
            )
            with(availableInventory) {
                assertThat(availableUnits).isUntracked()
                assertThat(replicatedOnHandUnits).isUntracked()
                assertThat(replicatedCommittedUnits).isQuantity(0L)
            }

            val onHandInventory = availableInventory.onHandInventory
            assertThat(onHandInventory.onHandUnits).isUntracked()
            assertThat(onHandInventory.availableInventory).isEqualTo(availableInventory)

            val committedInventory = availableInventory.committedInventory
            assertThat(committedInventory.committedUnits).isQuantity(0L)
            assertThat(committedInventory.availableInventory).isEqualTo(availableInventory)
        }
    }

    @Test
    fun `updating on-hand or committed inventory entities directly changes availableUnits`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val inventoryLocationToken = Token.generate<INVENTORY_LOCATION>()

        transactor.callPrimary { session ->
            val onHandInventory = availableFactory.create(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                inventoryLocationToken = inventoryLocationToken,
            ).onHandInventory
            onHandInventory.onHandUnits = InventoryQuantity.Quantity(10)
            session.update(onHandInventory)

            val availableInventory = onHandInventory.availableInventory!!
            with(availableInventory) {
                assertThat(availableUnits).isQuantity(10)
                assertThat(replicatedOnHandUnits).isQuantity(10)
            }
        }

        transactor.callPrimaryReadOnly { session ->
            val availableInventory = ProductOptionLocationAvailableInventoryUnitQueries
                .singleOrNullByProductOptionTokenAndInventoryLocationToken(
                    session = session,
                    productOptionToken = productOptionToken,
                    inventoryLocationToken = inventoryLocationToken,
                )!!
            with(availableInventory) {
                assertThat(availableUnits).isQuantity(10)
                assertThat(replicatedOnHandUnits).isQuantity(10)
            }
        }

        transactor.callPrimary { session ->
            val committedInventory = ProductOptionLocationCommittedInventoryUnitQueries
                .singleOrNullByProductOptionTokenAndInventoryLocationTokenForUpdate(
                    session = session,
                    productOptionToken = productOptionToken,
                    inventoryLocationToken = inventoryLocationToken,
                )!!
            committedInventory.committedUnits = InventoryQuantity.Quantity(6)
            session.update(committedInventory)

            val availableInventory = committedInventory.availableInventory!!
            with(availableInventory) {
                assertThat(replicatedCommittedUnits).isQuantity(6)
                assertThat(availableUnits).isQuantity(4)
            }
        }

        transactor.callPrimaryReadOnly { session ->
            val availableInventory = ProductOptionLocationAvailableInventoryUnitQueries
                .singleOrNullByProductOptionTokenAndInventoryLocationToken(
                    session = session,
                    productOptionToken = productOptionToken,
                    inventoryLocationToken = inventoryLocationToken,
                )!!
            with(availableInventory) {
                assertThat(replicatedOnHandUnits).isQuantity(10)
                assertThat(replicatedCommittedUnits).isQuantity(6)
                assertThat(availableUnits).isQuantity(4)
            }
        }
    }

    @Test
    fun `updating on-hand at one location does not change available at another location`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val locationToken1 = Token.generate<INVENTORY_LOCATION>()
        val locationToken2 = Token.generate<INVENTORY_LOCATION>()

        transactor.callPrimary { session ->
            val location1OnHand = availableFactory.create(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                inventoryLocationToken = locationToken1,
            ).onHandInventory
            location1OnHand.onHandUnits = InventoryQuantity.Quantity(10)
            session.update(location1OnHand)

            val location2OnHand = availableFactory.create(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                inventoryLocationToken = locationToken2,
            ).onHandInventory
            location2OnHand.onHandUnits = InventoryQuantity.Quantity(3)
            session.update(location2OnHand)
        }

        transactor.callPrimaryReadOnly { session ->
            val location1Available = ProductOptionLocationAvailableInventoryUnitQueries
                .singleOrNullByProductOptionTokenAndInventoryLocationToken(
                    session = session,
                    productOptionToken = productOptionToken,
                    inventoryLocationToken = locationToken1,
                )!!
            assertThat(location1Available.availableUnits).isQuantity(10)

            val location2Available = ProductOptionLocationAvailableInventoryUnitQueries
                .singleOrNullByProductOptionTokenAndInventoryLocationToken(
                    session = session,
                    productOptionToken = productOptionToken,
                    inventoryLocationToken = locationToken2,
                )!!
            assertThat(location2Available.availableUnits).isQuantity(3)
        }
    }

    @Test
    fun `getEvent maps on-hand committed and available fields`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val inventoryLocationToken = Token.generate<INVENTORY_LOCATION>()

        transactor.callPrimary { session ->
            val onHand = availableFactory.create(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                inventoryLocationToken = inventoryLocationToken,
            ).onHandInventory
            onHand.onHandUnits = InventoryQuantity.Quantity(10)
            session.update(onHand)

            val committed = onHand.availableInventory!!.committedInventory
            committed.committedUnits = InventoryQuantity.Quantity(3)
            session.update(committed)

            with(onHand.getEvent(FakeWireAdapter)) {
                assertThat(this.brandToken).isEqualTo(brandToken)
                assertThat(this.productToken).isEqualTo(productToken)
                assertThat(this.productOptionToken).isEqualTo(productOptionToken)
                assertThat(this.inventoryLocationToken).isEqualTo(inventoryLocationToken)
                assertThat(version).isEqualTo(onHand.version)
                assertThat(onHandQuantity).isQuantity(10)
                assertThat(shardingKey()).isEqualTo(productToken.id)
            }

            with(committed.getEvent(FakeWireAdapter)) {
                assertThat(this.inventoryLocationToken).isEqualTo(inventoryLocationToken)
                assertThat(committedQuantity).isQuantity(3)
            }

            val available = onHand.availableInventory!!
            with(available.getEvent(FakeWireAdapter)) {
                assertThat(this.inventoryLocationToken).isEqualTo(inventoryLocationToken)
                assertThat(availableQuantity).isQuantity(7)
                assertThat(updatedAt).isEqualTo(available.updatedAt)
            }
        }
    }

    @Test
    fun `getEvent for two locations of one option uses distinct location tokens`() {
        val brandToken = Token.generate<BRAND>()
        val productToken = Token.generate<PRODUCT>()
        val productOptionToken = Token.generate<PRODUCT_OPTION>()
        val locationToken1 = Token.generate<INVENTORY_LOCATION>()
        val locationToken2 = Token.generate<INVENTORY_LOCATION>()

        transactor.callPrimary { session ->
            val first = onHandFactory.create(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                inventoryLocationToken = locationToken1,
                onHandUnits = InventoryQuantity.Quantity(10),
            ).getEvent(FakeWireAdapter)
            val second = onHandFactory.create(
                session = session,
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                inventoryLocationToken = locationToken2,
                onHandUnits = InventoryQuantity.Quantity(5),
            ).getEvent(FakeWireAdapter)

            assertThat(first.productOptionToken).isEqualTo(second.productOptionToken)
            assertThat(first.inventoryLocationToken).isEqualTo(locationToken1)
            assertThat(second.inventoryLocationToken).isEqualTo(locationToken2)
        }
    }
}

private fun dbCatalogsProductOptionLocationInventoryUnitTestModule(): KAbstractModule {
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
                ),
            )
            bindSet<DisplayableEntityFinder<DbDisplayableEntity<DbImageEntity>, DbImageEntity>>()
        }
    }
}
