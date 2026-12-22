package com.faire.product.inventory

import com.faire.api.hasCauseInstanceOf
import com.faire.api.isPersistenceException
import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.products.inventory.InventoryLocationEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SHIPPING_ORIGIN
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.core.event.TestEventBus
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.products.inventory.InventoryQuantityAdaptersModule
import com.faire.test.BackendComponentTestRule
import com.faire.test.BackendDbInfraTestModule
import com.faire.test.misk.buildMiskTestModule
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.hibernate.exception.ConstraintViolationException
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.INVENTORY)
@MiskTest(startService = true)
internal class BackendInventoryLocationEventTest {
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
        .buildMiskTestModule(BackendInventoryLocationEventTest::class)

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var eventBus: TestEventBus

    private lateinit var brandToken: Token<BRAND>
    private lateinit var locationToken: Token<INVENTORY_LOCATION>
    private lateinit var originToken: Token<BRAND_SHIPPING_ORIGIN>

    @BeforeEach
    fun setUp() {
        brandToken = Token.generate()
        locationToken = Token.generate()
        originToken = Token.generate()
    }

    @Test
    fun `inventory location events are consumed`() {
        transactor.callReplicaReadOnly { session ->
            assertThat(InventoryLocationQueries.findByTokenOrNull(session, locationToken)).isNull()
        }

        eventBus.simulatePublish(
            InventoryLocationEvent(
                token = locationToken,
                version = 0,
                brandToken = brandToken,
                brandShippingOriginToken = originToken,
                displayName = "Warehouse A",
                managedBy = InventoryLocationManagedBy.BRAND,
            ),
        )

        transactor.callReplicaReadOnly { session ->
            with(InventoryLocationQueries.findByToken(session, locationToken)) {
                assertThat(brandToken).isEqualTo(this@BackendInventoryLocationEventTest.brandToken)
                assertThat(brandShippingOriginToken).isEqualTo(originToken)
                assertThat(displayName).isEqualTo("Warehouse A")
                assertThat(managedBy).isEqualTo(InventoryLocationManagedBy.BRAND)
                assertThat(sourceVersion).isEqualTo(0L)
            }
        }

        val remappedOriginToken = Token.generate<BRAND_SHIPPING_ORIGIN>()
        eventBus.simulatePublish(
            InventoryLocationEvent(
                token = locationToken,
                version = 1,
                brandToken = brandToken,
                brandShippingOriginToken = remappedOriginToken,
                displayName = "Warehouse B",
                managedBy = InventoryLocationManagedBy.FAIRE,
            ),
        )

        transactor.callReplicaReadOnly { session ->
            with(InventoryLocationQueries.findByToken(session, locationToken)) {
                assertThat(brandShippingOriginToken).isEqualTo(remappedOriginToken)
                assertThat(displayName).isEqualTo("Warehouse B")
                assertThat(managedBy).isEqualTo(InventoryLocationManagedBy.FAIRE)
                assertThat(sourceVersion).isEqualTo(1L)
            }
        }
    }

    @Test
    fun `unmapped location origin can be set after insert`() {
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

        eventBus.simulatePublish(
            InventoryLocationEvent(
                token = locationToken,
                version = 1,
                brandToken = brandToken,
                brandShippingOriginToken = originToken,
                displayName = "Mapped warehouse",
                managedBy = InventoryLocationManagedBy.BRAND,
            ),
        )

        transactor.callReplicaReadOnly { session ->
            with(InventoryLocationQueries.findByToken(session, locationToken)) {
                assertThat(brandShippingOriginToken).isEqualTo(originToken)
                assertThat(displayName).isEqualTo("Mapped warehouse")
            }
        }
    }

    @Test
    fun `two unmapped locations for the same brand violate uniqueness`() {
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

        assertThatThrownBy {
            eventBus.simulatePublish(
                InventoryLocationEvent(
                    token = Token.generate(),
                    version = 0,
                    brandToken = brandToken,
                    brandShippingOriginToken = null,
                    displayName = "Another default",
                    managedBy = InventoryLocationManagedBy.BRAND,
                ),
            )
        }.isPersistenceException().hasCauseInstanceOf<ConstraintViolationException>()
    }

    @Test
    fun `two locations cannot share a shipping origin token`() {
        eventBus.simulatePublish(
            InventoryLocationEvent(
                token = locationToken,
                version = 0,
                brandToken = brandToken,
                brandShippingOriginToken = originToken,
                displayName = "Warehouse A",
                managedBy = InventoryLocationManagedBy.BRAND,
            ),
        )

        assertThatThrownBy {
            eventBus.simulatePublish(
                InventoryLocationEvent(
                    token = Token.generate(),
                    version = 0,
                    brandToken = brandToken,
                    brandShippingOriginToken = originToken,
                    displayName = "Warehouse B",
                    managedBy = InventoryLocationManagedBy.BRAND,
                ),
            )
        }.isPersistenceException().hasCauseInstanceOf<ConstraintViolationException>()
    }
}
