package com.faire.layout.persistence

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.EXCLUSIVITY_AGREEMENT_REQUEST
import com.faire.common.TokenType.RETAILER
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.exclusivity.ExclusivityAgreementRequestEvent
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.data.ExclusivityAgreementRequest
import com.faire.yawn.YawnEntity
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
@Table(name = "exclusivity_agreement_requests")
internal class DbExclusivityAgreementRequest internal constructor() :
    DbExposedEntity<EXCLUSIVITY_AGREEMENT_REQUEST>,
    DbReplicatedEntity<ExclusivityAgreementRequestEvent> {
    @Transient
    override val id: Id<DbExclusivityAgreementRequest> = Id.of(0L)

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column
    override var sourceVersion: Long = 0

    @javax.persistence.Id
    override lateinit var token: Token<EXCLUSIVITY_AGREEMENT_REQUEST>
        protected set

    @Column
    lateinit var retailerToken: Token<RETAILER>

    @Column
    lateinit var brandToken: Token<BRAND>

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var state: ExclusivityAgreementRequest.State

    override fun sync(event: ExclusivityAgreementRequestEvent) {
        sourceVersion = event.version
        retailerToken = event.retailerToken
        brandToken = event.brandToken
        state = event.state
    }

    override fun initialize(session: WriteSession, event: ExclusivityAgreementRequestEvent) {
        this.token = event.token
    }
}
