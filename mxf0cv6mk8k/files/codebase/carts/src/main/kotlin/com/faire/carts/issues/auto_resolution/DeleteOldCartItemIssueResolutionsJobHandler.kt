package com.faire.carts.issues.auto_resolution

import com.faire.carts.CartSetting.CART_ITEM_ISSUE_AUTO_RESOLUTION_CUTOFF_MONTHS
import com.faire.carts.persistence.CartsDatabase
import com.faire.carts.persistence.DbCartItemIssueResolutionTable
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.settings.Settings
import com.google.inject.Provider
import jakarta.inject.Inject
import jakarta.inject.Named
import jakarta.inject.Singleton

private const val DEFAULT_CUTOFF_MONTHS = 6
private val logger = Logger.getLogger(ProductArea.CART)

@TagProductArea(ProductArea.CART)
@Singleton
internal class DeleteOldCartItemIssueResolutionsJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val cartsDatabaseProvider: Provider<CartsDatabase>,
    private val clock: Clock,
    private val jobPublisher: JobPublisher,
    private val settings: Settings,
    @Named("delete-old-cart-item-issue-resolutions-batch-size") private val batchSize: Int,
) : JobHandler<DeleteOldCartItemIssueResolutionsJob> {
    override fun handle(job: DeleteOldCartItemIssueResolutionsJob): JobRun {
        val cutoffMonths = getCutoffMonths()
        val cutoffDate = clock.currentDateTime().minusMonths(cutoffMonths)

        logger.info("Deleting cart item issue resolutions older than $cutoffMonths months (cutoff date: $cutoffDate)")

        transactor.callPrimary { session ->
            val tokens = session.createYawnProjectedCriteria(DbCartItemIssueResolutionTable) { resolution ->
                addEq(resolution.isReadyForCleanUp, true)
                addLe(resolution.updatedAt, cutoffDate)
                if (job.startAfterToken != null) {
                    addGe(resolution.token, job.startAfterToken)
                }
                orderAsc(resolution.token)
                project(resolution.token)
            }.maxResults(batchSize + 1).list()
            if (tokens.isEmpty()) {
                logger.info("No cart item issue resolutions found for cleanup")
                return@callPrimary JobRun.done()
            }
            cartsDatabaseProvider.get().cartItemIssueResolutionsQueries.deleteCartItemIssueResolutions(
                tokens.take(batchSize).map { it.id },
            )
            if (tokens.size > batchSize) {
                val nextStartToken = tokens.last()
                jobPublisher.publish(DeleteOldCartItemIssueResolutionsJob(startAfterToken = nextStartToken))
            }
        }

        return JobRun.done()
    }

    private fun getCutoffMonths(): Int {
        val cutoffMonths = settings.get(CART_ITEM_ISSUE_AUTO_RESOLUTION_CUTOFF_MONTHS)
        return if (cutoffMonths < 1) {
            logger.warn(
                "Invalid cutoff months value: $cutoffMonths. " +
                    "Must be >= 1. Falling back to default: $DEFAULT_CUTOFF_MONTHS",
            )
            DEFAULT_CUTOFF_MONTHS
        } else {
            cutoffMonths
        }
    }
}
