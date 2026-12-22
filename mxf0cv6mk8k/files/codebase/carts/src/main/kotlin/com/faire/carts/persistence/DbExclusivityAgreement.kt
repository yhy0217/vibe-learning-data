package com.faire.carts.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.exclusivity.ExclusivityAgreementEvent
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.ExclusivityAgreement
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
@Entity(name = "exclusivity_agreements")
@Table(name = "exclusivity_agreements")
@TagProductArea(ProductArea.CART)
class DbExclusivityAgreement internal constructor() :
    DbExposedEntity<EXCLUSIVITY_AGREEMENT>,
    DbReplicatedEntity<ExclusivityAgreementEvent> {
    @Transient
    override val id: Id<DbExclusivityAgreement> = Id.of(0L)

    @javax.persistence.Id
    @Column(updatable = false, nullable = false)
    override lateinit var token: Token<EXCLUSIVITY_AGREEMENT>
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    var retailerToken: Token<RETAILER>? = null
        protected set

    @Column(nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var state: ExclusivityAgreement.State
        protected set

    @Column
    lateinit var startAt: DateTime
        protected set

    @Column
    lateinit var endAt: DateTime
        protected set

    @Column
    lateinit var applicableGeoIndex: String
        protected set

    @Column
    var resolution: Int = 0
        protected set

    @Column
    var layers: Int = 0
        protected set

    override fun sync(event: ExclusivityAgreementEvent) {
        this.token = event.token
        this.sourceVersion = event.version
        this.retailerToken = event.retailerToken
        this.brandToken = event.brandToken
        this.state = event.state
        this.startAt = event.startAt
        this.endAt = event.endAt
        this.applicableGeoIndex = event.applicableGeoIndex
        this.resolution = event.resolution
        this.layers = event.layers
    }

    override fun initialize(session: WriteSession, event: ExclusivityAgreementEvent) = Unit
}
