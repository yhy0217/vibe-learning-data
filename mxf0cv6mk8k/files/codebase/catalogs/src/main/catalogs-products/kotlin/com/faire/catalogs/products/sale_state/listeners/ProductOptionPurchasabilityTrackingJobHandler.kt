package com.faire.catalogs.products.sale_state.listeners

import com.faire.catalogs.persistence.entities.DbCatalogProductOptionPurchasabilityTracking
import com.faire.catalogs.persistence.queries.CatalogProductOptionPurchasabilityTrackingQueries
import com.faire.catalogs.products.sale_state.listeners.jobs.ProductOptionPurchasabilityTrackingJob
import com.faire.catalogs.products.sale_state.listeners.service.ProductOptionStateToPurchasabilityTransitionType
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PRODUCT_PURCHASABILITY)

/**
 * Job handler for processing product option purchasability tracking updates
 */
@TagProductArea(ProductArea.PRODUCT_PURCHASABILITY)
@Singleton
internal class ProductOptionPurchasabilityTrackingJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val productOptionPurchasabilityTrackingFactory: DbCatalogProductOptionPurchasabilityTracking.Factory,
) : JobHandler<ProductOptionPurchasabilityTrackingJob> {

    override fun handle(job: ProductOptionPurchasabilityTrackingJob): JobRun {
        when (job.stateToPurchasabilityTransitionType) {
            ProductOptionStateToPurchasabilityTransitionType.BECAME_UNPURCHASABLE -> handleBecameUnpurchasable(job)
            ProductOptionStateToPurchasabilityTransitionType.BECAME_PURCHASABLE -> handleBecamePurchasable(job)
            ProductOptionStateToPurchasabilityTransitionType.UNMONITORED_TRANSITION -> {}
        }
        return JobRun.done()
    }

    private fun handleBecameUnpurchasable(job: ProductOptionPurchasabilityTrackingJob) {
        transactor.callPrimary { session ->
            val dbExistingPurchasabilityTracking = getExistingPurchasabilityTracking(session, job.productOptionToken)

            if (dbExistingPurchasabilityTracking == null) {
                productOptionPurchasabilityTrackingFactory.create(
                    session = session,
                    productOptionToken = job.productOptionToken,
                    lastBecameUnpurchasableAt = job.eventDateTime,
                )
            } else {
                dbExistingPurchasabilityTracking.markUnpurchasable(job.eventDateTime)
                session.update(dbExistingPurchasabilityTracking)
            }
        }
    }

    /**
     * The tracking entity is only created when the product option becomes unpurchasable for the first time.
     * This is because a new product being published for the first time would create a BECAME_PURCHASABLE event,
     * but the option is not becoming purchasable again, just being published.
     * @see ProductOptionStateToPurchasabilityTransitionType.BECAME_PURCHASABLE
     */
    private fun handleBecamePurchasable(job: ProductOptionPurchasabilityTrackingJob) {
        transactor.callPrimary { session ->
            val dbExistingPurchasabilityTracking = getExistingPurchasabilityTracking(session, job.productOptionToken)

            if (dbExistingPurchasabilityTracking == null) {
                logger.info(
                    "Received purchasable event for product option without existing purchasability tracking." +
                        " ProductOptionToken=${job.productOptionToken}, StateTransition=${job.stateToPurchasabilityTransitionType}",
                )
                return@callPrimary
            }
            dbExistingPurchasabilityTracking.markPurchasable(job.eventDateTime)
            session.update(dbExistingPurchasabilityTracking)
        }
    }

    private fun getExistingPurchasabilityTracking(
        session: WriteSession,
        productOptionToken: Token<PRODUCT_OPTION>,
    ): DbCatalogProductOptionPurchasabilityTracking? {
        return CatalogProductOptionPurchasabilityTrackingQueries
            .findByProductOptionToken(session, productOptionToken)
    }
}
