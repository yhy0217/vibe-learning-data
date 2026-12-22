package com.faire.shipments.event_consumers

import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.products.inventory.InventoryLocationEvent
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbReadWrite
import com.faire.persistence.FaireCockroachDbPersistenceTestRule
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnCriteria
import com.faire.session.TestWriteModeAdjudicatorModule
import com.faire.shipments.ShippingAppName.SHIPPING_CRDB_MIGRATION_PATH
import com.faire.shipments.ShippingCrdbSchemaSuppressionsModule
import com.faire.shipping.persistence.ShippingCrdbReplicationEntitiesModule
import com.faire.shipping.persistence.entities.DbShippingInventoryLocationTable
import com.faire.test.DisableInjectorCache
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

private const val WAREHOUSE = "Warehouse"

@TagProductArea(ProductArea.SHIPPING)
@DisableInjectorCache
internal class ShippingInventoryLocationBatchReplicatedEntityEventConsumerTest {
    @get:Rule
    val rule: FaireTestRule = FaireCockroachDbPersistenceTestRule.Builder()
        .withMigrationResourcePath(SHIPPING_CRDB_MIGRATION_PATH)
        .extraModules(
            ShippingCrdbReplicationEntitiesModule,
            ShippingCrdbSchemaSuppressionsModule,
            TestWriteModeAdjudicatorModule,
        )
        .build()

    @Inject
    private lateinit var consumer: ShippingInventoryLocationBatchReplicatedEntityEventConsumer

    @Inject
    @CrdbReadWrite
    private lateinit var transactor: Transactor

    @Test
    fun `consumeBatch writes a new inventory location to the shipping CRDB table`() {
        val event = InventoryLocationEvent(
            token = Token.generate(),
            version = 1,
            brandToken = Token.generate(),
            brandShippingOriginToken = Token.generate(),
            displayName = WAREHOUSE,
            managedBy = InventoryLocationManagedBy.BRAND,
        )

        consumer.consumeBatch(listOf(event))

        assertEntity(event)
    }

    @Test
    fun `consumeBatch updates the existing row when a higher version event arrives`() {
        val token = Token.generate<INVENTORY_LOCATION>()
        val brandToken = Token.generate<BRAND>()
        consumer.consumeBatch(
            listOf(
                InventoryLocationEvent(
                    token = token,
                    version = 1,
                    brandToken = brandToken,
                    brandShippingOriginToken = null,
                    displayName = WAREHOUSE,
                    managedBy = InventoryLocationManagedBy.BRAND,
                ),
            ),
        )

        val updated = InventoryLocationEvent(
            token = token,
            version = 2,
            brandToken = brandToken,
            brandShippingOriginToken = Token.generate(),
            displayName = WAREHOUSE,
            managedBy = InventoryLocationManagedBy.FAIRE,
        )
        consumer.consumeBatch(listOf(updated))

        assertEntity(updated)
    }

    @Test
    fun `consumeBatch ignores a stale event with a lower version than the stored row`() {
        val token = Token.generate<INVENTORY_LOCATION>()
        val brandToken = Token.generate<BRAND>()
        val current = InventoryLocationEvent(
            token = token,
            version = 2,
            brandToken = brandToken,
            brandShippingOriginToken = Token.generate(),
            displayName = WAREHOUSE,
            managedBy = InventoryLocationManagedBy.FAIRE,
        )
        consumer.consumeBatch(listOf(current))

        val stale = InventoryLocationEvent(
            token = token,
            version = 1,
            brandToken = brandToken,
            brandShippingOriginToken = null,
            displayName = WAREHOUSE,
            managedBy = InventoryLocationManagedBy.BRAND,
        )
        consumer.consumeBatch(listOf(stale))

        assertEntity(current)
    }

    private fun assertEntity(event: InventoryLocationEvent) {
        val saved = transactor.callPrimaryReadOnly { session ->
            session.createYawnCriteria(DbShippingInventoryLocationTable) {
                addEq(it.token, event.token)
            }.uniqueResult()!!
        }

        with(saved) {
            assertThat(token).isEqualTo(event.token)
            assertThat(sourceVersion).isEqualTo(event.version)
            assertThat(brandToken).isEqualTo(event.brandToken)
            assertThat(managedBy).isEqualTo(event.managedBy)
        }
    }
}
