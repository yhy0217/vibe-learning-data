package com.faire.shipping.shipment_refund

import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.MigratingEntityRouter
import com.faire.persistence.Transactor
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration
import com.faire.shipping.persistence.queries.ShippingShipmentQueries
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class ShipmentRefundTask @Inject constructor(
    private val migratingEntityRouter: MigratingEntityRouter,
    @CrdbDefaultCustom private val transactor: Transactor,
    private val clock: Clock,
    private val jobPublisher: JobPublisher,
) : Task {
    override fun doWork() {
        val shipmentsNeedingRefund = migratingEntityRouter.withUnkeyedDatabaseRoute(MainShippingDbMigrationConfiguration) {
            transactor.callReplicaReadOnly { session ->
                ShippingShipmentQueries.findShipmentIdsRequiringRefund(
                    session = session,
                    createdAfter = clock.currentDateTime().minusDays(30),
                    createdBefore = clock.currentDateTime().minusDays(1),
                )
            }
        }

        logger.info("Refunding ${shipmentsNeedingRefund.size} shipments")

        for (batch in shipmentsNeedingRefund.chunked(50)) {
            jobPublisher.publish(EasyPostRefundShipmentJob(batch))
        }
    }
}
