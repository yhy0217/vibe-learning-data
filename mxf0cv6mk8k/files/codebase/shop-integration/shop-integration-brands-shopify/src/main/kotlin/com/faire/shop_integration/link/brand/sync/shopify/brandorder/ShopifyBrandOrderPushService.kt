package com.faire.shop_integration.link.brand.sync.shopify.brandorder

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.mapToSet
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.shop_integration.BrandOrderMatchDetail
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType.SHOPIFY
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.client.logFailure
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.FaireBrandOrderQueries
import com.faire.shop_integration.faire.brand.ShopifyCustomerMatchQueries
import com.faire.shop_integration.faire.brand.order_match.BrandOrderMatchDetailsService
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState.CREATE_SUCCEEDED
import com.faire.shop_integration.faire.brand.order_match.FaireBrandOrderMatchQueries
import com.faire.shop_integration.faire.brand.sync.ShopifySyncJobValidationHelper
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.ShopifyOrderPusher.ShopifyCustomerInfo
import com.faire.shop_integration.logging.LoggerExtensions.filteredInfo
import com.faire.shop_integration.syncpos.LinkingData
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric.APIType.REST
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric.Action.CREATE_OR_UPDATE
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric.DataStream.ORDER
import com.faire.shop_integration.syncpos.common.metrics.SynchronizationMetric.Direction.PUSH
import jakarta.inject.Inject
import jakarta.inject.Singleton
import misk.exceptions.NotFoundException
import java.time.Duration
import java.time.Instant

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)

private val INVALID_TRANSITION_PRE_SEND_REGEX = Regex("Invalid transition .* PRE_SEND -> PRE_SEND")

