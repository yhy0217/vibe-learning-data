package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ENTITY_RESOLUTION_REQUEST
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobRun
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.getByToken
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_ENTITY_RESOLUTION_MATCHING_261106
import com.faire.shop_integration.link.brand.BrandLinkQueries
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.syncjobs.jobs.TokenScopedJobHandler
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val RUN_PAGE_SIZE = 500

/**
 * Reads the next page of a finished run's matches from DynamoDB and hands them to [EntityResolutionMatchOutcomeApplier].
 *
 * A page ends at a product boundary, because the applier needs every match of a product at once. The request's counts
 * and cursor are updated in the same transaction as the links, so a retried job resumes where the last one committed.
 */
@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class LinkOrImportEntityResolutionMatchesJobHandler @Inject constructor(
    private val transactor: Transactor,
    private val settings: Settings,
    private val clock: Clock,
    private val jobPublisher: JobPublisher,
    private val matchesDynamoProvider: BrandEntityResolutionMatchesDynamoProvider,
    private val matchOutcomeApplier: EntityResolutionMatchOutcomeApplier,
) : TokenScopedJobHandler<RETAILER_POS_BRAND_LINK, LinkOrImportEntityResolutionMatchesJob>() {

    override fun handleInTokenScope(job: LinkOrImportEntityResolutionMatchesJob): JobRun {
        val preCheck = when (val result = transactor.callPrimaryReadOnly { session -> loadRequest(session, job) }) {
            is LoadResult.Skip -> return JobRun.skip(result.reason)
            is LoadResult.Loaded -> result
        }

        val completeProductMatches = readCompleteProductMatches(preCheck.brandToken, preCheck.dbRequest.runId, job.lastSortKey)

        return transactor.callPrimary { session ->
            val loaded = when (val result = loadRequest(session, job)) {
                is LoadResult.Skip -> return@callPrimary JobRun.skip(result.reason)
                is LoadResult.Loaded -> result
            }
            val counts = matchOutcomeApplier.applyEntityResolutionMatches(
                session = session,
                dbBrandLink = loaded.dbBrandLink,
                dbRequest = loaded.dbRequest,
                matches = completeProductMatches.matches,
            )

            val dbState = loaded.dbState
            dbState.matchedOptionCount += counts.matchedOptionCount
            dbState.pendingOptionCount += counts.pendingOptionCount
            dbState.importedOptionCount += counts.importedOptionCount
            dbState.failedOptionCount += counts.failedOptionCount
            completeProductMatches.matches.lastOrNull()?.let { dbState.lastProcessedRunItemKey = it.runItemKey }
            if (completeProductMatches.isRunFinished) {
                dbState.status = BrandEntityResolutionRequestStatus.DONE
                dbState.completedAt = clock.currentDateTime()
                jobPublisher.publish(
                    NotifyBrandOfEntityResolutionResultsJob(
                        brandLinkToken = job.brandLinkToken,
                        requestToken = job.requestToken,
                    ),
                )
            } else {
                jobPublisher.publish(
                    LinkOrImportEntityResolutionMatchesJob(
                        brandLinkToken = job.brandLinkToken,
                        requestToken = job.requestToken,
                        lastSortKey = dbState.lastProcessedRunItemKey,
                    ),
                )
            }
            session.update(dbState)

            JobRun.done("Processed ${counts.productCount} products and ${counts.itemCount} items.")
        }
    }

    /**
     * Loads the request, its state and the brand link, or says why the job should skip. It runs twice per job, before
     * reading from DynamoDB and again in the write transaction, so a request cancelled or advanced in between is
     * caught before anything is written.
     */
    private fun loadRequest(session: ReadSession, job: LinkOrImportEntityResolutionMatchesJob): LoadResult {
        val dbBrandLink = BrandLinkQueries.findByToken(session, job.brandLinkToken)
        val brandToken = dbBrandLink.faire_brand.token
        if (!settings.get(brandToken, ENABLE_SHOPIFY_ENTITY_RESOLUTION_MATCHING_261106)) {
            return LoadResult.Skip("ENABLE_SHOPIFY_ENTITY_RESOLUTION_MATCHING_261106 is off for this brand.")
        }
        val dbRequest = session.getByToken<DbBrandEntityResolutionRequest, BRAND_ENTITY_RESOLUTION_REQUEST>(job.requestToken)
            ?: return LoadResult.Skip("Entity resolution request not found.")
        val dbState = BrandEntityResolutionRequestStateQueries.singleOrNullByRequestToken(session, job.requestToken)
            ?: return LoadResult.Skip("Entity resolution request state not found.")

        return when {
            dbRequest.brandLink.id != dbBrandLink.id ->
                LoadResult.Skip("Entity resolution request belongs to another brand link.")
            dbState.status != BrandEntityResolutionRequestStatus.ENTITY_RESOLUTION_COMPLETED ->
                LoadResult.Skip("Entity resolution request is ${dbState.status}, not ENTITY_RESOLUTION_COMPLETED.")
            dbBrandLink.linkState != DbBrandLink.BrandLinkState.LINKED ->
                LoadResult.Skip("Brand link is ${dbBrandLink.linkState}, not LINKED.")
            job.lastSortKey != dbState.lastProcessedRunItemKey ->
                LoadResult.Skip(
                    "Job cursor ${job.lastSortKey} does not match the request cursor ${dbState.lastProcessedRunItemKey}.",
                )
            else -> LoadResult.Loaded(dbRequest, dbState, dbBrandLink, brandToken)
        }
    }

    /**
     * Reads run pages until it has at least one complete product, then drops the trailing product whose matches may
     * continue on the next page. That product is read again by the next job.
     */
    private fun readCompleteProductMatches(
        brandToken: Token<BRAND>,
        runId: String,
        lastSortKey: String?,
    ): CompleteProductMatches {
        val items = mutableListOf<BrandEntityResolutionMatch>()
        var afterRunItemKey = lastSortKey
        while (true) {
            val page = matchesDynamoProvider.readRunPage(brandToken, runId, afterRunItemKey, RUN_PAGE_SIZE)
            items += page.items
            if (!page.hasMore) {
                return CompleteProductMatches(matches = items, isRunFinished = true)
            }
            val lastShopifyProductId = items.last().shopifyProductId
            val completeItems = items.dropLastWhile { it.shopifyProductId == lastShopifyProductId }
            if (completeItems.isNotEmpty()) {
                return CompleteProductMatches(matches = completeItems, isRunFinished = false)
            }
            afterRunItemKey = page.items.last().runItemKey
        }
    }

    private data class CompleteProductMatches(
        val matches: List<BrandEntityResolutionMatch>,
        val isRunFinished: Boolean,
    )

    private sealed interface LoadResult {
        data class Skip(val reason: String) : LoadResult

        data class Loaded(
            val dbRequest: DbBrandEntityResolutionRequest,
            val dbState: DbBrandEntityResolutionRequestState,
            val dbBrandLink: DbBrandLink,
            val brandToken: Token<BRAND>,
        ) : LoadResult
    }
}
