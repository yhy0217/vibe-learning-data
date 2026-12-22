package com.faire.catalogs.persistence.pricing_parity.msrp_appeal.entities
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MISPRICING_RESOLUTION_FEEDBACK
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT_APPEAL
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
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

@TagProductArea(ProductArea.PRICING_PARITY)
@YawnEntity
@Entity
@LoggedEntity
@Table(name = "msrp_violation_appeals")
class DbCatalogMsrpViolationAppeal :
    DbTimestampedEntity,
    DbExposedEntity<MSRP_REVIEW_AUDIT_APPEAL> {

    @Column(updatable = false, insertable = true, nullable = false)
    override lateinit var id: Id<DbCatalogMsrpViolationAppeal>
        protected set

    @javax.persistence.Id
    @Column(nullable = false, updatable = false, length = 32)
    override lateinit var token: Token<MSRP_REVIEW_AUDIT_APPEAL>
        protected set

    @Column(nullable = false, updatable = false, length = 32)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false, updatable = false, length = 32)
    lateinit var mispricingResolutionFeedbackToken: Token<MISPRICING_RESOLUTION_FEEDBACK>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    /** Null while the appeal is pending; set when a senior agent decides. */
    @Column(length = 100)
    @Enumerated(EnumType.STRING)
    var decision: CatalogMsrpAppealDecision? = null

    /** Optional comment captured by the senior agent at decision time. */
    @Column(length = 500)
    var adminNote: String? = null

    /** Timestamp at which the senior agent made their decision. */
    @Column
    var decidedAt: DateTime? = null

    /** Token of the senior agent who decided the appeal. Null while the appeal is pending. */
    @Column(length = 32)
    var decidedByUserToken: Token<USER>? = null

    /** Timestamp at which the appeal decision outcome email was sent to the brand. */
    @Column
    var decisionEmailSentAt: DateTime? = null
        protected set

    fun stampDecisionEmailSentAt(session: WriteSession, at: DateTime) {
        this.decisionEmailSentAt = at
        session.update(this)
    }

    /**
     * Records the senior agent's decision on this appeal. Throws [IllegalStateException] if a
     * decision has already been set on this appeal.
     */
    fun setDecision(
        session: WriteSession,
        decision: CatalogMsrpAppealDecision,
        decidedByUserToken: Token<USER>,
        adminComment: String?,
        decidedAt: DateTime,
    ) {
        check(this.decision == null) { "Appeal $token already has a decision set to ${this.decision}" }
        this.decision = decision
        this.decidedByUserToken = decidedByUserToken
        this.adminNote = adminComment
        this.decidedAt = decidedAt
        session.update(this)
    }

    internal constructor(
        brandToken: Token<BRAND>,
        mispricingResolutionFeedbackToken: Token<MISPRICING_RESOLUTION_FEEDBACK>,
    ) : super() {
        this.id = Id.generate()
        this.token = Token.generate()
        this.brandToken = brandToken
        this.mispricingResolutionFeedbackToken = mispricingResolutionFeedbackToken
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            brandToken: Token<BRAND>,
            mispricingResolutionFeedbackToken: Token<MISPRICING_RESOLUTION_FEEDBACK>,
        ): DbCatalogMsrpViolationAppeal {
            return session.save(
                DbCatalogMsrpViolationAppeal(
                    brandToken = brandToken,
                    mispricingResolutionFeedbackToken = mispricingResolutionFeedbackToken,
                ),
            )
        }
    }
}
