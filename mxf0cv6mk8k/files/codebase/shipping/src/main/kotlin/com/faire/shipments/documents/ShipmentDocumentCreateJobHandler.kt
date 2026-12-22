package com.faire.shipments.documents

import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.CrdbDefaultCustom
import com.faire.persistence.MigratingEntityRouter
import com.faire.persistence.Transactor
import com.faire.shipments.DbShipmentDocument
import com.faire.shipments.ShipmentDocumentBatchQueries
import com.faire.shipping.migrations.infra.MainShippingDbMigrationConfiguration
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.SHIPPING)

/**
 * Handler of [ShipmentDocumentCreateJob].
 */
@Singleton
@TagProductArea(ProductArea.SHIPPING)
internal class ShipmentDocumentCreateJobHandler @Inject constructor(
    @CrdbDefaultCustom private val transactor: Transactor,
    private val dbShipmentDocumentFactory: DbShipmentDocument.Factory,
    private val migratingEntityRouter: MigratingEntityRouter,
) : JobHandler<ShipmentDocumentCreateJob> {
    override fun handle(job: ShipmentDocumentCreateJob): JobRun {
        // Route the unkeyed DbShipmentDocument write to the owning brand's DB before any DB access
        val brandToken = job.brandToken
        if (brandToken != null) {
            migratingEntityRouter.route(MainShippingDbMigrationConfiguration, brandToken)
        }

        val dbShipmentDocument = transactor.callPrimary { session ->
            val dbShipmentDocumentBatch = ShipmentDocumentBatchQueries.findByToken(session, job.shipmentDocumentBatchToken)

            dbShipmentDocumentFactory.create(
                session = session,
                dbShipmentDocumentBatch = dbShipmentDocumentBatch,
                type = job.type,
                fileName = job.fileName,
                filePath = job.filePath,
                fileExtension = job.fileExtension,
            )
        }

        logger.info("Created ShipmentDocument ${dbShipmentDocument.token} for batch ${job.shipmentDocumentBatchToken}")
        return JobRun.done()
    }
}
