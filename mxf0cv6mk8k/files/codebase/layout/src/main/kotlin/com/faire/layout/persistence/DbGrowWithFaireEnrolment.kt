package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType
import com.faire.core.event.DbReplicatedEntity
import com.faire.orders.events.GrowWithFaireEnrolmentEvent
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "grow_with_faire_enrolment")
internal class DbGrowWithFaireEnrolment :
    DbTimestampedEntity(),
    DbExposedEntity<TokenType.GROW_WITH_FAIRE_ENROLMENT>,
    DbReplicatedEntity<GrowWithFaireEnrolmentEvent> {

    @Transient
    override val id: Id<DbGrowWithFaireEnrolment> = Id.of(0)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<TokenType.GROW_WITH_FAIRE_ENROLMENT>
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column(updatable = false, nullable = false)
    lateinit var retailerToken: Token<TokenType.RETAILER>
        protected set

    @Column(nullable = false)
    var active: Boolean = false

    @Column(nullable = false)
    var targetSpendMinor: Long = 0
        protected set

    @Column(nullable = false)
    var currentSpendMinor: Long = 0
        protected set

    @Column(nullable = false)
    lateinit var periodStart: DateTime
        protected set

    @Column(nullable = false)
    lateinit var periodEnd: DateTime
        protected set

    @Column(nullable = false)
    lateinit var enrolledAt: DateTime
        protected set

    @Column(nullable = true)
    var lastTipSeen: String? = null

    override fun initialize(session: WriteSession, event: GrowWithFaireEnrolmentEvent) {
        token = event.token
    }

    override fun sync(event: GrowWithFaireEnrolmentEvent) {
        sourceVersion = event.version
        retailerToken = event.retailerToken
        active = event.active
        targetSpendMinor = event.targetSpendMinor
        currentSpendMinor = event.currentSpendMinor
        periodStart = event.periodStart
        periodEnd = event.periodEnd
        enrolledAt = event.enrolledAt
        lastTipSeen = event.lastTipSeen
    }
}
