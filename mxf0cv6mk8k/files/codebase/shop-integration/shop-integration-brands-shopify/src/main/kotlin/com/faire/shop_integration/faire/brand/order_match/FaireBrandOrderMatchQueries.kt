package com.faire.shop_integration.faire.brand.order_match

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.persistence.EntityQueries
import com.faire.persistence.Id
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria
import com.faire.proto.data.BrandOrder
import com.faire.shop_integration.PosOrderCancelReason
import com.faire.shop_integration.RetailerPosTypeEnum.RetailerPosType
import com.faire.shop_integration.faire.brand.DbFaireBrandOrder
import com.faire.shop_integration.faire.brand.DbFaireBrandOrderTable
import com.faire.shop_integration.faire.brand.FaireBrandOrderExternalState.CANCELED
import com.faire.shop_integration.faire.brand.order_match.DbFaireBrandOrderMatch.SyncState
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosDraftOrder
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosOrder
import com.faire.yawn.Yawn
import com.faire.yawn.criteria.builder.EntityYawnQueryBuilder
import com.faire.yawn.project.YawnProjection
import com.faire.yawn.query.YawnQueryOrder
import java.time.Instant

private val TERMINAL_CANCELLATION_SYNC_STATES = setOf(
    SyncState.CANCELLATION_FAILED_ON_FAIRE,
    SyncState.CANCELLATION_FAILED_ON_SHOPIFY,
    SyncState.CANCELLATION_PERSISTED_ON_INTEGRATION_AND_FAIRE,
)

