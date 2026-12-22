package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.proto.data.BrandOrder
import com.faire.proto.data.BrandOrder.CancelReason.ITEM_OUT_OF_STOCK
import com.faire.proto.data.BrandOrder.CancelReason.REQUESTED_BY_RETAILER
import com.faire.proto.data.BrandOrder.CancelReason.SHOPIFY_OTHER
import com.faire.proto.data.PosIntegrationSource
import com.faire.shop_integration.OrderCancellationSyncPreference.FAIRE_TO_INTEGRATION_AND_INTEGRATION_TO_FAIRE
import com.faire.shop_integration.OrderCancellationSyncPreference.INTEGRATION_TO_FAIRE
import com.faire.shop_integration.PosOrderCancelReason
import com.faire.shop_integration.PosOrderCancelReason.CUSTOMER
import com.faire.shop_integration.PosOrderCancelReason.INVENTORY
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.logFailure
import com.faire.shop_integration.faire.BrandFaireInternalClient
import com.faire.shop_integration.faire.brand.BrandLinkScoping
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.shop_integration.faire.brand.order_match.FaireBrandOrderMatchQueries
import com.faire.shop_integration.faire.brand.order_match.FaireBrandOrderMatchQueries.ShopifyToFaireCancelOrderData
import com.faire.shop_integration.faire.brand.product_match.PushFaireBrandInventoryForPosOptionsJob
import com.faire.shop_integration.faire.brand.sync.brandorder.FaireBrandOrderCancelService.CancelBrandOrdersResult.Attempt.CancelSingleBrandOrderResult
import com.faire.shop_integration.faire.brand.sync.inventory.FaireInventoryUpdater
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosProductOption
import com.faire.shop_integration.syncpos.common.persistence.PosProductOptionQueries
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Duration

private val logger = Logger.getLogger(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)

// We should only try to cancel orders on Faire that were previously cancelled on Shopify within a specific time frame
private val MAXIMUM_CANCEL_POS_ORDER_LOOK_BACK_DURATION = Duration.ofHours(6)
private const val ADMIN_NOTE_PREFIX = "This order was cancelled on Shopify."
private val SHOPIFY_TO_FAIRE_ORDER_CANCELLATION_SYNC_ENABLED_PREFERENCES = setOf(
    FAIRE_TO_INTEGRATION_AND_INTEGRATION_TO_FAIRE,
    INTEGRATION_TO_FAIRE,
)

/**
 * Cancels brand orders on Faire.
 */
