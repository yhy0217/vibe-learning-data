package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ORDER
import com.faire.common.TokenType.PAYMENT
import com.faire.common.TokenType.RETAILER
import com.faire.common.isValidTokenOf
import com.faire.common.toToken
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.payments.PaymentEvent
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.Payment
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@TagProductArea(ProductArea.EXCLUSIVITY)
@Entity
@Table(name = "payments")
internal class DbPayment internal constructor() :
    DbExposedEntity<PAYMENT>,
    DbReplicatedEntity<PaymentEvent> {
    @Transient
    override val id: Id<DbPayment> = Id.of(0L)

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @javax.persistence.Id
    override lateinit var token: Token<PAYMENT>
        protected set

    @Column
    var retailerToken: Token<RETAILER>? = null

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var state: Payment.State

    @Column
    var completedAt: DateTime? = null

    @Column
    var brandOrderToken: Token<BRAND_ORDER>? = null

    override fun sync(event: PaymentEvent) {
        sourceVersion = event.version
        retailerToken = event.retailerToken
        state = event.state
        completedAt = event.completedAt
        brandOrderToken = event.entityToken.takeIf { it.isValidTokenOf(BRAND_ORDER) }?.toToken()
    }

    override fun initialize(session: WriteSession, event: PaymentEvent) {
        this.token = event.token
    }
}
