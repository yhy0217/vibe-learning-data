package com.faire.shop_integration.faire.brand.sync.product

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.core.common.OperationalDoc
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.proto.data.PosIntegrationSource
import com.faire.shop_integration.BrandProductOptionMatchDetails
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.FaireSalesChannelPublicationProvider
import com.faire.shop_integration.faire.brand.catalog.sync.ProductAutoCreationAndStatusSyncReleaseHelper
import com.faire.shop_integration.faire.brand.catalog.sync.RemoveFaireSalesChannelForShopifyProductChunkJob
import com.faire.shop_integration.faire.brand.product_match.BrandProductOptionMatchQueries
import com.faire.shop_integration.syncpos.common.persistence.PosProductQueries
import com.faire.shop_integration.syncpos.shopify.client.GraphQLError
import com.faire.syncjobs.jobs.TokenContextJob
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val PRODUCT_OPTION_MATCH_STATUSES = listOf(
    BrandProductOptionMatchDetails.MatchStatus.MATCHED,
    BrandProductOptionMatchDetails.MatchStatus.DELETED,
    BrandProductOptionMatchDetails.MatchStatus.DELETED_FROM_FAIRE,
)

@OperationalDoc(
    purpose = """
        Runs when a brand's Faire product is soft-deleted. Finds the matching Shopify pos product and, once
        no other (non-deleted) Faire product is still matched to it, publishes a job to remove the Faire
        Sales Channel listing for that Shopify product so it stops showing as sold through Faire.
    """,
    failureImpact = """
        The job is retried automatically by the job queue, so transient failures self-heal. If the job
        repeatedly fails or is stuck, the Shopify product's Faire Sales Channel listing is not cleaned up:
        the brand's online store listing will keep showing it as available through Faire even though the
        corresponding Faire product has been deleted, until this job succeeds or the listing is
        removed manually. When Shopify denies access to the removal in the published chunk job, that job
        is skipped rather than retried or dead-lettered, and the removal is recorded as a requested
        "do not import" preference on the Shopify product until a later removal succeeds.
    """,
)
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_STATUS_SYNC)
internal class FaireBrandProductDeletedJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val jobPublisher: JobPublisher,
    private val brandLinkScoping: BrandLinkScoping,
    private val releaseHelper: ProductAutoCreationAndStatusSyncReleaseHelper,
    private val faireSalesChannelPublicationProvider: FaireSalesChannelPublicationProvider,
) : TokenScopedJobHandler<BRAND, FaireBrandProductDeletedJobHandler.Job>() {
    override fun handleInTokenScope(job: Job): JobRun {
        if (!releaseHelper.isReleasedForBrand(brandLinkScoping.faireBrandToken)) {
            return JobRun.skip("Brand is not released")
        }

        if (brandLinkScoping.posSource != PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND) {
            return JobRun.skip("PosLink is not a Shopify Sales Channel")
        }

        val (posProductExternalId, matchedFaireProductTokens) = transactor.callPrimaryReadOnly { session ->
            val posProductExternalIds = BrandProductOptionMatchQueries
                .findDistinctPosProductExternalIdsByPosLinkTokenAndProductToken(
                    session = session,
                    posLinkToken = brandLinkScoping.posLinkToken,
                    brandProductToken = job.productToken,
                    matchStatuses = PRODUCT_OPTION_MATCH_STATUSES,
                )

            if (posProductExternalIds.isEmpty()) {
                throw JobHandler.SkipJobException("Product match not found")
            }

            if (posProductExternalIds.size > 1) {
                throw JobHandler.SkipJobException("Multiple matches found")
            }

            val posProductExternalId = posProductExternalIds.single()
            val dbPosProduct = PosProductQueries.singleByExternalId(
                session = session,
                posLinkId = brandLinkScoping.posLinkId,
                externalId = posProductExternalId,
            )

            val matchedFaireProductTokens = BrandProductOptionMatchQueries.getMatchedFaireBrandProductTokens(
                session = session,
                brandLinkId = brandLinkScoping.brandLinkId,
                posProductId = dbPosProduct.id,
            )

            return@callPrimaryReadOnly Pair(posProductExternalId, matchedFaireProductTokens)
        }

        val matchDecision = FaireBrandProductDeletionMatchResolver.resolve(matchedFaireProductTokens, job.productToken)
        if (matchDecision != null) return matchDecision

        val faireSalesChannelPublicationId = try {
            brandLinkScoping.posCredentials?.let { faireSalesChannelPublicationProvider.get(it)?.id }
        } catch (e: GraphQLError) {
            val lookupFailure = FaireSalesChannelPublicationLookupFailureResolver.resolve(e) ?: throw e
            return lookupFailure
        } catch (e: ApiFailureException) {
            val lookupFailure = FaireSalesChannelPublicationLookupFailureResolver.resolve(e) ?: throw e
            return lookupFailure
        }

        if (faireSalesChannelPublicationId == null) {
            return JobRun.skip("Faire Sales Channel publication not found")
        }

        jobPublisher.publish(
            RemoveFaireSalesChannelForShopifyProductChunkJob(
                posLinkToken = brandLinkScoping.posLinkToken,
                salesChannelPublicationId = faireSalesChannelPublicationId,
                posProductExternalIds = setOf(posProductExternalId),
                isScheduledSalesChannelRemoval = false,
            ),
        )

        return JobRun.done()
    }

    data class Job(
        override val identifierToken: Token<BRAND>,
        val productToken: Token<PRODUCT>,
    ) : TokenContextJob<BRAND>
}
