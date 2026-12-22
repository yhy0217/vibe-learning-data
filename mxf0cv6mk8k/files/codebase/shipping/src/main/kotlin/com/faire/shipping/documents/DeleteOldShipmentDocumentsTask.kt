package com.faire.shipping.documents

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT_DOCUMENT
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.MigratingEntityRouter
import com.faire.persistence.Transactor
import com.faire.shipments.ShipmentDocumentQueries
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration
import com.faire.tasks.Task
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MAX_RESULTS = 100

/**
 * This Task finds old shipment documents and then sends them to another job in groups of 100 to be marked as deleted.
 */
@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class DeleteOldShipmentDocumentsTask @Inject internal constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val clock: Clock,
    private val jobPublisher: JobPublisher,
    private val migratingEntityRouter: MigratingEntityRouter,
) : Task {
    override fun doWork() {
        migratingEntityRouter.withUnkeyedDatabaseRoute(MainShippingDbMigrationConfiguration) {
            var afterToken: Token<SHIPMENT_DOCUMENT>? = null
            do {
                val chunk = transactor.callReplicaReadOnly { session ->
                    val now = clock.currentDateTime()
                    ShipmentDocumentQueries.getShipmentDocumentsOlderThanYears(
                        session = session,
                        afterToken = afterToken,
                        now = now,
                        maxResults = MAX_RESULTS,
                    )
                }

                afterToken = chunk.lastOrNull()

                jobPublisher.publish(DeleteShipmentDocumentsJob(chunk))
            } while (chunk.size == MAX_RESULTS)
        }
    }
}
