package com.faire.catalogs.persistence.pricing_parity.price_violation.entities

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.CATALOG_VERIFICATION_CHECK
import com.faire.common.TokenType.DOCUMENT
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.products.PricingViolationAuditEvent
import com.faire.proto.pricing_parity.PricingReviewState
import com.faire.proto.pricing_parity.VerificationType
import com.faire.proto.pricing_parity.VerificationType.CROSS_PLATFORM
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
@Table(name = "pricing_violation_audits")
@TagProductArea(ProductArea.PRICING_PARITY)
class DbCatalogPricingViolationAudit :
    DbTimestampedEntity(),
    DbExposedEntity<PRICING_VIOLATION_AUDIT>,
    DbReplicatedEntity<PricingViolationAuditEvent>,
    SerializableForHibernateBugHHH7668 {

    @Transient
    override val id: Id<DbCatalogPricingViolationAudit> = Id.of(0)

    @javax.persistence.Id
    override lateinit var token: Token<PRICING_VIOLATION_AUDIT>
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column(name = "brand_token", nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column
    var documentToken: Token<DOCUMENT>? = null
        protected set

    @Column
    var catalogVerificationCheckToken: Token<CATALOG_VERIFICATION_CHECK>? = null
        protected set

    @Column
    var deadlineAt: DateTime? = null

    @Column
    lateinit var dsPartition: DateTime

    @Column
    var impressionsRank: Long? = null

    @Column
    @Enumerated(EnumType.STRING)
    lateinit var reviewState: PricingReviewState

    @Column
    var brandOutreachSentAt: DateTime? = null

    @Column
    var comment: String = ""

    @Column
    var thirdPartySource: String? = null

    @Column
    @Enumerated(EnumType.STRING)
    var verificationType: VerificationType = CROSS_PLATFORM

    @Column
    var hasEscalatedProducts: Boolean = false

    @Column
    var isPausedInReviewQueue: Boolean = false

    @Column
    var reviewSecondBatch: Boolean = false

    @Column
    var pricingVerifiedAt: DateTime? = null

    @Column
    var numPricingReviewProductsIndicatingViolation: Long = 0

    @Column
    var isSilent: Boolean = false

    override fun initialize(session: WriteSession, event: PricingViolationAuditEvent) {
        token = event.token
    }

    override fun sync(event: PricingViolationAuditEvent) {
        token = event.token
        brandToken = event.brandToken
        documentToken = event.documentToken
        catalogVerificationCheckToken = event.catalogVerificationCheckToken
        deadlineAt = event.deadlineAt
        dsPartition = event.dsPartition
        impressionsRank = event.impressionsRank
        reviewState = event.reviewState
        brandOutreachSentAt = event.brandOutreachSentAt
        comment = event.comment
        thirdPartySource = event.thirdPartySource
        verificationType = event.verificationType
        hasEscalatedProducts = event.hasEscalatedProducts
        isPausedInReviewQueue = event.isPausedInReviewQueue
        reviewSecondBatch = event.reviewSecondBatch
        pricingVerifiedAt = event.pricingVerifiedAt
        numPricingReviewProductsIndicatingViolation = event.numPricingReviewProductsIndicatingViolation
        isSilent = event.isSilent
        createdAt = event.createdAt
        updatedAt = event.updatedAt
        sourceVersion = event.version
        wasBackfilled = true
    }
}
