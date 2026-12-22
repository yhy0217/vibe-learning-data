package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ENTITY_RESOLUTION_REQUEST
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Transactor
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_ENTITY_RESOLUTION_MATCHING_261106
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class EntityResolutionRunFinishedJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val settings: Settings,
    private val clock: Clock,
    private val jobPublisher: JobPublisher,
) : JobHandler<EntityResolutionRunFinishedJob> {

    override fun handle(job: EntityResolutionRunFinishedJob): JobRun {
        val request = findRequest(job.runId)
            ?: throw JobHandler.SkipJobException("Entity resolution request not found for run ID: ${job.runId}")

        return when {
            request.status != BrandEntityResolutionRequestStatus.PENDING ->
                JobRun.skip("Entity resolution request is ${request.status}, not PENDING.")
            !settings.get(request.brandToken, ENABLE_SHOPIFY_ENTITY_RESOLUTION_MATCHING_261106) ->
                JobRun.skip("ENABLE_SHOPIFY_ENTITY_RESOLUTION_MATCHING_261106 is off for this brand.")
            !markEntityResolutionCompletedAndStartProcessing(request) ->
                JobRun.skip("Entity resolution request is no longer PENDING.")
            else -> JobRun.done()
        }
    }

    private fun findRequest(runId: String): RunFinishedRequest? {
        return transactor.callPrimaryReadOnly { session ->
            val dbRequest = BrandEntityResolutionRequestQueries.singleOrNullByRunId(session, runId)
                ?: return@callPrimaryReadOnly null
            val dbState = BrandEntityResolutionRequestStateQueries.singleOrNullByRequestToken(session, dbRequest.token)
                ?: return@callPrimaryReadOnly null
            RunFinishedRequest(
                requestToken = dbRequest.token,
                brandLinkToken = dbRequest.brandLink.token,
                brandToken = dbRequest.brandLink.faire_brand.token,
                status = dbState.status,
            )
        }
    }

    private fun markEntityResolutionCompletedAndStartProcessing(request: RunFinishedRequest): Boolean {
        return transactor.callPrimary { session ->
            val dbState = BrandEntityResolutionRequestStateQueries.singleOrNullByRequestToken(session, request.requestToken)
            if (dbState?.status != BrandEntityResolutionRequestStatus.PENDING) {
                return@callPrimary false
            }
            dbState.status = BrandEntityResolutionRequestStatus.ENTITY_RESOLUTION_COMPLETED
            dbState.resultsReceivedAt = clock.currentDateTime()
            session.update(dbState)
            jobPublisher.publish(
                LinkOrImportEntityResolutionMatchesJob(
                    brandLinkToken = request.brandLinkToken,
                    requestToken = request.requestToken,
                    lastSortKey = null,
                ),
            )
            true
        }
    }

    private data class RunFinishedRequest(
        val requestToken: Token<BRAND_ENTITY_RESOLUTION_REQUEST>,
        val brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        val brandToken: Token<BRAND>,
        val status: BrandEntityResolutionRequestStatus,
    )
}