internal object FaireBrandOrderMatchQueries : EntityQueries<DbFaireBrandOrderMatch>(
    DbFaireBrandOrderMatch::class.java,
) {
    fun singleOrNullByBrandOrderId(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        brandOrderId: Id<DbFaireBrandOrder>,
    ): DbFaireBrandOrderMatch? {
        return session.createYawnCriteria(DbFaireBrandOrderMatchTable) { orderMatch ->
            addEq(orderMatch.brand_link.foreignKey, brandLinkId)
            addEq(orderMatch.brand_order.foreignKey, brandOrderId)
        }.uniqueResult()
    }

    fun findLinkedToPosOrderByBrandOrderId(
        session: ReadSession,
        brandOrderId: Id<DbFaireBrandOrder>,
    ): List<DbFaireBrandOrderMatch> {
        return session.createYawnCriteria(DbFaireBrandOrderMatchTable) { orderMatch ->
            addEq(orderMatch.brand_order.foreignKey, brandOrderId)
            addIsNotNull(orderMatch.pos_order.foreignKey)
        }.list()
    }

    fun singleOrNullByPosOrder(
        session: ReadSession,
        posOrder: DbPosOrder,
    ): DbFaireBrandOrderMatch? {
        return session.createYawnCriteria(DbFaireBrandOrderMatchTable) { orderMatch ->
            addEq(orderMatch.pos_order.foreignKey, posOrder.id)
        }.uniqueResult()
    }

    fun singleOrNullByPosOrderExternalId(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        posOrderExternalId: String,
    ): DbFaireBrandOrderMatch? {
        return session.createYawnCriteria(DbFaireBrandOrderMatchTable) { orderMatch ->
            val brandLink = join(orderMatch.brand_link)
            addEq(brandLink.id, brandLinkId)
            val posOrder = join(orderMatch.pos_order)
            addEq(posOrder.external_id, posOrderExternalId)
        }.uniqueResult()
    }

    fun findIdByPosOrderId(
        session: ReadSession,
        posOrderId: Id<DbPosOrder>,
    ): Id<DbFaireBrandOrderMatch>? {
        return session.createYawnProjectedCriteria(DbFaireBrandOrderMatchTable) { orderMatch ->
            addEq(orderMatch.pos_order.foreignKey, posOrderId)
            project(orderMatch.id)
        }.uniqueResult()
    }

    fun singleOrNullByPosDraftOrder(
        session: ReadSession,
        posDraftOrder: DbPosDraftOrder,
    ): DbFaireBrandOrderMatch? {
        return session.createYawnCriteria(DbFaireBrandOrderMatchTable) { orderMatch ->
            addEq(orderMatch.posDraftOrder.foreignKey, posDraftOrder.id)
        }.uniqueResult()
    }

    fun findByBrandOrderTokens(
        session: ReadSession,
        tokens: List<Token<BRAND_ORDER>>,
        brandLinkId: Id<DbBrandLink>,
    ): List<DbFaireBrandOrderMatch> {
        return session.createYawnCriteria(DbFaireBrandOrderMatchTable) { orderMatch ->
            val brandOrders = join(orderMatch.brand_order)
            addIn(brandOrders.token, tokens)
            addEq(orderMatch.brand_link.foreignKey, brandLinkId)
        }.list()
    }

    fun findOrderMatchesForManualPush(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        posType: RetailerPosType,
    ): Set<DbFaireBrandOrderMatch> {
        return buildOrderMatchCriteriaForManualPush(session, posType)
            .applyFilter { orderMatch -> addEq(orderMatch.brand_link.foreignKey, brandLinkId) }
            .setBatched(batchSize = 500, orders = listOf { YawnQueryOrder.asc(id) })
    }

    private fun buildOrderMatchCriteriaForManualPush(
        session: ReadSession,
        posType: RetailerPosType,
    ): EntityYawnQueryBuilder<DbFaireBrandOrderMatch, DbFaireBrandOrderMatchTableDefType> {
        return buildOrderMatchCriteriaForPush(session, posType)
            .applyFilter { orderMatch ->
                addIsNotNull(orderMatch.manual_push_requested_at)
                addEq(orderMatch.sync_state, SyncState.READY_FOR_CREATE)
            }
    }

    private fun buildOrderMatchCriteriaForPush(
        session: ReadSession,
        posType: RetailerPosType,
    ): EntityYawnQueryBuilder<DbFaireBrandOrderMatch, DbFaireBrandOrderMatchTableDefType> {
        return session.createYawnCriteria(DbFaireBrandOrderMatchTable) { orderMatch ->
            val brandLinks = join(orderMatch.brand_link)
            val posLinks = join(brandLinks.pos_link)
            addEq(posLinks.posType, posType)
            addIsNull(orderMatch.pos_order.foreignKey) // Unlinked
            addGt(orderMatch.remaining_retries, 0)
        }
    }

    fun listOrderMatchesForAutoPush(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        processingAtDateThreshold: Instant,
    ): List<DbFaireBrandOrderMatch> {
        return autoPushCriteria(session, brandLinkId, processingAtDateThreshold)
            .list()
    }

    fun findOrderMatchForAutoPush(
        session: ReadSession,
        orderMatchId: Id<DbFaireBrandOrderMatch>,
        brandLinkId: Id<DbBrandLink>,
        processingAtDateThreshold: Instant,
    ): DbFaireBrandOrderMatch? {
        return autoPushCriteria(session, brandLinkId, processingAtDateThreshold)
            .applyFilter { orderMatch -> addEq(orderMatch.id, orderMatchId) }
            .uniqueResult()
    }

    private fun autoPushCriteria(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        processingAtDateThreshold: Instant,
    ): EntityYawnQueryBuilder<DbFaireBrandOrderMatch, DbFaireBrandOrderMatchTableDefType> {
        // Note that this is very brittle and if you make a change here you might need to change
        // BrandOrderMatchDetailsService.computeSyncStateFromBrandOrder
        return session.createYawnCriteria(DbFaireBrandOrderMatchTable) { orderMatch ->
            val brandOrders = join(orderMatch.brand_order)
            val brandLinks = join(orderMatch.brand_link)
            val posLinks = join(brandLinks.pos_link)
            addEq(orderMatch.brand_link.foreignKey, brandLinkId)
            addGt(orderMatch.remaining_retries, 0)
            addIn(orderMatch.sync_state, DbFaireBrandOrderMatch.TO_BE_CREATED_SYNC_STATES)
            addIsNull(orderMatch.pos_order.foreignKey) // Unlinked
            addIsNull(orderMatch.manual_push_requested_at)
            addGt(brandOrders.processing_at, brandLinks.push_orders_enabled_at)
            addGt(brandOrders.processing_at, posLinks.linkedAt)
            addGe(brandOrders.processing_at, processingAtDateThreshold)
        }
    }

    fun findOrderMatchesForFulfillmentPush(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        orderMatchIds: List<Id<DbFaireBrandOrderMatch>>,
        isManualSync: Boolean,
    ): List<DbFaireBrandOrderMatch> {
        return fulfillmentPushCriteria(session, brandLinkId, isManualSync)
            .applyFilter { orderMatch ->
                if (orderMatchIds.isNotEmpty()) {
                    addIn(orderMatch.id, orderMatchIds)
                }
            }
            .list()
    }

    fun findOrderMatchForFulfillmentPush(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        brandOrderMatchId: Id<DbFaireBrandOrderMatch>,
        isManualSync: Boolean,
    ): DbFaireBrandOrderMatch? {
        return fulfillmentPushCriteria(session, brandLinkId, isManualSync)
            .applyFilter { orderMatch -> addEq(orderMatch.id, brandOrderMatchId) }
            .uniqueResult()
    }

    private fun fulfillmentPushCriteria(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        isManualSync: Boolean,
    ): EntityYawnQueryBuilder<DbFaireBrandOrderMatch, DbFaireBrandOrderMatchTableDefType> {
        return session.createYawnCriteria(DbFaireBrandOrderMatchTable) { orderMatch ->
            val brandOrders = join(orderMatch.brand_order)
            val brandLinks = join(orderMatch.brand_link)
            val posLinks = join(brandLinks.pos_link)
            addEq(orderMatch.brand_link.foreignKey, brandLinkId)
            addEq(orderMatch.sync_state, SyncState.CREATE_PERSISTED)
            addIn(brandOrders.state, DbFaireBrandOrder.SHIPPED_EXTERNAL_STATES)
            addIsNotNull(orderMatch.pos_order.foreignKey)
            if (isManualSync) {
                // We don't want to sync fulfillments for orders that were pushed manually before the integration was linked
                addGt(orderMatch.manual_push_requested_at, posLinks.linkedAt)
            } else {
                // We don't want to auto-sync fulfillments for orders that were placed before the integration was linked
                addGt(brandOrders.processing_at, posLinks.linkedAt)
            }
        }
    }

    fun findCancelOrderDataForFaireToShopifyCancellationSync(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        orderMatchIds: List<Id<DbFaireBrandOrderMatch>>,
        salesChannelLinkedAtThreshold: Instant?,
        processingAtThreshold: Instant,
        isManualSync: Boolean,
    ): List<FaireToShopifyCancelOrderData> {
        return session.createYawnProjectedCriteria(DbFaireBrandOrderMatchTable) { orderMatch ->
            val brandOrders = join(orderMatch.brand_order)
            val posOrders = join(orderMatch.pos_order)
            addEq(orderMatch.brand_link.foreignKey, brandLinkId)
            addEq(orderMatch.sync_state, SyncState.CREATE_PERSISTED)
            addEq(brandOrders.state, CANCELED)
            if (orderMatchIds.isNotEmpty()) {
                addIn(orderMatch.id, orderMatchIds)
            }
            if (isManualSync) {
                if (salesChannelLinkedAtThreshold != null) {
                    addGe(orderMatch.manual_push_requested_at, salesChannelLinkedAtThreshold)
                }
                addGe(brandOrders.processing_at, processingAtThreshold)
            } else {
                addGe(
                    brandOrders.processing_at,
                    listOfNotNull(salesChannelLinkedAtThreshold, processingAtThreshold).max(),
                )
            }
            project(
                FaireBrandOrderMatchQueries_FaireToShopifyCancelOrderDataProjection.create(
                    id = orderMatch.id,
                    posOrderExternalId = posOrders.external_id,
                    cancelReason = brandOrders.cancelReason,
                ),
            )
        }.list()
    }

    fun findCancelOrderDataForShopifyToFaireCancellationSync(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        cancelledAtThreshold: Instant,
        orderMatchId: Id<DbFaireBrandOrderMatch>?,
    ): List<ShopifyToFaireCancelOrderData> {
        return session.createYawnProjectedCriteria(DbFaireBrandOrderMatchTable) { orderMatch ->
            val brandOrders = join(orderMatch.brand_order)
            val posOrders = join(orderMatch.pos_order)
            addEq(orderMatch.brand_link.foreignKey, brandLinkId)
            if (orderMatchId != null) {
                addEq(orderMatch.id, orderMatchId)
            }
            addNotIn(orderMatch.sync_state, TERMINAL_CANCELLATION_SYNC_STATES)
            val cancelReason = addIsNotNull(posOrders.cancelReason)
            addGe(posOrders.cancelledAt, cancelledAtThreshold)
            project(
                FaireBrandOrderMatchQueries_ShopifyToFaireCancelOrderDataProjection.create(
                    id = orderMatch.id,
                    brandOrderToken = brandOrders.token,
                    cancelReason = cancelReason,
                ),
            )
        }.list()
    }

    fun listOrderMatchesForManualPush(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
    ): List<DbFaireBrandOrderMatch> {
        return listOrderMatchesForManualPushBaseQuery(session, brandLinkId)
            .applyFilter { orderMatch ->
                addIsNull(orderMatch.pos_order.foreignKey) // Unlinked
                addGt(orderMatch.remaining_retries, 0)
                addEq(orderMatch.sync_state, SyncState.READY_FOR_CREATE)
            }
            .list()
    }

    private fun listOrderMatchesForManualPushBaseQuery(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
    ): EntityYawnQueryBuilder<DbFaireBrandOrderMatch, DbFaireBrandOrderMatchTableDefType> {
        return session.createYawnCriteria(DbFaireBrandOrderMatchTable) { orderMatch ->
            addEq(orderMatch.brand_link.foreignKey, brandLinkId)
            addIsNotNull(orderMatch.manual_push_requested_at)
        }
    }

    fun singleOrNullByBrandOrderToken(
        session: ReadSession,
        posLinkId: Id<DbPosLink>,
        brandOrderToken: Token<BRAND_ORDER>,
    ): DbFaireBrandOrderMatch? {
        return session.createYawnCriteria(DbFaireBrandOrderMatchTable) { orderMatch ->
            val brandOrders = join(orderMatch.brand_order)
            val brandLinks = join(orderMatch.brand_link)
            addEq(brandLinks.pos_link.foreignKey, posLinkId)
            addEq(brandOrders.token, brandOrderToken)
        }.uniqueResult()
    }

    /**
     * by pos_link for use in the pos system
     */
    fun findPreSendOrMaybeFailedBeforeFailThreshold(
        session: ReadSession,
        posLinkId: Id<DbPosLink>,
        failThreshold: Instant,
    ): List<DbFaireBrandOrderMatch> {
        return session.createYawnCriteria(DbFaireBrandOrderMatchTable) { orderMatch ->
            val brandLinks = join(orderMatch.brand_link)
            addEq(brandLinks.pos_link.foreignKey, posLinkId)
            addIn(orderMatch.sync_state, listOf(SyncState.PRE_SEND, SyncState.CREATE_MAYBE_FAILED))
            addLe(orderMatch.failed_at, failThreshold)
        }.list()
    }

    fun listOrdersMissingMatches(
        session: ReadSession,
        brandToken: Token<BRAND>,
        updatedAfter: Instant,
    ): List<Id<DbFaireBrandOrder>> {
        val brandOrderIdsWithMatches = Yawn.createProjectedDetachedCriteria(DbFaireBrandOrderMatchTable) { orderMatch ->
            val brandLinks = join(orderMatch.brand_link)
            val faireBrands = join(brandLinks.faire_brand)
            addEq(faireBrands.token, brandToken)
            project(orderMatch.brand_order.foreignKey)
        }
        return session.createYawnProjectedCriteria(DbFaireBrandOrderTable) { orders ->
            addEq(orders.brand_token, brandToken)
            addGt(orders.faire_updated_at, updatedAfter)
            addNotIn(orders.id, brandOrderIdsWithMatches)
            project(orders.id)
        }.list()
    }

    /**
     * Finds [DbFaireBrandOrderMatch]es corresponding to [brandLinkToken] which contain [faireOptionTokens] and are in
     * [SyncState.NOT_READY_FOR_CREATE] and eligible for being pushed.
     */
    fun findUnsyncedMatchesByFaireOptionTokens(
        session: ReadSession,
        brandLinkId: Id<DbBrandLink>,
        faireOptionTokens: List<Token<PRODUCT_OPTION>>,
    ): List<DbFaireBrandOrderMatch> {
        return session.createYawnCriteria(DbFaireBrandOrderMatchTable) { orderMatch ->
            val brandOrders = join(orderMatch.brand_order)
            val items = join(brandOrders.items)
            val brandProductOptions = join(items.brand_product_option)
            val brandLinks = join(orderMatch.brand_link)
            addEq(brandLinks.id, brandLinkId)
            addEq(orderMatch.sync_state, SyncState.NOT_READY_FOR_CREATE)
            addIsNull(orderMatch.pos_order.foreignKey)
            addIsNull(orderMatch.manual_push_requested_at)
            addIn(brandProductOptions.token, faireOptionTokens)
            addGt(brandOrders.processing_at, brandLinks.push_orders_enabled_at)
        }.list()
    }

    fun findByBrandLinkToken(
        session: ReadSession,
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
    ): List<DbFaireBrandOrderMatch> {
        return session.createYawnCriteria(DbFaireBrandOrderMatchTable) { orderMatch ->
            val brandLinks = join(orderMatch.brand_link)
            addEq(brandLinks.token, brandLinkToken)
        }.listBatched(
            batchSize = 500,
            orders = listOf { YawnQueryOrder.asc(id) },
        )
    }

    /**
     *  Used for syncing order cancellations from Faire to Shopify
     */
    @YawnProjection
    data class FaireToShopifyCancelOrderData(
        val id: Id<DbFaireBrandOrderMatch>,
        val posOrderExternalId: String,
        val cancelReason: BrandOrder.CancelReason?,
    )

    /**
     *  Used for syncing order cancellations from Shopify to Faire
     */
    @YawnProjection
    data class ShopifyToFaireCancelOrderData(
        val id: Id<DbFaireBrandOrderMatch>,
        val brandOrderToken: Token<BRAND_ORDER>,
        val cancelReason: PosOrderCancelReason,
    )
}
