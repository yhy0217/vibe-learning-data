package com.faire.shop_integration.faire.brand.order_match

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.core.time.Clock
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.shop_integration.BrandOrderMatchDetail
import com.faire.shop_integration.BrandOrderMatchDetail.ErrorReason
import com.faire.shop_integration.BrandOrderMatchDetail.WontAutoCreateReason.HIT_MAX_RETRIES
import com.faire.shop_integration.BrandOrderMatchDetail.WontAutoCreateReason.LINKED_AFTER_ORDER_PROCESSED
import com.faire.shop_integration.BrandOrderMatchDetail.WontAutoCreateReason.ORDER_PROCESSED_BEFORE_THRESHOLD
import com.faire.shop_integration.BrandOrderMatchDetail.WontAutoCreateReason.ORDER_PUSH_DISABLED
import com.faire.shop_integration.BrandOrderMatchDetail.WontAutoCreateReason.ORDER_PUSH_ENABLED_AFTER_ORDER_PROCESSED
import com.faire.shop_integration.ShopifyOrderType
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.FaireBrandOrderExternalState
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState
import com.faire.shop_integration.faire.util.ShopifyUtil
import com.faire.shop_integration.link.brand.sync.shopify.brandorder.ShopifyBrandOrderPushService.Companion.MAXIMUM_LOOKBACK_PERIOD_DAYS
import com.faire.shop_integration.syncpos.common.persistence.DbPosDraftOrder
import com.faire.shop_integration.syncpos.common.persistence.DbPosOrder
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Instant