@Singleton
internal class ShopifyBrandOrderPushService @Inject internal constructor(
    private val transactor: Transactor,
    private val clock: Clock,
    private val jobPublisher: JobPublisher,
    private val brandOrderMatchConverter: BrandOrderMatchConverter,
    private val linkScoping: BrandLinkScoping,
    private val brandOrderMatchDetailsService: BrandOrderMatchDetailsService,
    private val shopifyRegularOrderPusher: ShopifyRegularOrderPusher,
    private val shopifyFulfillmentPushService: ShopifyFulfillmentPushService,
    private val shopifyBrandOrderCancelService: ShopifyBrandOrderCancelService,
) {

    fun pushOrders() {
        val processingAtDateThreshold = clock.currentInstant().minus(MAXIMUM_LOOKBACK_PERIOD_DAYS)

        val brandAutoPushSetting = transactor.callReplicaReadOnly { session ->
            ShopifySyncJobValidationHelper.validateBrandLinkFromBrandLinkToken(session, linkScoping.brandLinkToken)

            session.load(linkScoping.brandLinkId).push_orders
        }

        // If there are any orders where manual push was requested, push those.
        val ordersForManualPush = convertManualPushRequestedOrders(linkScoping.brandLinkId)
        logger.filteredInfo(linkScoping.faireBrandToken) {
            "Brand ${linkScoping.faireBrandToken} has ${ordersForManualPush.size} orders for manual pushing."
        }

        val orderMatchIdsForManualPush = ordersForManualPush.map { it.dbFaireBrandOrderMatchId }

        pushConvertedOrders(ordersForManualPush)
        shopifyFulfillmentPushService.pushFulfillments(
            orderMatchIds = orderMatchIdsForManualPush,
            isManualSync = true,
        )

        shopifyBrandOrderCancelService.cancelOrders(
            orderMatchIds = orderMatchIdsForManualPush,
            isManualSync = true,
        )

        SynchronizationMetric.record(
            value = ordersForManualPush.size,
            labels = SynchronizationMetric.getSyncLabelsForPosSystems(
                posType = SHOPIFY,
                dataStream = ORDER,
                direction = PUSH,
                action = CREATE_OR_UPDATE,
                posIntegrationSource = linkScoping.posSource,
                apiType = REST,
            ),
        )

        if (brandAutoPushSetting) {
            // Note that this is very brittle and if you make a change here you might need to change
            // BrandOrderMatchDetailsService.computeSyncStateFromBrandOrder
            pushConvertedOrders(
                convertAutoPushEligibleOrders(
                    brandLinkId = linkScoping.brandLinkId,
                    processingAtDateThreshold = processingAtDateThreshold,
                ),
            )
            shopifyFulfillmentPushService.pushFulfillments()

            shopifyBrandOrderCancelService.cancelOrders()
        }
    }

    /**
     * Convert and push a single order to Shopify, if order push is enabled
     */
    fun pushSpecificOrder(orderMatchId: Id<DbFaireBrandOrderMatch>) {
        val processingAtDateThreshold = clock.currentInstant().minus(MAXIMUM_LOOKBACK_PERIOD_DAYS)
        val convertedOrder = transactor.callPrimary { session ->
            ShopifySyncJobValidationHelper.validateBrandLinkFromBrandLinkToken(session, linkScoping.brandLinkToken)

            val dbBrandLink = session.load(linkScoping.brandLinkId)
            val brandAutoPushSetting = dbBrandLink.push_orders

            if (!brandAutoPushSetting) return@callPrimary null

            val dbOrderMatch = FaireBrandOrderMatchQueries.findOrderMatchForAutoPush(
                session = session,
                orderMatchId = orderMatchId,
                brandLinkId = linkScoping.brandLinkId,
                processingAtDateThreshold = processingAtDateThreshold,
            )

            if (dbOrderMatch == null) return@callPrimary null

            logger.filteredInfo(linkScoping.faireBrandToken) {
                "Pushing single order for brand ${linkScoping.faireBrandToken}"
            }
            emitSingleBrandOrdersMetrics()
            brandOrderMatchConverter.convertBrandOrderMatch(
                session = session,
                dbOrderMatch = dbOrderMatch,
                brandLinkId = linkScoping.brandLinkId,
            )
        }
        pushConvertedOrders(listOfNotNull(convertedOrder))
        jobPublisher.publish(
            PushSingleShopifyBrandOrderFulfillmentJob(
                identifierToken = linkScoping.brandLinkToken,
                matchId = orderMatchId,
            ),
        )
        jobPublisher.publish(
            CancelSingleBrandOrderOnShopifyJob(
                identifierToken = linkScoping.brandLinkToken,
                matchId = orderMatchId,
            ),
        )
    }

    private fun emitSingleBrandOrdersMetrics() {
        SynchronizationMetric.increment(
            labels = SynchronizationMetric.getSyncLabelsForPosSystems(
                posType = SHOPIFY,
                dataStream = ORDER,
                direction = PUSH,
                action = CREATE_OR_UPDATE,
                posIntegrationSource = linkScoping.posSource,
                apiType = REST,
            ),
        )
    }

    fun setManualPushAndGetMatchDetails(
        brandOrderTokens: List<Token<BRAND_ORDER>>,
    ): Map<String, BrandOrderMatchDetail> {
        val brandLinkId = linkScoping.brandLinkId
        return transactor.callPrimary { session ->
            val dbOrderMatches = FaireBrandOrderMatchQueries.findByBrandOrderTokens(
                session = session,
                tokens = brandOrderTokens,
                brandLinkId = brandLinkId,
            )

            if (dbOrderMatches.size != brandOrderTokens.size) {
                val unknownTokens = brandOrderTokens - dbOrderMatches.mapToSet { it.brand_order.token }
                throw NotFoundException(message = "brand orders $unknownTokens not found")
            }

            for (dbOrderMatch in dbOrderMatches) {
                dbOrderMatch.setManualPush(
                    now = clock.currentInstant(),
                    remainingRetries = 1,
                )
                if (dbOrderMatch.sync_state in DbFaireBrandOrderMatch.TO_BE_CREATED_SYNC_STATES) {
                    brandOrderMatchConverter.convertBrandOrderMatch(
                        session = session,
                        dbOrderMatch = dbOrderMatch,
                        brandLinkId = brandLinkId,
                    )
                }
            }

            dbOrderMatches.associateBy { it.brand_order.token.id }
                .mapValues { brandOrderMatchDetailsService.buildBrandOrderMatchDetail(session, it.key, it.value) }
        }
    }

    private fun pushConvertedOrders(convertedOrderMatches: List<ConvertedOrderMatch>) {
        if (convertedOrderMatches.isEmpty()) {
            return
        }

        val linkingData = transactor.callReplicaReadOnly { session ->
            session.load(linkScoping.posLinkId).toLinkingData()
        }
        for (convertedOrder in convertedOrderMatches) {
            /**
             * Mark as [PRE_SEND] prior to sending the order in the event of concurrency issues or a server crash.
             *
             * Since:
             *  - the only transitions from [PRE_SEND] are to [CREATE_MAYBE_FAILED], [CREATE_SUCCEEDED], or
             *   [CREATE_FAILED],
             *  - the only transitions from [CREATE_MAYBE_FAILED] are to [CREATE_SUCCEEDED], or
             *   [CREATE_FAILED]
             * We cannot get into [PRE_SEND] again unless we confirmed the order was sent to Shopify.
             *
             * So another thread cannot enter into this block as it's transaction will throw an exception.
             * This essentially acts like a global MYSQL lock on the [DbFaireBrandOrderMatch] around sending.
             */

            try {
                updatePreSendOrderMatch(orderMatchId = convertedOrder.dbFaireBrandOrderMatchId)
            } catch (e: IllegalStateException) {
                if (e.message?.let { INVALID_TRANSITION_PRE_SEND_REGEX.matches(it) } == true) {
                    logger.warn(e) {
                        "Another thread has already moved order sync state to PRE_SEND for " +
                            "${convertedOrder.brandOrderToken}, skipping push"
                    }
                    continue
                }
                throw e
            }

            try {
                /**
                 * This thread will go to [CREATE_SUCCEEDED] or [CREATE_FAILED] if Shopify replies.
                 * If there is any other exception or the thread dies, we will end in [PRE_SEND] or [CREATE_MAYBE_FAILED]
                 * and the next order pull will determine whether [CREATE_FAILED] or [CREATE_SUCCEEDED]
                 */
                pushConvertedOrder(convertedOrder, linkingData)
            } catch (e: ApiFailureException) {
                // TODO: replace this exception error handling with more advanced decision making
                logger.logFailure(e) {
                    "Failed to push order to shopify.\n" +
                        "Order: $convertedOrder.shopifyOrder\n" +
                        "Failure: ${e.failure.reason}, ${e.failure.message}, ${e.failure.httpBody}"
                }
                updateMaybeFailedOrderMatch(
                    orderMatchId = convertedOrder.dbFaireBrandOrderMatchId,
                    failureReason = e.failure.reason,
                    failureMessage = e.failure.message,
                    failureHttpBody = e.failure.httpBody,
                )
            }
        }
    }

    private fun pushConvertedOrder(convertedOrderMatch: ConvertedOrderMatch, linkingData: LinkingData) {
        val orderMatchId = convertedOrderMatch.dbFaireBrandOrderMatchId
        val retailerToken = convertedOrderMatch.retailerToken
        val brandOrderToken = convertedOrderMatch.brandOrderToken
        val shopifyCustomerInfo = transactor.callReplicaReadOnly { session ->
            val shopifyCustomerId = ShopifyCustomerMatchQueries.findShopifyIdByRetailerAndBrand(
                session,
                retailerToken,
                linkScoping.brandLinkId,
            )
            val dbFaireBrandOrder = FaireBrandOrderQueries.findByToken(
                session = session,
                token = brandOrderToken,
            )

            ShopifyCustomerInfo(
                shopifyCustomerId = shopifyCustomerId,
                shareCustomerEmailOptIn = dbFaireBrandOrder.shareRetailerEmailOptIn,
                customerEmail = dbFaireBrandOrder.retailerEmail,
            )
        }

        logger.info { "Pushing $brandOrderToken to Shopify" }

        shopifyRegularOrderPusher.pushAndPersistOrder(
            shopifyOrderWithoutCustomer = convertedOrderMatch.shopifyOrder,
            linkingData = linkingData,
            orderMatchId = orderMatchId,
            retailerToken = retailerToken,
            shopifyCustomerInfo = shopifyCustomerInfo,
        )
    }

    private fun convertAutoPushEligibleOrders(
        brandLinkId: Id<DbBrandLink>,
        processingAtDateThreshold: Instant,
    ): List<ConvertedOrderMatch> {
        return transactor.callPrimary { session ->
            val orderMatchesToSync = FaireBrandOrderMatchQueries.listOrderMatchesForAutoPush(
                session = session,
                brandLinkId = brandLinkId,
                processingAtDateThreshold = processingAtDateThreshold,
            )

            logger.filteredInfo(linkScoping.faireBrandToken) {
                "Brand ${linkScoping.faireBrandToken} has ${orderMatchesToSync.size} orders to auto push."
            }
            orderMatchesToSync.mapNotNull { orderMatchToSync ->
                brandOrderMatchConverter.convertBrandOrderMatch(
                    session = session,
                    dbOrderMatch = orderMatchToSync,
                    brandLinkId = brandLinkId,
                )
            }
        }
    }

    private fun convertManualPushRequestedOrders(
        brandLinkId: Id<DbBrandLink>,
    ): List<ConvertedOrderMatch> {
        return transactor.callPrimary { session ->
            val orderMatchesToSync = FaireBrandOrderMatchQueries.listOrderMatchesForManualPush(
                session,
                brandLinkId,
            )

            orderMatchesToSync.mapNotNull { orderMatchToSync ->
                brandOrderMatchConverter.convertBrandOrderMatch(
                    session = session,
                    dbOrderMatch = orderMatchToSync,
                    brandLinkId = brandLinkId,
                )
            }
        }
    }

    /**
     * This indicates we intended to send the order - we don't know what happened after this point.
     * If we succeed, then it moves to success, otherwise we must wait the prescribed time period to determine
     * whether it was sent by us, and if it was received by Shopify.
     */
    private fun updatePreSendOrderMatch(
        orderMatchId: Id<DbFaireBrandOrderMatch>,
    ) {
        transactor.callPrimary { session ->
            val orderMatch = session.load(orderMatchId)
            orderMatch.syncStateManager.preSend(now = clock.currentInstant())
            session.save(orderMatch)
        }
    }

    /**
     * Just because we got back a failure, doesn't mean it actually failed.
     * A network error could report error while their server received and executed the create.
     */
    private fun updateMaybeFailedOrderMatch(
        orderMatchId: Id<DbFaireBrandOrderMatch>,
        failureReason: ApiFailureReason,
        failureMessage: String?,
        failureHttpBody: String?,
    ) {
        val combinedMessage = buildCombinedFailureMessage(failureMessage, failureHttpBody)
        transactor.callPrimary { session ->
            val orderMatch = session.load(orderMatchId)
            orderMatch.syncStateManager.createMaybeFailed(
                failureReason = failureReason,
                failureMessage = combinedMessage,
                now = clock.currentInstant(),
            )
            session.save(orderMatch)
        }
    }

    private fun buildCombinedFailureMessage(message: String?, httpBody: String?): String? =
        when {
            message == null && httpBody == null -> null
            message == null -> httpBody
            httpBody == null -> message
            else -> "$message, $httpBody"
        }

    companion object {
        // Maximum attempts to make while uploading any order to shopify
        const val MAX_SHOPIFY_ORDER_UPLOAD_ATTEMPTS = 5

        val MAXIMUM_LOOKBACK_PERIOD_DAYS: Duration = Duration.ofDays(30)
    }
}
