package com.faire.catalogs.persistence.pricing_parity.price_violation.entities

import com.faire.common.Token
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT_APPEAL
import com.faire.common.TokenType.USER
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.products.PricingViolationAuditAppealEvent
import com.faire.proto.pricing_parity.AppealDecision
import com.faire.proto.pricing_parity.AppealResolutionReason
import com.faire.proto.pricing_parity.AppealType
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
@Entity
@Table(name = "pricing_violation_audit_appeals")
@TagProductArea(ProductArea.PRICING_PARITY)
class DbCatalogPricingViolationAuditAppeal :
    DbTimestampedEntity(),
    DbExposedEntity<PRICING_VIOLATION_AUDIT_APPEAL>,
    DbReplicatedEntity<PricingViolationAuditAppealEvent>,
    SerializableForHibernateBugHHH7668 {

    @Transient
    override val id: Id<DbCatalogPricingViolationAuditAppeal> = Id.of(0)

    @javax.persistence.Id
    override lateinit var token: Token<PRICING_VIOLATION_AUDIT_APPEAL>
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column
    var adminToken: Token<USER>? = null
        protected set

    @Column(nullable = false)
    lateinit var pricingViolationAuditToken: Token<PRICING_VIOLATION_AUDIT>
        protected set

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var appealType: AppealType

    @Column
    var appealOtherNote: String? = null

    @Column
    @Enumerated(EnumType.STRING)
    var appealDecision: AppealDecision? = null

    @Column
    var adminNote: String? = null

    @Column
    var respondedAt: DateTime? = null

    @Column
    @Enumerated(EnumType.STRING)
    var appealResolutionReason: AppealResolutionReason? = null

    override fun initialize(session: WriteSession, event: PricingViolationAuditAppealEvent) {
        token = event.token
    }

    override fun sync(event: PricingViolationAuditAppealEvent) {
        token = event.token
        adminToken = event.adminToken
        pricingViolationAuditToken = event.pricingViolationAuditToken
        appealType = event.appealType
        appealOtherNote = event.appealOtherNote
        appealDecision = event.appealDecision
        adminNote = event.adminNote
        respondedAt = event.respondedAt
        appealResolutionReason = event.appealResolutionReason
        createdAt = event.createdAt
        updatedAt = event.updatedAt
        sourceVersion = event.version
    }
}
