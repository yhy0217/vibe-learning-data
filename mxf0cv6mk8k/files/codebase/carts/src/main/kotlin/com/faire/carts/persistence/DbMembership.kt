package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.MEMBERSHIP
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.DbReplicatedEntity
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializablePrimaryKey
import com.faire.persistence.WriteSession
import com.faire.proto.data.Membership
import com.faire.proto.data.MembershipBenefit
import com.faire.retailers.MembershipEvent
import com.faire.retailers.insider.LeanMembership
import com.faire.yawn.YawnEntity
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.IdClass
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@YawnEntity
@Entity
@Table(name = "memberships")
@IdClass(DbMembership.PrimaryKey::class)
internal class DbMembership internal constructor() :
    DbExposedEntity<MEMBERSHIP>,
    DbReplicatedEntity<MembershipEvent> {
    @Embeddable
    internal class PrimaryKey : SerializablePrimaryKey<DbMembership> {
        @Column(name = "token")
        private lateinit var token: Token<MEMBERSHIP>
    }

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<MEMBERSHIP>
        protected set

    @Transient
    override val id: Id<DbMembership> = Id.of(0)

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var type: Membership.Type
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var state: Membership.State

    @Column(nullable = false)
    lateinit var currentPeriodStartAt: DateTime

    @Column(nullable = false)
    lateinit var currentPeriodEndAt: DateTime

    @Column(name = "retailer_token", nullable = false, updatable = false)
    lateinit var retailerToken: Token<RETAILER>

    @Column(nullable = false)
    var active: Boolean = false

    @Column
    @Enumerated(EnumType.STRING)
    var localFreeShippingType: MembershipBenefit.LocalFreeShippingType? = null

    @Column
    @Enumerated(EnumType.STRING)
    var xbFreeShippingType: MembershipBenefit.XBFreeShippingType? = null
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var freeDutyType: MembershipBenefit.FreeDutyType? = null
        protected set

    @Column(nullable = false)
    var discountBps: Long = 0L
        protected set

    @Column(nullable = false)
    var membershipVersion: Long = 0
        protected set

    @Column
    lateinit var createdAt: DateTime
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    var channel: Membership.Channel? = null
        protected set

    fun toMembershipBenefit(): MembershipBenefit {
        return MembershipBenefit(
            localFreeShippingType = localFreeShippingType,
            xbFreeShippingType = xbFreeShippingType,
            freeDutyType = freeDutyType,
            discountBps = discountBps,
        )
    }

    fun toLeanMembership(): LeanMembership {
        return LeanMembership(
            token = token,
            state = state,
            active = active,
            type = type,
            membershipVersion = membershipVersion,
            currentPeriodStartAt = currentPeriodStartAt.millis,
            currentPeriodEndAt = currentPeriodEndAt.millis,
            membershipBenefit = toMembershipBenefit(),
            createdAt = createdAt.millis,
        )
    }

    override fun sync(event: MembershipEvent) {
        token = event.token
        type = event.type
        state = event.state
        membershipVersion = event.membershipVersion
        currentPeriodStartAt = event.currentPeriodStartAt
        currentPeriodEndAt = event.currentPeriodEndAt
        active = event.active
        localFreeShippingType = event.localFreeShippingType
        xbFreeShippingType = event.xbFreeShippingType
        freeDutyType = event.freeDutyType
        discountBps = event.discountBps
        retailerToken = event.retailerToken!!
        createdAt = event.createdAt ?: event.currentPeriodStartAt
        channel = event.channel
    }

    override fun initialize(session: WriteSession, event: MembershipEvent) = Unit
}
