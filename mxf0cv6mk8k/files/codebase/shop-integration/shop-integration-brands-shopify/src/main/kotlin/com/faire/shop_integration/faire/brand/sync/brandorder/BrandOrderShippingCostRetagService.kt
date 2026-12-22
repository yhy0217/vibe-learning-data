package com.faire.shop_integration.faire.brand.sync.brandorder

import com.faire.core.jobqueue.JobPublisher
import com.faire.persistence.ReadSession
import com.faire.persistence.WriteSession
import com.faire.retailers.internal_service.ShopifyFulfillmentSyncSkipReason
import com.faire.settings.Settings
import com.faire.settings.ShopIntegrationSetting
import com.faire.shop_integration.faire.brand.FaireBrandOrderExternalState
import com.faire.shop_integration.faire.brand.order_match.DbBrandOrderFulfillmentSyncStatus
import com.faire.shop_integration.faire.brand.order_match.DbBrandOrderFulfillmentSyncStatus.FulfillmentSyncStatus
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch
import com.faire.shop_integration.syncpos.shopify.ShopifyBrandFulfillmentSyncChecker
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val COST_ONLY_SKIP_REASONS = setOf(
    ShopifyFulfillmentSyncSkipReason.VARIABLE_RATE_NO_COST,
    ShopifyFulfillmentSyncSkipReason.FAIRE_FUNDED_FREE_SHIPPING,
)

@Singleton
internal class BrandOrderShippingCostRetagService @Inject constructor(
    private val settings: Settings,
    private val syncChecker: ShopifyBrandFulfillmentSyncChecker,
    private val jobPublisher: JobPublisher,
) {
    enum class Action {
        MARK_SHIPPING_COST_NEEDED,
        REMOVE_SYNC_FAILED_TAG,
    }

    fun action(
        session: ReadSession,
        dbMatch: DbFaireBrandOrderMatch,
        dbStatus: DbBrandOrderFulfillmentSyncStatus,
    ): Action? {
        val dbPosOrder = dbMatch.pos_order ?: return null
        val costOnlySkip = dbStatus.fulfillmentSyncStatus == FulfillmentSyncStatus.SKIPPED &&
            dbStatus.fulfillmentSyncSkipReason in COST_ONLY_SKIP_REASONS
        if (costOnlySkip && eligible(session, dbMatch) &&
            PosOrderShipmentResolver.newIncomingShipments(session, dbPosOrder, dbMatch.brand_order).isNotEmpty()
        ) {
            return Action.MARK_SHIPPING_COST_NEEDED
        }
        val hasShipments = dbMatch.brand_order.getShipments(includeDeleted = false).isNotEmpty()
        val oldRuleWouldTag = dbStatus.fulfillmentSyncStatus in setOf(FulfillmentSyncStatus.SKIPPED, FulfillmentSyncStatus.ERRORED) &&
            !hasShipments && dbStatus.fulfillmentSyncSkipReason != ShopifyFulfillmentSyncSkipReason.SHIPPING_COST_NEEDED &&
            dbStatus.fulfillmentSyncSkipReason != ShopifyFulfillmentSyncSkipReason.ORDER_ALREADY_SHIPPED
        val tags = BrandOrderFulfillmentSyncTagResolver.resolve(
            shippingCostSyncEnabled = true,
            state = dbMatch.brand_order.state,
            shopifyOrderCanceled = dbPosOrder.cancelledAt != null,
            status = dbStatus.fulfillmentSyncStatus,
            skipReason = dbStatus.fulfillmentSyncSkipReason,
            hasShipments = hasShipments,
        )
        return if (oldRuleWouldTag && tags?.syncFailed == false) Action.REMOVE_SYNC_FAILED_TAG else null
    }

    fun apply(
        session: WriteSession,
        dbMatch: DbFaireBrandOrderMatch,
        dbStatus: DbBrandOrderFulfillmentSyncStatus,
        action: Action,
    ) {
        when (action) {
            Action.MARK_SHIPPING_COST_NEEDED -> {
                dbStatus.fulfillmentSyncSkipReason = ShopifyFulfillmentSyncSkipReason.SHIPPING_COST_NEEDED
                session.update(dbStatus)
            }
            Action.REMOVE_SYNC_FAILED_TAG -> jobPublisher.publish(
                RecalculateBrandFulfillmentSyncTagJob(dbMatch.brand_link.token, dbMatch.id),
            )
        }
    }

    internal fun eligible(session: ReadSession, dbMatch: DbFaireBrandOrderMatch): Boolean {
        val dbOrder = dbMatch.brand_order
        val dbLink = dbMatch.brand_link
        val dbPosOrder = dbMatch.pos_order ?: return false
        return dbOrder.state != FaireBrandOrderExternalState.CANCELED &&
            dbOrder.state != FaireBrandOrderExternalState.DELIVERED &&
            dbPosOrder.cancelledAt == null &&
            dbLink.push_orders && dbLink.pos_link.credentialsOrNull() != null &&
            settings.get(dbLink.faire_brand.token, ShopIntegrationSetting.ENABLE_SHOPIFY_SHIPPING_COST_SYNC_261014) &&
            syncChecker.isIntegrationToFaireSyncEnabled(session, dbPosOrder.pos_link_id)
    }
}
