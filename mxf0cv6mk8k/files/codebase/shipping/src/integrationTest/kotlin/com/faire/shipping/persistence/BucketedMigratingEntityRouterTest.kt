package com.faire.shipping.persistence

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.TestActionScopedRequestInformationProvider
import com.faire.persistence.BucketedMigratingEntityRouter
import com.faire.persistence.Transactor
import com.faire.shipping.TestShippingAppModule
import com.faire.shipping.backend_views.ShippingBrandSeeder
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration
import com.faire.shipping.persistence.entities.DbShippingShipment
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.google.inject.util.Modules
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test

@MiskTest(startService = true)
@TagProductArea(ProductArea.SHIPPING)
internal class BucketedMigratingEntityRouterTest {
    @MiskTestModule
    private val module = Modules.combine(TestShippingAppModule())

    @Inject
    private lateinit var bucketedRouter: BucketedMigratingEntityRouter

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var shippingBrandSeeder: ShippingBrandSeeder

    @Inject
    private lateinit var dbShipmentFactory: DbShippingShipment.Factory

    @Inject
    private lateinit var actionScopedRequestInformationProvider: TestActionScopedRequestInformationProvider

    @Test
    fun `groups the batch by database and commits every write in one bucket`() {
        val brandA = shippingBrandSeeder.create()
        val brandB = shippingBrandSeeder.create()
        val items = listOf(brandA to "a1", brandA to "a2", brandB to "b1")

        var bucketCount = 0
        val createdTokens = actionScopedRequestInformationProvider.enteringActionScope {
            bucketedRouter.mapEachRoutedBucket(
                config = MainShippingDbMigrationConfiguration,
                items = items,
                routingKeyOf = { (owner, _) -> owner },
            ) { bucketItems ->
                bucketCount++
                transactor.callPrimary { session ->
                    bucketItems.map { (ownerToken, label) ->
                        val shipment = dbShipmentFactory.create(session = session, easyPostShipmentId = "shp_$label")
                        shipment.setOwningEntity(ownerToken)
                        session.update(shipment)
                        shipment.token
                    }
                }
            }.flatten()
        }

        // Both owners resolve to the same database (CRDB off in test config), so they share one routed
        // bucket / transaction — the old per-key routing would have opened two.
        assertThat(bucketCount).isEqualTo(1)
        assertThat(createdTokens).hasSize(3)
        transactor.callPrimaryReadOnly { session ->
            for (token in createdTokens) {
                assertThat(ShippingShipmentQueries.findByToken(session, token)).isNotNull()
            }
        }
    }

    @Test
    fun `throws when already inside a transaction`() {
        val brand = shippingBrandSeeder.create()

        assertThatThrownBy {
            actionScopedRequestInformationProvider.enteringActionScope {
                transactor.callPrimary {
                    bucketedRouter.forEachRoutedBucket(
                        config = MainShippingDbMigrationConfiguration,
                        items = listOf(brand),
                        routingKeyOf = { it },
                    ) { }
                }
            }
        }.isInstanceOf(IllegalStateException::class.java)
    }
}
