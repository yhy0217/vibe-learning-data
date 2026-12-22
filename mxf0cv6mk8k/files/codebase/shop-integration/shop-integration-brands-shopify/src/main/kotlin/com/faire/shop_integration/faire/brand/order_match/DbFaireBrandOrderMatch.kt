package com.faire.shop_integration.faire.brand.order_match

import com.faire.common.toDateTime
import com.faire.core.state_machine.StateTransition.Result
import com.faire.core.time.Clock
import com.faire.persistence.DbEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.client.ApiFailureReason.BUSINESS_LOGIC_OTHER
import com.faire.shop_integration.faire.brand.DbFaireBrandOrder
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.shop_integration.syncpos.common.persistence.DbPosDraftOrder
import com.faire.shop_integration.syncpos.common.persistence.DbPosOrder
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.time.Instant
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.GeneratedValue
import javax.persistence.GenerationType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.OneToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

/**
 * Describes how Faire BrandOrders are matched to external orders for a given pos link.
 * Specifically manages the lifecycle and stages of the sync (it's business logic!)
 */
@LoggedEntity
@Suppress("EntityClassMustHaveVersionOrBeImmutable")
@Entity
@Table(name = "brand_order_matches")
@YawnEntity
internal class DbFaireBrandOrderMatch : DbEntity, DbTimestampedEntity() {

    @javax.persistence.Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    override lateinit var id: Id<DbFaireBrandOrderMatch>

    @Column
    @Version
    protected var version: Long = 0

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(nullable = false)
    lateinit var brand_link: DbBrandLink
        protected set

    // * Faire side of the match
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(nullable = false)
    lateinit var brand_order: DbFaireBrandOrder
        protected set

    // * The integration side of the match. Set when a match with an order is made.
    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(nullable = true)
    var pos_order: DbPosOrder? = null
        protected set(value) {
            require(posDraftOrder == null)
            field = value
        }

    // * The integration side of the match. Set when a match with a draft order is made.
    @OneToOne(fetch = FetchType.LAZY)
    @JoinColumn(nullable = true)
    var posDraftOrder: DbPosDraftOrder? = null
        protected set(value) {
            require(pos_order == null)
            field = value
        }

    @Column(length = 64, nullable = false)
    @Enumerated(EnumType.STRING)
    var sync_state: SyncState = SyncState.START
        set(value) {
            val transition = BrandOrderMatchSyncStateMachine.checkTransition(this, value)
            check(transition.result !is Result.Invalid) {
                "Invalid transition for ${brand_order.token} $sync_state -> $value"
            }
            field = value
        }

    // * Loosely maps to values of [ApiFailureReason]
    @Column(length = 1024)
    var failure_reason: String? = null
        protected set

    @Column(length = 1024)
    var failure_message: String? = null
        protected set(value) {
            field = value?.take(1024)
        }

    @Column
    var failed_at: Instant? = null
        protected set

    @Column
    var remaining_retries: Int = 0
        protected set

    // Set the first time the order is synced to the integration, can only happen once
    @Column
    var first_synced_to_integration_at: Instant? = null
        protected set

    // Set whenever the order is synced to the integration, can happen multiple times
    @Column
    var last_synced_to_integration_at: Instant? = null
        protected set

    @Column
    var manual_push_requested_at: Instant? = null
        protected set

    /**
     * reserved for manual intervention
     */
    fun setManualPush(now: Instant, remainingRetries: Int) {
        manual_push_requested_at = now
        remaining_retries = remainingRetries

        if (sync_state == SyncState.CANCELLED) {
            sync_state = SyncState.START
        }
    }

    fun cancelManualPush() {
        manual_push_requested_at = null
        remaining_retries = 0
    }

    /**
     * See [BrandOrderMatchSyncStateMachine] for more details
     */
    enum class SyncState {
        START,
        NOT_READY_FOR_CREATE,
        CANCELLED,
        READY_FOR_CREATE,
        PRE_SEND,
        CREATE_MAYBE_FAILED,
        CREATE_FAILED,
        CREATE_SUCCEEDED,
        CREATE_PERSISTED,
        FULFILLMENT_PERSISTED,
        FULFILLMENT_FAILED,
        CANCELLATION_PERSISTED_ON_INTEGRATION_AND_FAIRE,
        CANCELLATION_FAILED_ON_FAIRE,
        CANCELLATION_FAILED_ON_SHOPIFY,
    }

    @Transient
    val syncStateManager = SyncStateManager()

