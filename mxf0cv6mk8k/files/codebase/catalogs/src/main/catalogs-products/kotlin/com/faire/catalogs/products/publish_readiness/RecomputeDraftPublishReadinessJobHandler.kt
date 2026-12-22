package com.faire.catalogs.products.publish_readiness

import com.faire.catalogs.products.publish_readiness.service.DraftPublishReadinessRecorder
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.StaleObjectStateException
import org.hibernate.exception.ConstraintViolationException

private const val PRODUCT_PUBLISH_READINESS_PKEY = "product_publish_readiness_pkey"

@Singleton
@TagProductArea(ProductArea.BRAND_PORTAL_SEARCH)
internal class RecomputeDraftPublishReadinessJobHandler @Inject constructor(
    private val draftPublishReadinessRecorder: DraftPublishReadinessRecorder,
) : JobHandler<RecomputeDraftPublishReadinessJob> {
    override fun handle(job: RecomputeDraftPublishReadinessJob): JobRun {
        val unresolvedDraftTokens = try {
            draftPublishReadinessRecorder.record(listOf(job.productToken))
        } catch (e: Exception) {
            val constraintViolation = e as? ConstraintViolationException ?: e.cause as? ConstraintViolationException
            if (constraintViolation?.constraintName == PRODUCT_PUBLISH_READINESS_PKEY) {
                return JobRun.retry(cause = constraintViolation)
            }
            val staleRow = e as? StaleObjectStateException ?: e.cause as? StaleObjectStateException
            if (staleRow != null) {
                return JobRun.retry(cause = staleRow)
            }
            throw e
        }
        if (unresolvedDraftTokens.isNotEmpty()) {
            return JobRun.retry(message = "Publish validation failed unexpectedly")
        }
        return JobRun.done()
    }
}
