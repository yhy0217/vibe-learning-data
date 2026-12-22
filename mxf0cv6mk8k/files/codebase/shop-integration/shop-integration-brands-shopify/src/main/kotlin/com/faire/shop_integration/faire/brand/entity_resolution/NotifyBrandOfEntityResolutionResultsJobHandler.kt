package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.common.TokenType.BRAND_ENTITY_RESOLUTION_REQUEST
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.getByToken
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_ENTITY_RESOLUTION_MATCHING_261106
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.pos.shopify.ShopifyStoreId
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class NotifyBrandOfEntityResolutionResultsJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val settings: Settings,
    resultsEmailSender: EntityResolutionResultsEmailSender,
) : TokenScopedJobHandler<RETAILER_POS_BRAND_LINK, NotifyBrandOfEntityResolutionResultsJob>() {
    private val nudges: List<EntityResolutionResultsNudge> = listOf(resultsEmailSender)

    override fun handleInTokenScope(job: NotifyBrandOfEntityResolutionResultsJob): JobRun {
        val results = when (val result = transactor.callPrimaryReadOnly { session -> loadResults(session, job) }) {
            is LoadResult.Skip -> return JobRun.skip(result.reason)
            is LoadResult.Loaded -> result.results
        }

        val outcomes = nudges.map { nudge ->
            when (val outcome = nudge.send(results)) {
                EntityResolutionNudgeOutcome.Sent -> "${nudge.nudgeName} sent"
                is EntityResolutionNudgeOutcome.Skipped -> "${nudge.nudgeName} skipped: ${outcome.reason}"
            }
        }
        return JobRun.done(outcomes.joinToString(separator = " "))
    }

    private fun loadResults(session: ReadSession, job: NotifyBrandOfEntityResolutionResultsJob): LoadResult {
        val dbBrandLink = BrandLinkQueries.findByToken(session, job.brandLinkToken)
        val dbRequest = session.getByToken<DbBrandEntityResolutionRequest, BRAND_ENTITY_RESOLUTION_REQUEST>(job.requestToken)
            ?: return LoadResult.Skip("Entity resolution request not found.")
        val dbState = BrandEntityResolutionRequestStateQueries.singleOrNullByRequestToken(session, job.requestToken)
            ?: return LoadResult.Skip("Entity resolution request state not found.")
        val brandToken = dbBrandLink.faire_brand.token
        val merchantId = dbBrandLink.pos_link.merchantId

        return when {
            dbRequest.brandLink.id != dbBrandLink.id ->
                LoadResult.Skip("Entity resolution request belongs to another brand link.")
            dbState.status != BrandEntityResolutionRequestStatus.DONE ->
                LoadResult.Skip("Entity resolution request is ${dbState.status}, not DONE.")
            !settings.get(brandToken, ENABLE_SHOPIFY_ENTITY_RESOLUTION_MATCHING_261106) ->
                LoadResult.Skip("ENABLE_SHOPIFY_ENTITY_RESOLUTION_MATCHING_261106 is off for this brand.")
            dbBrandLink.linkState != DbBrandLink.BrandLinkState.LINKED ->
                LoadResult.Skip("Brand link is ${dbBrandLink.linkState}, not LINKED.")
            merchantId == null ->
                LoadResult.Skip("Brand link's pos link has no Shopify merchant ID.")
            else -> LoadResult.Loaded(
                EntityResolutionResults(
                    brandToken = brandToken,
                    brandLinkId = dbBrandLink.id,
                    requestToken = job.requestToken,
                    shopifyStoreId = ShopifyStoreId.fromMerchantId(merchantId),
                    linkedOptionCount = dbState.matchedOptionCount,
                    pendingOptionCount = dbState.pendingOptionCount,
                    importedOptionCount = dbState.importedOptionCount,
                ),
            )
        }
    }

    private sealed interface LoadResult {
        data class Skip(val reason: String) : LoadResult

        data class Loaded(val results: EntityResolutionResults) : LoadResult
    }
}