@Singleton
internal class FaireBrandOrderCancelService @Inject constructor(
    private val brandLinkScoping: BrandLinkScoping,
    private val transactor: Transactor,
    private val brandFaireInternalClient: BrandFaireInternalClient,
    private val jobPublisher: JobPublisher,
    private val clock: Clock,
) {
    fun cancelBrandOrders(orderMatchId: Id<DbFaireBrandOrderMatch>? = null): CancelBrandOrdersResult {
        val cancellationSyncData = transactor.callPrimaryReadOnly { session ->
            val dbBrandLink = session.load(brandLinkScoping.brandLinkId)
            val dbPosLink = dbBrandLink.pos_link

            if (dbPosLink.posSource != PosIntegrationSource.SHOPIFY_SALES_CHANNEL_BRAND) {
                return@callPrimaryReadOnly CancellationSyncData.Invalid("Not a sales channel integration")
            }

            if (!dbBrandLink.push_orders) {
                return@callPrimaryReadOnly CancellationSyncData.Invalid("Order sync not enabled")
            }

            if (
                dbBrandLink.orderCancellationSyncPreference !in SHOPIFY_TO_FAIRE_ORDER_CANCELLATION_SYNC_ENABLED_PREFERENCES
            ) {
                return@callPrimaryReadOnly CancellationSyncData.Invalid("Shopify to Faire order cancellation sync not enabled")
            }

            getCancellationSyncData(session, dbBrandLink, orderMatchId)
        }

        when (cancellationSyncData) {
            is CancellationSyncData.Invalid -> return CancelBrandOrdersResult.Skip(cancellationSyncData.message)
            is CancellationSyncData.Valid -> Unit // Data is eligible for sync, so continue executing this function
        }

        return CancelBrandOrdersResult.Attempt(
            results = cancellationSyncData.orders.map { cancelOrderData ->
                cancelSingleOrder(
                    cancelOrderData = cancelOrderData,
                    pushInventoryEnabled = cancellationSyncData.pushInventoryEnabled,
                )
            },
        )
    }

    private fun cancelSingleOrder(
        cancelOrderData: ShopifyToFaireCancelOrderData,
        pushInventoryEnabled: Boolean,
    ): CancelSingleBrandOrderResult {
        val cancelReason = cancelOrderData.cancelReason.toFaireBrandOrderCancelReason()
        val adminNote = "$ADMIN_NOTE_PREFIX The POS cancel reason selected was ${cancelOrderData.cancelReason}."

        return try {
            val isSuccessful = brandFaireInternalClient.cancelBrandOrder(
                brandOrderToken = cancelOrderData.brandOrderToken,
                cancelReason = cancelReason,
                adminNote = adminNote,
            ).isSuccessful == true

            val posOptionIds = transactor.callPrimary { session ->
                val dbFaireBrandOrderMatch = session.load(cancelOrderData.id)

                if (isSuccessful) {
                    dbFaireBrandOrderMatch.syncStateManager.cancellationPersistedOnIntegrationAndFaire()
                } else {
                    dbFaireBrandOrderMatch.syncStateManager.cancellationFailedOnFaire()
                }

                session.update(dbFaireBrandOrderMatch)

                if (!pushInventoryEnabled || !isSuccessful) {
                    return@callPrimary listOf()
                }

                val posOptionExternalIds =
                    dbFaireBrandOrderMatch.pos_order?.items?.mapNotNull { it.pos_product_option_external_id } ?: listOf()

                PosProductOptionQueries.findIdsByExternalIds(
                    session = session,
                    posLinkId = brandLinkScoping.posLinkId,
                    externalIds = posOptionExternalIds,
                )
            }

            if (posOptionIds.isNotEmpty()) {
                publishPushInventoryJob(posOptionIds)
            }

            CancelSingleBrandOrderResult.Success
        } catch (e: ApiFailureException) {
            logger.logFailure(e) { "Failed to cancel order with token ${cancelOrderData.brandOrderToken} on Faire" }
            CancelSingleBrandOrderResult.Error(cancelOrderData.brandOrderToken)
        }
    }

    private fun getCancellationSyncData(
        session: ReadSession,
        dbBrandLink: DbBrandLink,
        orderMatchId: Id<DbFaireBrandOrderMatch>?,
    ): CancellationSyncData {
        val cancelledAtThreshold = clock.currentInstant().minus(MAXIMUM_CANCEL_POS_ORDER_LOOK_BACK_DURATION)
        val cancelOrderData = FaireBrandOrderMatchQueries.findCancelOrderDataForShopifyToFaireCancellationSync(
            session = session,
            brandLinkId = brandLinkScoping.brandLinkId,
            cancelledAtThreshold = cancelledAtThreshold,
            orderMatchId = orderMatchId,
        )
        if (cancelOrderData.isEmpty()) {
            return CancellationSyncData.Invalid("Order match(es) with appropriate criteria not found")
        }

        return CancellationSyncData.Valid(cancelOrderData, dbBrandLink.inventory_sync_enabled)
    }

    private fun publishPushInventoryJob(posOptionIds: List<Id<DbPosProductOption>>) {
        val job = PushFaireBrandInventoryForPosOptionsJob(
            identifierToken = brandLinkScoping.brandLinkToken,
            posProductOptionIds = posOptionIds,
            triggeredBy = FaireInventoryUpdater.InventoryPushType.ORDER_CANCELLED,
        )
        jobPublisher.publish(job)
    }

    private sealed interface CancellationSyncData {
        class Invalid(val message: String) : CancellationSyncData
        class Valid(
            val orders: List<ShopifyToFaireCancelOrderData>,
            val pushInventoryEnabled: Boolean,
        ) : CancellationSyncData
    }

    /**
     * Represents the result of the attempted cancellation sync for all brand orders
     */
    sealed interface CancelBrandOrdersResult {
        /**
         * Order cancellation was skipped because required criteria was not met
         */
        class Skip(val message: String) : CancelBrandOrdersResult

        /**
         * Attempted to cancel brand order on Faire
         */
        class Attempt(val results: List<CancelSingleBrandOrderResult>) : CancelBrandOrdersResult {
            /**
             * Represents the result of the attempted cancellation sync for a specific brand order
             */
            sealed interface CancelSingleBrandOrderResult {
                /**
                 * There was an error cancelling the order on Faire
                 */
                class Error(val brandOrderToken: Token<BRAND_ORDER>) : CancelSingleBrandOrderResult

                /**
                 * The order was successfully cancelled on Faire
                 */
                data object Success : CancelSingleBrandOrderResult
            }
        }
    }
}

private fun PosOrderCancelReason.toFaireBrandOrderCancelReason(): BrandOrder.CancelReason {
    return when (this) {
        CUSTOMER -> REQUESTED_BY_RETAILER
        INVENTORY -> ITEM_OUT_OF_STOCK
        PosOrderCancelReason.POS_ORDER_CANCEL_REASON_UNKNOWN,
        PosOrderCancelReason.FRAUD,
        PosOrderCancelReason.DECLINED,
        PosOrderCancelReason.STAFF,
        PosOrderCancelReason.OTHER,
        -> SHOPIFY_OTHER
    }
}
