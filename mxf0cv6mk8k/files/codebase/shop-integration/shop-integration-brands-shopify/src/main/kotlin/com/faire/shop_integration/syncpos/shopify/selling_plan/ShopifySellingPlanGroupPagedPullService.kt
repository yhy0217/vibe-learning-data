package com.faire.shop_integration.syncpos.shopify.selling_plan

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.JobWithDelay
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.Transactor
import com.faire.shop_integration.logging.LoggerExtensions.filteredInfo
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.ExternalSellingPlanGroupId
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private const val PAGE_SIZE = 200
private val DELAY_BETWEEN_PULL_JOBS: Duration = Duration.ofSeconds(4)

private val logger = Logger.getLogger(ProductArea.PREORDERS)

internal data class SellingPlanGroupPageResult(
    val nextCursor: String,
    val nextPullDelay: Duration,
)

@Singleton
internal class ShopifySellingPlanGroupPagedPullService @Inject constructor(
    private val posLinkScoping: PosLinkScoping,
    private val transactor: Transactor,
    private val groupIdListFetcher: ShopifySellingPlanGroupIdListFetcher,
    private val jobPublisher: JobPublisher,
) {
    fun publishPullsForNextExistingGroupsPage(
        posLinkToken: Token<RETAILER_POS_LINK>,
        lastFetchedExistingGroupCursor: ExternalSellingPlanGroupId?,
    ): SellingPlanGroupPageResult? {
        val storedGroupExternalIds = transactor.callPrimaryReadOnly { session ->
            ShopifySellingPlanGroupQueries.findNonDeletedExternalIdsByPosLinkId(
                session = session,
                posLinkId = posLinkScoping.posLinkId,
                afterExternalId = lastFetchedExistingGroupCursor,
                maxResults = PAGE_SIZE,
            )
        }
        val totalStaggeredPullDelay = publishStaggeredSellingPlanGroupPulls(posLinkToken, storedGroupExternalIds)
        if (storedGroupExternalIds.size < PAGE_SIZE) return null
        return SellingPlanGroupPageResult(
            nextCursor = storedGroupExternalIds.last().id,
            nextPullDelay = totalStaggeredPullDelay,
        )
    }

    fun publishPullsForNextNewGroupsPage(
        posLinkToken: Token<RETAILER_POS_LINK>,
        lastFetchedShopifyGroupCursor: String?,
    ): SellingPlanGroupPageResult? {
        val groupIdPage = groupIdListFetcher.fetchPage(cursor = lastFetchedShopifyGroupCursor, pageSize = PAGE_SIZE)
        val nonDeletedExistingGroupExternalIds = transactor.callPrimaryReadOnly { session ->
            ShopifySellingPlanGroupQueries.filterToNonDeletedExternalIds(
                session = session,
                posLinkId = posLinkScoping.posLinkId,
                externalIds = groupIdPage.sellingPlanGroupExternalIds,
            )
        }
        val totalStaggeredPullDelay = publishStaggeredSellingPlanGroupPulls(
            posLinkToken = posLinkToken,
            groupExternalIds = groupIdPage.sellingPlanGroupExternalIds - nonDeletedExistingGroupExternalIds,
        )
        val nextPageCursor = groupIdPage.nextPageCursor ?: return null
        return SellingPlanGroupPageResult(nextCursor = nextPageCursor, nextPullDelay = totalStaggeredPullDelay)
    }

    private fun publishStaggeredSellingPlanGroupPulls(
        posLinkToken: Token<RETAILER_POS_LINK>,
        groupExternalIds: Collection<ExternalSellingPlanGroupId>,
    ): Duration {
        if (groupExternalIds.isEmpty()) return Duration.ZERO
        jobPublisher.publishBatch(
            groupExternalIds.mapIndexed { index, groupExternalId ->
                JobWithDelay(
                    job = ShopifySellingPlanGroupPullerJob(
                        posLinkToken = posLinkToken,
                        sellingPlanGroupExternalId = groupExternalId,
                    ),
                    delay = DELAY_BETWEEN_PULL_JOBS.multipliedBy(index.toLong()),
                )
            },
        )
        logger.filteredInfo(posLinkToken) {
            "Queued ${groupExternalIds.size} Shopify selling plan group pulls"
        }
        return DELAY_BETWEEN_PULL_JOBS.multipliedBy(groupExternalIds.size.toLong())
    }
}
