package com.faire.shipments.backend_views

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.invariant.InvariantObservationMetric
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.persistence.DatabaseSelectorModule
import com.faire.persistence.DatabaseType
import com.faire.persistence.FairePersistenceTestRule
import com.faire.persistence.TestDualDbCockroachDbModule
import com.faire.persistence.TransactorRouterModule
import com.faire.persistence.inject.EntitiesModule
import com.faire.shipments.DbScheduledPickup
import com.faire.shipments.DbScheduledPickupShipment
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration.UNRESOLVED_OWNER_ROUTING_TOKEN
import com.faire.shipping.persistence.entities.DbEasyPostShipment
import com.faire.shipping.persistence.entities.DbShipmentTracker
import com.faire.shipping.persistence.entities.DbShippingPhysicalMeasurements
import com.faire.shipping.persistence.entities.DbShippingShipment
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test

/**
 * Exercises [ShipmentRoutingKeyResolver] against real MySQL (with the `shipments` table) and real
 * CRDB (without the `shipments` table), mirroring production dual-database wiring without the
 * interim `@CrdbReadWrite` → MySQL alias.
 */
@TagProductArea(ProductArea.SHIPPING)
internal class ShipmentRoutingKeyResolverCrdbProbeTest {
    @get:Rule
    val rule = FairePersistenceTestRule.Builder()
        .withoutSchemaValidation()
        .withDualDatabaseMode()
        .addExtraModules(
            // Hibernate requires every @OneToMany/@ManyToOne target in the shipment graph to be registered.
            EntitiesModule(
                DbShippingShipment::class,
                DbShipmentTracker::class,
                DbShippingPhysicalMeasurements::class,
                DbShippingShipmentView::class,
                DbScheduledPickup::class,
                DbScheduledPickupShipment::class,
                DbMonolithReplicatedShipment::class,
                DbMigratingShippingAddressView::class,
                DbMigratingShippingAddressViewById::class,
                DbShippingRetailerViewById::class,
                DbMigratingShippingBrandViewById::class,
                DbEasyPostShipment::class,
            ),
            TestDualDbCockroachDbModule(),
            TransactorRouterModule(
                defaultDatabaseType = DatabaseType.MYSQL,
            ),
            DatabaseSelectorModule(),
        )
        .build()

    @Inject
    private lateinit var shipmentRoutingKeyResolver: ShipmentRoutingKeyResolver

    @Test
    fun `resolveOwnerToken does not throw when CRDB is missing shipments table`() {
        val unknownShipmentToken = Token.generate<SHIPMENT>()

        assertThat(shipmentRoutingKeyResolver.resolveOwnerToken(unknownShipmentToken))
            .isEqualTo(UNRESOLVED_OWNER_ROUTING_TOKEN)

        assertThatMetric(InvariantObservationMetric)
            .withLabels(
                InvariantObservationMetric.Labels.REPORTING_AREA withValue ProductArea.SHIPPING.name,
                InvariantObservationMetric.Labels.KEY withValue "shipment-routing-key-resolver-crdb-probe-failed",
            )
            .hasCountOf(1)
    }
}
