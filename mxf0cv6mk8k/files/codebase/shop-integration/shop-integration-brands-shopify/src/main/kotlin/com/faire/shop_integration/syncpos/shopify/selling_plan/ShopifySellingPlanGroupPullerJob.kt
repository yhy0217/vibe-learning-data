package com.faire.shop_integration.syncpos.shopify.selling_plan

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.common.OperationalDoc
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.logging.LoggerExtensions.filteredInfo
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.ExternalSellingPlanGroupId
import com.faire.shop_integration.syncpos.shopify.brand.BrandShopifyProductPullConfigurationProvider
import com.faire.shop_integration.syncpos.shopify.client.GraphQLError
import com.faire.shop_integration.syncpos.shopify.client.ShopifyMissingAccessScopeResolver
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifySellingPlanChangeDeferralActionResolver.DeferralAction
import com.faire.syncjobs.jobs.TokenContextJob
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PREORDERS)

internal data class ShopifySellingPlanGroupPullerJob(
    val posLinkToken: Token<RETAILER_POS_LINK>,
    val sellingPlanGroupExternalId: ExternalSellingPlanGroupId,
    val deferralCount: Int = 0,
) : TokenContextJob<RETAILER_POS_LINK> {
    override val identifierToken = posLinkToken
}

@Singleton
@TagProductArea(ProductArea.PREORDERS)
@OperationalDoc(
    purpose = "Replicates the current Shopify selling plan group, plans, and product/option memberships for a gated brand.",
    failureImpact = "Retries keep local selling plan data eventually consistent. No Faire product fields are changed.",
)
internal class ShopifySellingPlanGroupPullerJobHandler @Inject internal constructor(
    private val posLinkScoping: PosLinkScoping,
    private val productPullConfigurationProvider: BrandShopifyProductPullConfigurationProvider,
    private val pullerService: ShopifySellingPlanGroupPullerService,
    private val jobPublisher: JobPublisher,
) : TokenScopedJobHandler<RETAILER_POS_LINK, ShopifySellingPlanGroupPullerJob>(useReplica = true) {
    override fun handleInTokenScope(job: ShopifySellingPlanGroupPullerJob): JobRun {
        if (!productPullConfigurationProvider.isActiveLinkWithSellingPlanSyncEnabled(posLinkScoping.posLinkId)) {
            return JobRun.skip("Shopify selling plan sync is disabled")
        }

        val groupExternalId = job.sellingPlanGroupExternalId
        logger.filteredInfo(posLinkScoping.posLinkToken) { "Pulling Shopify selling plan group ${groupExternalId.id}" }
        val sellingPlanGroupPullResult = try {
            pullerService.pullSellingPlanGroup(groupExternalId)
        } catch (e: GraphQLError) {
            if (!ShopifyMissingAccessScopeResolver.isAccessDenied(e)) throw e
            return JobRun.skip("Shopify access token is missing scopes required to read selling plans")
        }
        return when (sellingPlanGroupPullResult) {
            ShopifySellingPlanGroupPullResult.DONE -> JobRun.done()
            ShopifySellingPlanGroupPullResult.DEFERRED -> tryRepublishJobLater(job)
        }
    }

    private fun tryRepublishJobLater(job: ShopifySellingPlanGroupPullerJob): JobRun {
        return when (val deferralAction = ShopifySellingPlanChangeDeferralActionResolver.resolve(job.deferralCount)) {
            is DeferralAction.Defer -> {
                jobPublisher.publish(
                    job = job.copy(deferralCount = deferralAction.nextDeferralCount),
                    delay = deferralAction.delay,
                )
                JobRun.done("Selling plan group changed during the pull; republished the pull")
            }
            DeferralAction.GiveUp -> {
                logger.error(
                    "Gave up pulling Shopify selling plan group ${job.sellingPlanGroupExternalId.id} for ${job.posLinkToken} " +
                        "after ${job.deferralCount} deferrals",
                )
                JobRun.abort("Selling plan group kept changing during the pull; gave up after ${job.deferralCount} deferrals")
            }
        }
    }
}
