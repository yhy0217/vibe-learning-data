package com.faire.shipping.shipment_refund

import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.MigratingEntityRouter
import com.faire.persistence.Transactor
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration
import com.faire.shipping.persistence.queries.ShippingEasyPostShipmentQueries
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class ShipmentRefundStatusTask @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val migratingEntityRouter: MigratingEntityRouter,
    private val jobPublisher: JobPublisher,
) : Task {
    override fun doWork() {
        val easyPostShipmentIds =
            migratingEntityRouter.withUnkeyedDatabaseRoute(MainShippingDbMigrationConfiguration) {
                transactor.callReplicaReadOnly { session ->
                    ShippingEasyPostShipmentQueries.findShipmentIdsWithRefundSubmitted(session)
                }
            }

        for (batch in easyPostShipmentIds.chunked(50)) {
            jobPublisher.publish(EasyPostRefundStatusShipmentJob(batch))
        }
    }
}
