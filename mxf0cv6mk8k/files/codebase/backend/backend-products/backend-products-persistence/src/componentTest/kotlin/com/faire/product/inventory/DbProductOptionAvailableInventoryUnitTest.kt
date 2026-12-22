package com.faire.product.inventory

import com.faire.brand.BrandDbSeeder
import com.faire.brand.DbBrand
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.products.createProduct
import com.faire.catalogs.products.createProductOption
import com.faire.catalogs.products.inventory.AvailableInventoryChangeEvent
import com.faire.catalogs.products.inventory.InventoryLocationEvent
import com.faire.catalogs.products.inventory.LocationCommittedInventoryChangeEvent
import com.faire.catalogs.products.inventory.LocationOnHandInventoryChangeEvent
import com.faire.catalogs.products.updateProductOption
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.RegexQueryInterceptor
import com.faire.persistence.Transactor
import com.faire.persistence.UnsafeTransactor
import com.faire.product.DbBackendProduct
import com.faire.product.DbBackendProductOption
import com.faire.product.ProductOptionQueries
import com.faire.product.TestBackendProductEventConsumerModule
import com.faire.products.inventory.InventoryQuantity
import com.faire.products.inventory.InventoryQuantityAdaptersModule
import com.faire.products.inventory.isQuantity
import com.faire.products.inventory.isUntracked
import com.faire.proto.data.Product
import com.faire.taxonomy.DbTaxonomyType
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.misk.buildMiskTestModule
import jakarta.inject.Inject
import jakarta.inject.Named
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.math.BigInteger

private val selectComponentInventoryUnitsPattern = Regex(
    "SELECT\\s+.+\\bFROM\\b\\s+[`\"]?product_option_.+_inventory_units\\b",
    setOf(RegexOption.IGNORE_CASE, RegexOption.MULTILINE),
)

@TagProductArea(ProductArea.INVENTORY)
@MiskTest(startService = true)
internal class DbProductOptionAvailableInventoryUnitTest {
    @MiskTestModule
    private val module = BackendComponentTestRule.Builder()
        .withEntities(
            DbBackendProductOptionInventoryUnit::class,
            DbBackendInventoryLocation::class,
            DbBackendProductOptionLocationOnHandInventoryUnit::class,
            DbBackendProductOptionLocationCommittedInventoryUnit::class,
            DbBackendProductOptionLocationAvailableInventoryUnit::class,
            DbBrand::class,
            DbBackendProduct::class,
            DbBackendProductOption::class,
            DbTaxonomyType::class,
        )
        .addModules(
            BackendDbInfraTestModule,
            ProductOptionInventoryEntitiesModule,
            InventoryQuantityAdaptersModule,
            TestBackendProductEventConsumerModule,
            RegexQueryInterceptor.Module(Named("selectComponent"), selectComponentInventoryUnitsPattern),
        )
        .buildMiskTestModule(DbProductOptionAvailableInventoryUnitTest::class)

    @Inject
    lateinit var transactor: Transactor

    @Inject
    lateinit var unsafeTransactor: UnsafeTransactor

    @Inject
    lateinit var eventBus: TestEventBus

    @Inject
    @field:Named("selectComponent")
    private lateinit var selectInventoryUnitsQueryInterceptor: RegexQueryInterceptor

    @Inject
    private lateinit var brandDbSeeder: BrandDbSeeder

    @Inject
    private lateinit var serviceEventFixture: ServiceEventFixture

    private lateinit var brandToken: Token<BRAND>
    private lateinit var productToken: Token<PRODUCT>
    private lateinit var productOptionToken: Token<PRODUCT_OPTION>
    private lateinit var locationToken: Token<INVENTORY_LOCATION>
    private var onHandVersion = 0L
    private var committedVersion = 0L

    @BeforeEach
    fun setup() {
        brandToken = brandDbSeeder.seed()
        productToken = serviceEventFixture.createProduct(
            brandToken = brandToken,
            lifecycleState = Product.LifecycleState.PUBLISHED,
            saleState = Product.State.FOR_SALE,
        ).token
        productOptionToken = serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productToken,
        ).token
        locationToken = transactor.callPrimaryReadOnly { session ->
            checkNotNull(
                InventoryLocationQueries.singleOrNullByBrandTokenAndManagedBy(
                    session = session,
                    brandToken = brandToken,
                    managedBy = InventoryLocationManagedBy.BRAND,
                ),
            ).token
        }

