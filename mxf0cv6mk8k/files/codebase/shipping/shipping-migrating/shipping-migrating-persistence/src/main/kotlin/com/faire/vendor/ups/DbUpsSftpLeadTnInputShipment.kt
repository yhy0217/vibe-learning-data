package com.faire.vendor.ups

import com.faire.common.Token
import com.faire.common.TokenType.SHIPMENT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.shipments.normalizeForTrackingCodeLookup
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Version

/**
 * Queue table for the UPS SFTP lead tracking number (multi-parcel) flow.
 *
 * Values entered into the table will later be written as a CSV to UPS's SFTP service by a matching InputJob.
 * Populated by [com.faire.shipments.jobs.ups.PrepareUpsLeadTrackingNumRequestJob], triggered from
 * [BrandOrderShipmentListener.onBrandOrderShippedWaitingOnCarrierData].
 * UPS later responds with a CSV containing child→lead tracking number mapping, which is used
 * to identify multi-parcel shipments.
 *
 * Mirrors [DbUpsSftpInputShipment] but scoped to a separate SFTP directory (LeadTN) that accepts
 * a tracking-code-only CSV.
 */
@TagProductArea(ProductArea.SHIPPING)
@YawnEntity
@Entity(name = "ups_sftp_lead_tn_input_shipments")
@Table(name = "ups_sftp_lead_tn_input_shipments")
class DbUpsSftpLeadTnInputShipment : DbTimestampedEntity {
    @javax.persistence.Id
    override lateinit var id: Id<DbUpsSftpLeadTnInputShipment>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    lateinit var trackingCode: String
        protected set

    @Column
    var shipmentToken: Token<SHIPMENT>? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var state: State
        protected set

    @Column
    lateinit var dueAt: DateTime
        protected set

    @Column
    var sentAt: DateTime? = null
        protected set

    @Column
    var isRetry: Boolean = false
        protected set

    fun setSent(time: DateTime) {
        sentAt = time
        state = State.SENT
    }

    fun setSkipped() {
        state = State.SKIPPED
    }

    fun setExpired() {
        state = State.EXPIRED
    }

    private constructor(
        trackingCode: String,
        shipmentToken: Token<SHIPMENT>?,
        state: State,
        dueAt: DateTime,
        isRetry: Boolean,
    ) : super() {
        id = Id.generate()
        this.trackingCode = trackingCode.normalizeForTrackingCodeLookup()
        this.shipmentToken = shipmentToken
        this.state = state
        this.dueAt = dueAt
        this.isRetry = isRetry
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            trackingCode: String,
            dueAt: DateTime,
            shipmentToken: Token<SHIPMENT>? = null,
            state: State = State.PENDING,
            isRetry: Boolean = false,
        ): DbUpsSftpLeadTnInputShipment {
            return session.save(
                DbUpsSftpLeadTnInputShipment(
                    trackingCode = trackingCode,
                    shipmentToken = shipmentToken,
                    state = state,
                    dueAt = dueAt,
                    isRetry = isRetry,
                ),
            )
        }
    }

    enum class State {
        PENDING,
        SENT,
        SKIPPED,
        EXPIRED,
    }
}