    /**
     * Contain the State Management
     *
     * The correct sequence for code in these methods is:
     *    1) clear/set failure
     *    2) set field values
     *    3) set state
     *
     *  The validation code is tied to that order.
     */
    @Singleton
    inner class SyncStateManager @Inject internal constructor() {
        fun cancel() {
            clearFailure()
            sync_state = SyncState.CANCELLED
        }

        fun notReadyForCreate(
            failureMessage: String,
            now: Instant,
        ) {
            setFailure(null, failureMessage, now)
            sync_state = SyncState.NOT_READY_FOR_CREATE
        }

        fun readyForCreate() {
            clearFailure()
            sync_state = SyncState.READY_FOR_CREATE
        }

        fun preSend(now: Instant) {
            setFailure(BUSINESS_LOGIC_OTHER, "precautionary failure before send; temporary state", now)
            sync_state = SyncState.PRE_SEND
        }

        fun createMaybeFailed(
            failureReason: ApiFailureReason,
            failureMessage: String?,
            now: Instant,
        ) {
            setFailure(failureReason, failureMessage, now)
            remaining_retries -= 1
            sync_state = SyncState.CREATE_MAYBE_FAILED
        }

        /**
         * Should inherit failure reasons from the unsure error state before, either:
         * [createMaybeFailed] or [preSend]
         */
        fun createFailed() {
            sync_state = SyncState.CREATE_FAILED
        }

        fun createSucceeded(now: Instant) {
            clearFailure()
            if (first_synced_to_integration_at == null) {
                first_synced_to_integration_at = now
            }
            last_synced_to_integration_at = now
            sync_state = SyncState.CREATE_SUCCEEDED
        }

        fun posOrderCreatePersisted(dbPosOrder: DbPosOrder) {
            clearFailure()
            pos_order = dbPosOrder
            remaining_retries = 0
            sync_state = SyncState.CREATE_PERSISTED
        }

        fun posDraftOrderCreatePersisted(dbPosDraftOrder: DbPosDraftOrder) {
            clearFailure()
            posDraftOrder = dbPosDraftOrder
            remaining_retries = 0
            sync_state = SyncState.CREATE_PERSISTED
        }

        fun fulfillmentPersisted() {
            sync_state = SyncState.FULFILLMENT_PERSISTED
        }

        fun fulfillmentFailed() {
            sync_state = SyncState.FULFILLMENT_FAILED
        }

        fun cancellationPersistedOnIntegrationAndFaire() {
            if (sync_state != SyncState.CANCELLATION_PERSISTED_ON_INTEGRATION_AND_FAIRE) {
                clearFailure()
                sync_state = SyncState.CANCELLATION_PERSISTED_ON_INTEGRATION_AND_FAIRE
            }
        }

        fun cancellationFailedOnFaire() {
            if (sync_state != SyncState.CANCELLATION_FAILED_ON_FAIRE) {
                sync_state = SyncState.CANCELLATION_FAILED_ON_FAIRE
            }
        }

        fun cancellationFailedOnShopify() {
            if (sync_state != SyncState.CANCELLATION_FAILED_ON_SHOPIFY) {
                sync_state = SyncState.CANCELLATION_FAILED_ON_SHOPIFY
            }
        }

        private fun clearFailure() {
            failure_reason = null
            failure_message = null
            failed_at = null
        }

        private fun setFailure(
            failureReason: ApiFailureReason?,
            failureMessage: String?,
            now: Instant,
        ) {
            failure_reason = failureReason?.name
            failure_message = failureMessage
            failed_at = now
        }
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val clock: Clock,
    ) {
        fun create(
            session: WriteSession,
            dbFaireBrandOrder: DbFaireBrandOrder,
            dbBrandLink: DbBrandLink,
            maxRetries: Int,
        ): DbFaireBrandOrderMatch {
            val dbMatch = DbFaireBrandOrderMatch().apply {
                createdAt = clock.currentInstant().toDateTime()
                updatedAt = clock.currentInstant().toDateTime()
                brand_order = dbFaireBrandOrder
                brand_link = dbBrandLink
                remaining_retries = maxRetries
            }

            session.save(dbMatch)
            return dbMatch
        }
    }

    companion object {
        val TO_BE_CREATED_SYNC_STATES: Set<SyncState> = setOf(
            SyncState.START,
            SyncState.NOT_READY_FOR_CREATE,
            SyncState.READY_FOR_CREATE,
            SyncState.CREATE_FAILED,
        )
    }
}
