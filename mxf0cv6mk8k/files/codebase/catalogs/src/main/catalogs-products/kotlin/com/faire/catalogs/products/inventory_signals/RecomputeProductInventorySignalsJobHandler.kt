package com.faire.catalogs.products.inventory_signals

import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.inventory.signals.service.InventorySignalComputationService
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.queries.ProductQueries
import com.faire.catalogs.products.inventory_signals.metrics.InventoryAlertTransitionRecordedMetric
import com.faire.catalogs.products.inventory_signals.service.InventoryAlertTransitionRecorder
import com.faire.catalogs.products.inventory_signals.service.ProductInventorySignalRecomputer
import com.faire.catalogs.products.sync.jobs.RecomputeProductInventorySignalsJob
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.StaleObjectStateException
import org.hibernate.exception.ConstraintViolationException

private val logger = Logger.getLogger(ProductArea.INVENTORY)

/** Rolls up the product's option-level signals into a single product-level signal row. */
@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class RecomputeProductInventorySignalsJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val computationService: InventorySignalComputationService,
    private val transitionRecorder: InventoryAlertTransitionRecorder,
) : JobHandler<RecomputeProductInventorySignalsJob> {

    override fun handle(job: RecomputeProductInventorySignalsJob): JobRun {
        var recordedTransitionToStatus: ProductInventoryStatus? = null
        try {
            transactor.callPrimary { session ->
                val product = ProductQueries.findByTokenOrNull(session, job.productToken)
                    ?: return@callPrimary
                recordedTransitionToStatus = handleProduct(
                    session = session,
                    product = product,
                )
            }
        } catch (e: Exception) {
            val cv = e as? ConstraintViolationException
                ?: e.cause as? ConstraintViolationException
            if (cv?.constraintName == ProductInventorySignalRecomputer.PRODUCT_INVENTORY_SIGNALS_PKEY) {
                logger.info(
                    message = "PK race on RecomputeProductInventorySignalsJob; retrying via SQS",
                    metadata = mapOf("productToken" to job.productToken.id),
                )
                return JobRun.retry(cause = cv)
            }
            val ole = e as? StaleObjectStateException ?: e.cause as? StaleObjectStateException
            if (ole != null) {
                logger.info(
                    message = "Optimistic lock failure on RecomputeProductInventorySignalsJob; retrying via SQS",
                    metadata = mapOf("productToken" to job.productToken.id),
                )
                return JobRun.retry(cause = ole)
            }
            throw e
        }
        val recordedToStatus = recordedTransitionToStatus
        if (recordedToStatus != null) {
            InventoryAlertTransitionRecordedMetric.record(recordedToStatus)
        }
        return JobRun.done()
    }

    private fun handleProduct(
        session: WriteSession,
        product: DbCatalogProduct,
    ): ProductInventoryStatus? {
        return ProductInventorySignalRecomputer.recomputeAndUpsert(
            session = session,
            dbProduct = product,
            computationService = computationService,
            transitionRecorder = transitionRecorder,
        )
    }
}
