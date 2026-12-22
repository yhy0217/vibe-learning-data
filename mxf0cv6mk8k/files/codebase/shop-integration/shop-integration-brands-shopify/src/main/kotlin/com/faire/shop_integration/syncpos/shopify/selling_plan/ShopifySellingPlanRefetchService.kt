package com.faire.shop_integration.syncpos.shopify.selling_plan

import com.faire.common.mapToSet
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.load
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.logFailure
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.ExternalVariantId
import com.faire.shop_integration.syncpos.common.persistence.DbPosProduct
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import com.faire.shop_integration.syncpos.listener.PosSyncEventNotifier
import com.faire.shop_integration.syncpos.shopify.client.GraphQLError
import com.faire.shop_integration.syncpos.shopify.selling_plan.ShopifySellingPlanRefetchRequestQueries.DueRefetchRequest
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val logger = Logger.getLogger(ProductArea.PREORDERS)

private const val REFETCH_FAILED_MESSAGE = "Failed to refetch Shopify selling plans for product options"
private const val REFETCH_BATCH_SIZE = 50

@Singleton
internal class ShopifySellingPlanRefetchService @Inject constructor(
    private val clock: Clock,
    private val posLinkScoping: PosLinkScoping,
    private val transactor: Transactor,
    private val sellingPlanGroupFetcher: ShopifyVariantSellingPlanGroupFetcher,
    private val sellingPlanGroupPersistor: ShopifySellingPlanGroupPersistor,
    private val refetchRequestPersistor: ShopifySellingPlanRefetchRequestPersistor,
    private val posSyncEventNotifier: PosSyncEventNotifier,
) {
    fun refetchSellingPlansForDueRequests(): Boolean {
        val dueRefetchRequests = transactor.callPrimaryReadOnly { session ->
            ShopifySellingPlanRefetchRequestQueries.findDueByPosLinkId(
                session = session,
                posLinkId = posLinkScoping.posLinkId,
                maxLastAttemptAtForDueRequestByAttemptCount = ShopifySellingPlanRefetchBackoffCalculator
                    .maxLastAttemptAtForDueRequestByAttemptCount(clock.currentInstant()),
                maxResults = REFETCH_BATCH_SIZE,
            )
        }
        val hasMoreDueRequests = dueRefetchRequests.size >= REFETCH_BATCH_SIZE
        val (requestsForDeletedProductOptions, requestsForLiveProductOptions) = dueRefetchRequests
            .partition { dueRefetchRequest -> dueRefetchRequest.productOptionDeleted }
        if (requestsForDeletedProductOptions.isNotEmpty()) {
            transactor.callPrimary { session ->
                refetchRequestPersistor.markOptionDeleted(
                    session = session,
                    requestIds = requestsForDeletedProductOptions.mapToSet { request -> request.refetchRequestId },
                )
            }
        }
        if (requestsForLiveProductOptions.isEmpty()) return hasMoreDueRequests

        val fetchedSellingPlans = try {
            sellingPlanGroupFetcher.fetchForVariants(
                requestsForLiveProductOptions.mapToSet { request -> ExternalVariantId(request.productOptionExternalId) },
            )
        } catch (apiFailure: ApiFailureException) {
            logger.logFailure(apiFailure) { REFETCH_FAILED_MESSAGE }
            recordFetchFailure(requestsForLiveProductOptions, apiFailure)
            return hasMoreDueRequests
        } catch (graphQlError: GraphQLError) {
            logger.error(graphQlError, REFETCH_FAILED_MESSAGE)
            recordFetchFailure(requestsForLiveProductOptions, graphQlError)
            return hasMoreDueRequests
        } catch (expectedFailure: Exception) {
            logger.error(
                expectedFailure,
                "$REFETCH_FAILED_MESSAGE: unexpected failure for pos link ${posLinkScoping.posLinkId}, " +
                    "variants ${requestsForLiveProductOptions.map { request -> request.productOptionExternalId }}",
            )
            recordFetchFailure(requestsForLiveProductOptions, expectedFailure)
            return hasMoreDueRequests
        }

        val changedProductIds = transactor.callPrimary { session ->
            val changedProductIds = persistFetchedSellingPlans(
                session = session,
                fetchedSellingPlans = fetchedSellingPlans,
                productOptionIds = requestsForLiveProductOptions.mapToSet { request -> request.productOptionId },
            )
            refetchRequestPersistor.markSucceeded(
                session = session,
                requestIds = requestsForLiveProductOptions.mapToSet { request -> request.refetchRequestId },
            )
            changedProductIds
        }
        if (changedProductIds.isNotEmpty()) {
            posSyncEventNotifier.fireSellingPlansUpdated(posLinkScoping.posLinkToken, changedProductIds)
        }
        return hasMoreDueRequests
    }

    private fun persistFetchedSellingPlans(
        session: WriteSession,
        fetchedSellingPlans: VariantSellingPlanGroupsFetchResult,
        productOptionIds: Set<Id<DbPosProductOption>>,
    ): Set<Id<DbPosProduct>> {
        val dbPosLink = session.load(posLinkScoping.posLinkId)
        val sellingPlanGroupIdsByExternalId = sellingPlanGroupPersistor
            .saveSellingPlanGroups(
                session = session,
                dbPosLink = dbPosLink,
                groups = fetchedSellingPlans.groups,
                skipDeletedSellingPlanGroups = true,
            )
            .associate { saveResult -> saveResult.externalId to saveResult.sellingPlanGroupId }
        val dbProductOptions = PosProductOptionQueries.findUndeletedByPosLinkAndIds(session, dbPosLink.id, productOptionIds)
        val changedProductOptionIds = sellingPlanGroupPersistor.updateSellingPlanGroupsLinkedToProductOptions(
            session = session,
            sellingPlanGroupIdsByDbOption = dbProductOptions.associateWith { dbProductOption ->
                fetchedSellingPlans.groupExternalIdsByVariantExternalId[ExternalVariantId(dbProductOption.external_id)].orEmpty()
                    .mapToSet { groupExternalId -> sellingPlanGroupIdsByExternalId.getValue(groupExternalId) }
            },
            skipDeletedSellingPlanGroups = true,
        )
        return dbProductOptions
            .filter { dbProductOption -> dbProductOption.id in changedProductOptionIds }
            .mapToSet { dbProductOption -> dbProductOption.productId }
    }

    private fun recordFetchFailure(failedRequests: List<DueRefetchRequest>, fetchFailure: Exception) {
        transactor.callPrimary { session ->
            refetchRequestPersistor.recordRefetchAttemptFailure(
                session = session,
                requestIds = failedRequests.mapToSet { request -> request.refetchRequestId },
                failure = fetchFailure,
            )
        }
    }
}
