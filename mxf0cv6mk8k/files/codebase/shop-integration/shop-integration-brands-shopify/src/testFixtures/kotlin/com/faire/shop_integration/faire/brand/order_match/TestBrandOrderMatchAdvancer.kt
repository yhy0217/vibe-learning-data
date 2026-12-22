package com.faire.shop_integration.faire.brand.order_match

import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.toToken
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.createYawnCriteria
import com.faire.shop_integration.PosOrderCancelReason
import com.faire.shop_integration.client.ApiFailureReason.NETWORK_ERROR
import com.faire.shop_integration.exception.EntityNotFoundException
import com.faire.shop_integration.faire.brand.DbFaireBrandOrder.Companion.SHIPPED_EXTERNAL_STATES
import com.faire.shop_integration.faire.brand.FaireBrandOrderExternalState
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosOrder
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class TestBrandOrderMatchAdvancer @Inject internal constructor(
    private val transactor: Transactor,
    private val clock: TestClock,
) {

    /**
     * Normally we don't permit nested `when` because it's confusing, but here it's clearer.
     */
    fun advanceOrderMatchTo(
        finalSyncState: DbFaireBrandOrderMatch.SyncState,
        orderToken: String,
        posLinkId: Id<DbPosLink>,
        posOrderExternalId: String? = null,
    ) {
        transactor.callPrimary { session ->
            val dbOrderMatch = getUniqueFaireBrandOrderMatchByToken(session, orderToken)
            val now = clock.currentInstant()

            while (dbOrderMatch.sync_state != finalSyncState) {
                val syncStateManager = dbOrderMatch.syncStateManager
                when (dbOrderMatch.sync_state) {
                    DbFaireBrandOrderMatch.SyncState.START -> {
                        when {
                            finalSyncState == DbFaireBrandOrderMatch.SyncState.NOT_READY_FOR_CREATE -> syncStateManager.notReadyForCreate(
                                "Could not convert!",
                                now,
                            )
                            finalSyncState == DbFaireBrandOrderMatch.SyncState.CANCELLED -> syncStateManager.cancel()
                            else -> syncStateManager.readyForCreate()
                        }
                    }
                    DbFaireBrandOrderMatch.SyncState.NOT_READY_FOR_CREATE ->
                        throw IllegalStateException("We shouldn't advance down this path to $finalSyncState")
                    DbFaireBrandOrderMatch.SyncState.CANCELLED -> throw IllegalStateException("Dead end!")
                    DbFaireBrandOrderMatch.SyncState.READY_FOR_CREATE -> syncStateManager.preSend(now)
                    DbFaireBrandOrderMatch.SyncState.PRE_SEND -> syncStateManager.createMaybeFailed(NETWORK_ERROR, "failed!", now)
                    DbFaireBrandOrderMatch.SyncState.CREATE_MAYBE_FAILED -> {
                        when {
                            finalSyncState == DbFaireBrandOrderMatch.SyncState.CREATE_FAILED -> syncStateManager.createFailed()
                            else -> syncStateManager.createSucceeded(now)
                        }
                    }
                    DbFaireBrandOrderMatch.SyncState.CREATE_FAILED ->
                        throw IllegalStateException("We shouldn't advance down this path to $finalSyncState")
                    DbFaireBrandOrderMatch.SyncState.CREATE_SUCCEEDED -> {
                        val dbPosOrder = DbPosOrder(
                            posLinkId = posLinkId,
                            externalId = posOrderExternalId ?: "External_${finalSyncState.toOrderId()}",
                            externalCreatedAt = now,
                        ).apply {
                            transientJson = "{}"
                            external_updated_at = now
                        }
                        session.save(dbPosOrder)
                        syncStateManager.posOrderCreatePersisted(dbPosOrder)
                    }
                    DbFaireBrandOrderMatch.SyncState.CREATE_PERSISTED -> {
                        when {
                            finalSyncState == DbFaireBrandOrderMatch.SyncState.FULFILLMENT_PERSISTED -> {
                                dbOrderMatch.maybeSetFaireBrandOrderStateShipped()
                                syncStateManager.fulfillmentPersisted()
                            }
                            finalSyncState == DbFaireBrandOrderMatch.SyncState.FULFILLMENT_FAILED -> {
                                dbOrderMatch.maybeSetFaireBrandOrderStateShipped()
                                syncStateManager.fulfillmentFailed()
                            }
                            finalSyncState == DbFaireBrandOrderMatch.SyncState.CANCELLATION_PERSISTED_ON_INTEGRATION_AND_FAIRE -> {
                                dbOrderMatch.brand_order.state = FaireBrandOrderExternalState.CANCELED
                                syncStateManager.cancellationPersistedOnIntegrationAndFaire()
                            }
                            finalSyncState == DbFaireBrandOrderMatch.SyncState.CANCELLATION_FAILED_ON_FAIRE ->
                                advanceToCancellationFailedOnFaire(session, dbOrderMatch)
                            finalSyncState == DbFaireBrandOrderMatch.SyncState.CANCELLATION_FAILED_ON_SHOPIFY ->
                                advanceToCancellationFailedOnShopify(session, dbOrderMatch)
                            else -> throw IllegalStateException("${dbOrderMatch.sync_state} trying to reach $finalSyncState!")
                        }
                    }
                    DbFaireBrandOrderMatch.SyncState.FULFILLMENT_PERSISTED,
                    -> {
                        when {
                            finalSyncState == DbFaireBrandOrderMatch.SyncState.CANCELLATION_FAILED_ON_FAIRE ->
                                advanceToCancellationFailedOnFaire(session, dbOrderMatch)
                            finalSyncState == DbFaireBrandOrderMatch.SyncState.CANCELLATION_FAILED_ON_SHOPIFY ->
                                advanceToCancellationFailedOnShopify(session, dbOrderMatch)
                            else -> throw IllegalStateException("${dbOrderMatch.sync_state} trying to reach $finalSyncState!")
                        }
                    }
                    DbFaireBrandOrderMatch.SyncState.FULFILLMENT_FAILED,
                    DbFaireBrandOrderMatch.SyncState.CANCELLATION_PERSISTED_ON_INTEGRATION_AND_FAIRE,
                    DbFaireBrandOrderMatch.SyncState.CANCELLATION_FAILED_ON_FAIRE,
                    DbFaireBrandOrderMatch.SyncState.CANCELLATION_FAILED_ON_SHOPIFY,
                    -> throw IllegalStateException("${dbOrderMatch.sync_state} trying to reach $finalSyncState!")
                }
            }
        }
    }

    fun getUniqueFaireBrandOrderMatchByToken(session: WriteSession, orderToken: String): DbFaireBrandOrderMatch {
        return session.createYawnCriteria(DbFaireBrandOrderMatchTable) { matches ->
            val brandOrders = join(matches.brand_order)
            addEq(brandOrders.token, orderToken.toToken<BRAND_ORDER>())
        }.uniqueResult() ?: throw EntityNotFoundException(orderToken)
    }

    private fun advanceToCancellationFailedOnFaire(session: WriteSession, dbOrderMatch: DbFaireBrandOrderMatch) {
        dbOrderMatch.brand_order.state = FaireBrandOrderExternalState.IN_TRANSIT
        dbOrderMatch.pos_order!!.cancelledAt = clock.currentInstant()
        dbOrderMatch.pos_order!!.cancelReason = PosOrderCancelReason.OTHER
        dbOrderMatch.syncStateManager.cancellationFailedOnFaire()
    }

    private fun advanceToCancellationFailedOnShopify(session: WriteSession, dbOrderMatch: DbFaireBrandOrderMatch) {
        dbOrderMatch.brand_order.state = FaireBrandOrderExternalState.CANCELED
        dbOrderMatch.pos_order!!.cancelledAt = clock.currentInstant()
        dbOrderMatch.pos_order!!.cancelReason = PosOrderCancelReason.OTHER
        dbOrderMatch.syncStateManager.cancellationFailedOnShopify()
    }
}

private fun DbFaireBrandOrderMatch.SyncState.toOrderId(): String = "bo_${this.name.lowercase()}"

private fun DbFaireBrandOrderMatch.maybeSetFaireBrandOrderStateShipped() {
    if (brand_order.state !in SHIPPED_EXTERNAL_STATES) {
        brand_order.state = FaireBrandOrderExternalState.IN_TRANSIT
    }
}