        // Clear events emitted during scenario setup so test assertions only see events from the test body
        eventBus.clearEvents<AvailableInventoryChangeEvent>()
    }

    @Test
    fun `combined inventory is untracked while the option's location replica is untracked`() {
        transactor.callPrimaryReadOnly { session ->
            val availableInventory = ProductOptionInventoryUnitQueries.findByToken(session, productOptionToken)
            assertThat(availableInventory.availableUnits).isUntracked()
            assertThat(availableInventory.replicatedOnHandUnits).isUntracked()
            assertThat(availableInventory.replicatedCommittedUnits).isQuantity(0)
        }
    }

    @Test
    fun `location on hand and committed events change availableUnits`() {
        publishLocationOnHand(InventoryQuantity.Quantity(10))
        transactor.callPrimaryReadOnly { session ->
            val availableInventory = ProductOptionInventoryUnitQueries.findByToken(session, productOptionToken)

            assertThat(availableInventory.availableUnits).isQuantity(10)
            assertThat(availableInventory.replicatedOnHandUnits).isQuantity(10)
        }

        assertThat(readPersistedAvailableUnits()).isQuantity(10)

        publishLocationCommitted(InventoryQuantity.Quantity(6))
        transactor.callPrimaryReadOnly { session ->
            val availableInventory = ProductOptionInventoryUnitQueries.findByToken(session, productOptionToken)

            assertThat(availableInventory.replicatedOnHandUnits).isQuantity(10)
            assertThat(availableInventory.replicatedCommittedUnits).isQuantity(6)
            assertThat(availableInventory.availableUnits).isQuantity(4)
        }

        assertThat(readPersistedAvailableUnits()).isQuantity(4)
    }

    @Test
    fun `loading a product option does not load its inventory units`() {
        publishLocationOnHand(InventoryQuantity.Quantity(10))

        // close txn and fetch via product option
        selectInventoryUnitsQueryInterceptor.resetQueries()

        transactor.callPrimary { session ->
            ProductOptionQueries.findByToken(session, productOptionToken)

            assertThat(selectInventoryUnitsQueryInterceptor.queries).isEmpty()
        }
    }

    @Test
    fun `committed inventory is still correct even when on hand inventory is untracked`() {
        publishLocationOnHand(InventoryQuantity.Quantity(50))
        publishLocationCommitted(InventoryQuantity.Quantity(10))
        publishLocationOnHand(InventoryQuantity.Untracked)

        transactor.callPrimaryReadOnly { session ->
            val availableInventory = ProductOptionInventoryUnitQueries.findByToken(session, productOptionToken)
            assertThat(availableInventory.replicatedOnHandUnits).isUntracked()
            assertThat(availableInventory.replicatedCommittedUnits).isQuantity(10)
            assertThat(availableInventory.availableUnits).isUntracked()
        }

        publishLocationOnHand(InventoryQuantity.Quantity(35))
        transactor.callPrimaryReadOnly { session ->
            assertThat(ProductOptionInventoryUnitQueries.findByToken(session, productOptionToken).availableUnits)
                .isQuantity(25)
        }
    }

    @Test
    fun `syncing a new option creates its rows at the brand's location`() {
        val newOptionToken = serviceEventFixture.createProductOption(
            brandToken = brandToken,
            productToken = productToken,
        ).token

        transactor.callPrimaryReadOnly { session ->
            val locationInventory = ProductOptionLocationAvailableInventoryUnitQueries
                .singleOrNullByProductOptionTokenAndInventoryLocationToken(
                    session = session,
                    productOptionToken = newOptionToken,
                    inventoryLocationToken = locationToken,
                )
            assertThat(locationInventory).isNotNull()
            assertThat(locationInventory!!.replicatedOnHandUnits).isUntracked()
            assertThat(locationInventory.replicatedCommittedUnits.quantity).isEqualTo(0L)
        }
    }

    @Test
    fun `a later sync creates the location row when the option is missing one`() {
        val brandWithoutLocationToken = brandDbSeeder.seed(createInventoryLocation = false)
        val productOptionToken = serviceEventFixture.createProductOption(
            brandToken = brandWithoutLocationToken,
            productToken = serviceEventFixture.createProduct(brandToken = brandWithoutLocationToken).token,
        ).token
        val locationToken = publishBrandLocation(brandWithoutLocationToken)
        serviceEventFixture.updateProductOption(productOptionToken) { it.copy(name = "renamed option") }

        transactor.callPrimaryReadOnly { session ->
            val locationInventory = ProductOptionLocationAvailableInventoryUnitQueries
                .singleOrNullByProductOptionTokenAndInventoryLocationToken(
                    session = session,
                    productOptionToken = productOptionToken,
                    inventoryLocationToken = locationToken,
                )
            assertThat(locationInventory).isNotNull()
            assertThat(locationInventory!!.replicatedOnHandUnits).isUntracked()
        }
    }

    private fun publishBrandLocation(brandToken: Token<BRAND>): Token<INVENTORY_LOCATION> {
        val locationToken = Token.generate<INVENTORY_LOCATION>()
        eventBus.simulatePublish(
            InventoryLocationEvent(
                token = locationToken,
                version = 0,
                brandToken = brandToken,
                brandShippingOriginToken = null,
                displayName = "Default",
                managedBy = InventoryLocationManagedBy.BRAND,
            ),
        )
        return locationToken
    }

    private fun publishLocationOnHand(onHandQuantity: InventoryQuantity) {
        eventBus.simulatePublish(
            LocationOnHandInventoryChangeEvent(
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                inventoryLocationToken = locationToken,
                version = onHandVersion++,
                onHandQuantity = onHandQuantity,
            ),
        )
    }

    private fun publishLocationCommitted(committedQuantity: InventoryQuantity.Quantity) {
        eventBus.simulatePublish(
            LocationCommittedInventoryChangeEvent(
                brandToken = brandToken,
                productToken = productToken,
                productOptionToken = productOptionToken,
                inventoryLocationToken = locationToken,
                version = committedVersion++,
                committedQuantity = committedQuantity,
            ),
        )
    }

    private fun readPersistedAvailableUnits(): InventoryQuantity {
        return unsafeTransactor.callUnsafeReadOnlyTransaction { session ->
            InventoryQuantity.fromNullableLong(
                session.unsafeGetNativeSingleResult<BigInteger>(
                    """
                SELECT `available_units` FROM `product_option_inventory_units`
                WHERE `product_option_token` = '$productOptionToken'
                    """.trimIndent(),
                ).toLong(),
            )
        }
    }
}