@Singleton
internal class BrandOrderMatchDetailsService @Inject internal constructor(
    private val clock: Clock,
    private val linkScoping: BrandLinkScoping,
    private val transactor: Transactor,
) {

    fun findBrandOrderMatchDetails(
        brandOrderTokens: List<Token<BRAND_ORDER>>,
    ): Map<String, BrandOrderMatchDetail> {
        return transactor.callPrimaryReadOnly { session ->
            FaireBrandOrderMatchQueries.findByBrandOrderTokens(
                session,
                brandOrderTokens,
                linkScoping.brandLinkId,
            ).associateBy { it.brand_order.token.id }
                .mapValues { buildBrandOrderMatchDetail(session, it.key, it.value) }
        }
    }

    fun buildBrandOrderMatchDetail(
        session: ReadSession,
        brandOrderToken: String,
        dbOrderMatch: DbFaireBrandOrderMatch,
    ): BrandOrderMatchDetail {
        val dbPosLink = session.load(linkScoping.posLinkId)

        val isNotMatched = (dbOrderMatch.pos_order == null && dbOrderMatch.posDraftOrder == null)
        val isMatchedToRegularOrder = (dbOrderMatch.pos_order != null && dbOrderMatch.posDraftOrder == null)
        val isMatchedToDraftOrder = (dbOrderMatch.pos_order == null && dbOrderMatch.posDraftOrder != null)

        val orderDetail = when {
            isNotMatched -> null
            isMatchedToRegularOrder -> getRegularOrderDetail(
                session = session,
                dbPosOrder = dbOrderMatch.pos_order!!,
                merchantId = dbPosLink.merchantId!!,
            )

            isMatchedToDraftOrder -> getDraftOrderDetail(
                session = session,
                dbPosDraftOrder = dbOrderMatch.posDraftOrder!!,
                merchantId = dbPosLink.merchantId!!,
            )

            else -> throw IllegalStateException("Brand order match is linked to both a regular order and draft order")
        }

        val (errorReason, errorMessage) =
            @Suppress("ElseCaseInsteadOfExhaustiveWhen")
            when (dbOrderMatch.sync_state) {
                SyncState.NOT_READY_FOR_CREATE,
                -> Pair(ErrorReason.MISSING_OPTION_MATCH, dbOrderMatch.failure_message)
                SyncState.CREATE_FAILED -> Pair(ErrorReason.API_FAILURE, dbOrderMatch.failure_message)
                else -> Pair(null, null)
            }

        val posLinkedAt = dbPosLink.linkedAt ?: throw IllegalStateException("Pos link has null linkedAt")
        val syncStateResult = getSyncStateResult(session, dbOrderMatch, posLinkedAt)

        return BrandOrderMatchDetail(
            brand_order_token = brandOrderToken,
            synced_to_faire_sync_at = dbOrderMatch.brand_order.updatedAt.millis,
            sync_state = syncStateResult.syncState,
            integration_order_id = orderDetail?.integrationOrderId,
            integration_order_url = orderDetail?.integrationOrderUrl,
            synced_to_integration_at = orderDetail?.syncedToIntegrationAt,
            shopify_order_type = orderDetail?.shopifyOrderType,
            error_reason = errorReason,
            error_message = errorMessage,
            wontAutoCreateReason = syncStateResult.wontAutoCreateReason,
        )
    }

    private fun getRegularOrderDetail(session: ReadSession, dbPosOrder: DbPosOrder, merchantId: String): OrderDetail {
        return OrderDetail(
            integrationOrderId = dbPosOrder.external_id,
            integrationOrderUrl = ShopifyUtil.makeOrderUrl(merchantId, dbPosOrder.external_id),
            syncedToIntegrationAt = dbPosOrder.createdAt.millis,
            shopifyOrderType = ShopifyOrderType.REGULAR,
        )
    }

    private fun getDraftOrderDetail(
        session: ReadSession,
        dbPosDraftOrder: DbPosDraftOrder,
        merchantId: String,
    ): OrderDetail {
        return OrderDetail(
            integrationOrderId = dbPosDraftOrder.externalId,
            integrationOrderUrl = ShopifyUtil.makeDraftOrderUrl(merchantId, dbPosDraftOrder.externalId),
            syncedToIntegrationAt = dbPosDraftOrder.createdAt.millis,
            shopifyOrderType = ShopifyOrderType.DRAFT,
        )
    }

    private fun getSyncStateResult(
        session: ReadSession,
        dbMatch: DbFaireBrandOrderMatch,
        posLinkedAt: Instant,
    ): SyncStateResult {
        return when (dbMatch.sync_state) {
            SyncState.START, SyncState.PRE_SEND, SyncState.CREATE_MAYBE_FAILED, SyncState.READY_FOR_CREATE -> {
                computeSyncStateFromBrandOrder(
                    brandOrderState = dbMatch.brand_order.state,
                    orderProcessedAt = dbMatch.brand_order.processing_at,
                    pushOrdersEnabled = dbMatch.brand_link.push_orders,
                    pushOrdersEnabledAt = dbMatch.brand_link.push_orders_enabled_at,
                    posLinkedAt = posLinkedAt,
                    manualPushRequestedAt = dbMatch.manual_push_requested_at,
                    remainingRetries = dbMatch.remaining_retries,
                )
            }

            SyncState.NOT_READY_FOR_CREATE -> SyncStateResult(BrandOrderMatchDetail.SyncState.CAN_NOT_PUSH)
            SyncState.CANCELLED -> SyncStateResult(BrandOrderMatchDetail.SyncState.CANCELLED)
            SyncState.CREATE_FAILED -> SyncStateResult(BrandOrderMatchDetail.SyncState.FAILED)
            SyncState.CREATE_SUCCEEDED,
            SyncState.CREATE_PERSISTED,
            SyncState.FULFILLMENT_PERSISTED,
            // When fulfillments could not be synced to Shopify, we still treat the sync as successful
            SyncState.FULFILLMENT_FAILED,
            SyncState.CANCELLATION_PERSISTED_ON_INTEGRATION_AND_FAIRE,
            // When cancellations are not possible on Faire due to business logic, we still treat the sync as successful
            SyncState.CANCELLATION_FAILED_ON_FAIRE,
            SyncState.CANCELLATION_FAILED_ON_SHOPIFY,
            -> SyncStateResult(BrandOrderMatchDetail.SyncState.SUCCESS)
        }
    }

    private fun computeSyncStateFromBrandOrder(
        brandOrderState: FaireBrandOrderExternalState,
        orderProcessedAt: Instant?,
        pushOrdersEnabled: Boolean,
        pushOrdersEnabledAt: Instant?,
        posLinkedAt: Instant,
        manualPushRequestedAt: Instant?,
        remainingRetries: Int,
    ): SyncStateResult {
        // TODO this is extremely brittle because it must match the logic in ShopifyBrandOrdersPusherHelper.pushOrders and
        // FaireBrandOrderMatchQueries.listOrderMatchesForAutoPush or brands will have orders stuck in limbo where the
        // orders will not be pushed to Shopify automatically nor will the brand be able to manually initiate a push.
        val manualPushRequested = manualPushRequestedAt != null && remainingRetries > 0
        val orderPushDisabled = pushOrdersEnabledAt == null
        val orderPushEnabledAfterOrderProcessed = orderProcessedAt != null &&
            pushOrdersEnabledAt != null &&
            pushOrdersEnabledAt > orderProcessedAt
        val linkedAfterOrderProcessed = orderProcessedAt != null &&
            posLinkedAt > orderProcessedAt
        val processedAtBeforeThreshold = orderProcessedAt != null &&
            orderProcessedAt < clock.currentInstant() - MAXIMUM_LOOKBACK_PERIOD_DAYS

        return if (brandOrderState in UNACCEPTED_BRAND_ORDER_STATES && pushOrdersEnabled) {
            SyncStateResult(BrandOrderMatchDetail.SyncState.UNACCEPTED)
        } else if (manualPushRequested) {
            SyncStateResult(BrandOrderMatchDetail.SyncState.PENDING)
        } else if (
            orderPushDisabled ||
            orderPushEnabledAfterOrderProcessed ||
            linkedAfterOrderProcessed ||
            processedAtBeforeThreshold ||
            remainingRetries == 0
        ) {
            val wontAutoCreateReason = when {
                orderPushDisabled -> ORDER_PUSH_DISABLED
                orderPushEnabledAfterOrderProcessed -> ORDER_PUSH_ENABLED_AFTER_ORDER_PROCESSED
                linkedAfterOrderProcessed -> LINKED_AFTER_ORDER_PROCESSED
                processedAtBeforeThreshold -> ORDER_PROCESSED_BEFORE_THRESHOLD
                remainingRetries == 0 -> HIT_MAX_RETRIES
                else -> null
            }
            SyncStateResult(BrandOrderMatchDetail.SyncState.WONT_AUTO_CREATE, wontAutoCreateReason)
        } else {
            SyncStateResult(BrandOrderMatchDetail.SyncState.PENDING)
        }
    }

    companion object {
        val UNACCEPTED_BRAND_ORDER_STATES = listOf(
            FaireBrandOrderExternalState.NEW,
            FaireBrandOrderExternalState.BACKORDERED,
        )
    }
}

private data class OrderDetail(
    val integrationOrderId: String,
    val integrationOrderUrl: String,
    val syncedToIntegrationAt: Long,
    val shopifyOrderType: ShopifyOrderType,
)

private data class SyncStateResult(
    val syncState: BrandOrderMatchDetail.SyncState,
    val wontAutoCreateReason: BrandOrderMatchDetail.WontAutoCreateReason? = null,
)
