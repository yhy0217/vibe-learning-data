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

@TagProductArea(ProductArea.SHIPPING)
@YawnEntity
@Entity(name = "ups_sftp_input_shipments")
@Table(name = "ups_sftp_input_shipments")
class DbUpsSftpInputShipment : DbTimestampedEntity {
    @javax.persistence.Id
    override lateinit var id: Id<DbUpsSftpInputShipment>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(updatable = false)
    lateinit var shipmentToken: Token<SHIPMENT>
        protected set

    @Column
    lateinit var trackingCode: String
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

    fun setSent(time: DateTime) {
        sentAt = time
        state = State.SENT
    }

    private constructor(
        shipmentToken: Token<SHIPMENT>,
        trackingCode: String,
        state: State,
        dueAt: DateTime,
    ) : super() {
        id = Id.generate()
        this.shipmentToken = shipmentToken
        this.trackingCode = trackingCode.normalizeForTrackingCodeLookup()
        this.state = state
        this.dueAt = dueAt
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            shipmentToken: Token<SHIPMENT>,
            trackingCode: String,
            dueAt: DateTime,
            state: State = State.PENDING,
        ): DbUpsSftpInputShipment {
            return session.save(
                DbUpsSftpInputShipment(
                    shipmentToken = shipmentToken,
                    trackingCode = trackingCode,
                    state = state,
                    dueAt = dueAt,
                ),
            )
        }
    }

    enum class State {
        PENDING,
        SENT,
    }
}
