package com.faire.catalogs.products.fulfillment

import com.faire.catalogs.persistence.fulfillment.entities.DbCatalogProductOptionFulfillmentStrategy
import com.faire.catalogs.persistence.fulfillment.jobs.ResetFbfOffboardedBrandOptionsJob
import com.faire.catalogs.persistence.queries.BrandQueries
import com.faire.catalogs.products.fulfillment.service.FulfilledByFaireOffboardingOptionResetter
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.FULFILLED_BY_FAIRE)

@Singleton
@TagProductArea(ProductArea.FULFILLED_BY_FAIRE)
internal class ResetFbfOffboardedBrandOptionsJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val offboardingOptionResetter: FulfilledByFaireOffboardingOptionResetter,
) : JobHandler<ResetFbfOffboardedBrandOptionsJob> {

    companion object {
        internal const val RESET_PAGE_SIZE = 100
    }

    override fun handle(job: ResetFbfOffboardedBrandOptionsJob): JobRun {
        var resetCount = 0
        var lastId: Id<DbCatalogProductOptionFulfillmentStrategy>? = null
        do {
            val resetIds = transactor.callPrimary { session ->
                val stillOffboarded = BrandQueries.findByTokenOrNull(session, job.brandToken)?.isFbfEnrolledOrPreEnrolled == false
                if (!stillOffboarded) return@callPrimary listOf()
                val page = offboardingOptionResetter.findStrategiesToResetPage(
                    session = session,
                    brandToken = job.brandToken,
                    afterId = lastId,
                    pageSize = RESET_PAGE_SIZE,
                )
                for (strategy in page) {
                    offboardingOptionResetter.reset(session, strategy)
                }
                page.map { it.id }
            }
            resetCount += resetIds.size
            lastId = resetIds.lastOrNull()
        } while (resetIds.size == RESET_PAGE_SIZE)

        if (resetCount > 0) {
            logger.info(
                message = "Reset Faire-fulfilled product options for brand leaving FBF",
                metadata = CustomLogDetails.metadata(
                    "brandToken" to job.brandToken.id,
                    "resetOptionCount" to resetCount,
                ),
            )
        }
        return JobRun.done()
    }
}
