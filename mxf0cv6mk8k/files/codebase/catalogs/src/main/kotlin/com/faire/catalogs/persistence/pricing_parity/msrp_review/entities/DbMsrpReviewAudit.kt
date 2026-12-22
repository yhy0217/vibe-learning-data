package com.faire.catalogs.persistence.pricing_parity.msrp_review.entities
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditState
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewAuditStateMachine
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.state_machine.StateTransition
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
import javax.persistence.FetchType
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Version

@TagProductArea(ProductArea.PRICING_PARITY)
@YawnEntity
@Entity
@LoggedEntity
@Table(name = "msrp_review_audits")
class DbMsrpReviewAudit :
    DbTimestampedEntity,
    DbExposedEntity<MSRP_REVIEW_AUDIT> {

    @Column(updatable = false, insertable = true, nullable = false)
    override lateinit var id: Id<DbMsrpReviewAudit>
        protected set

    @javax.persistence.Id
    @Column(nullable = false, updatable = false, length = 32)
    override lateinit var token: Token<MSRP_REVIEW_AUDIT>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(nullable = false, updatable = false, length = 32)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false, length = 32)
    @Enumerated(EnumType.STRING)
    lateinit var state: MsrpReviewAuditState
        protected set

    @Column(nullable = false)
    var hasEscalatedItems: Boolean = false
        protected set

    @Column(nullable = false)
    var isEntireAuditEscalated: Boolean = false
        protected set

    @Column(nullable = false)
    var isPaused: Boolean = false

    @Column
    var reviewsCompletedAt: DateTime? = null

    @Column
    var readyForBrandAt: DateTime? = null

    @OneToMany(mappedBy = "audit", fetch = FetchType.LAZY, targetEntity = DbMsrpReviewItem::class)
    lateinit var reviewItems: List<DbMsrpReviewItem>
        protected set

    /**
     * Transitions [state] to [newState] if the edge is permitted by [MsrpReviewAuditStateMachine],
     * persisting the change. Throws [IllegalStateException] for any invalid transition.
     */
    fun transitionState(session: WriteSession, newState: MsrpReviewAuditState) {
        val result = MsrpReviewAuditStateMachine.checkTransition(this, newState).result
        check(result == StateTransition.Result.Valid) {
            "Invalid MSRP review audit state transition from $state to $newState: ${(result as StateTransition.Result.Invalid).error}"
        }
        state = newState
        session.update(this)
    }

    /**
     * Records whether any individual review item in this audit is currently escalated: set to true
     * when a reviewer escalates an item, and back to false once the last escalated item has been
     * de-escalated. Do not call this method directly. Escalations are managed by the
     * [MsrpReviewEscalationManager].
     */
    fun setHasEscalatedItems(session: WriteSession, hasEscalatedItems: Boolean) {
        if (this.hasEscalatedItems == hasEscalatedItems) return
        this.hasEscalatedItems = hasEscalatedItems
        session.update(this)
    }

    /**
     * Records whether a reviewer has escalated the audit as a whole: set to true when a reviewer
     * escalates the entire audit and back to false when that escalation is cleared.
     */
    fun setEntireAuditEscalated(session: WriteSession, isEntireAuditEscalated: Boolean) {
        if (this.isEntireAuditEscalated == isEntireAuditEscalated) return
        this.isEntireAuditEscalated = isEntireAuditEscalated
        session.update(this)
    }

    internal constructor(
        brandToken: Token<BRAND>,
    ) : super() {
        this.id = Id.generate()
        this.token = Token.generate()
        this.brandToken = brandToken
        this.state = MsrpReviewAuditState.IN_INITIAL_REVIEW
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            brandToken: Token<BRAND>,
        ): DbMsrpReviewAudit {
            return session.save(DbMsrpReviewAudit(brandToken = brandToken))
        }
    }
}
