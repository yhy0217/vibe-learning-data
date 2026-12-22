package com.faire.catalogs.persistence.pricing_parity.msrp_review.entities
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemProductOption
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewBrandMatchReason
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewInitialReviewBypassStatus
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewNoMatchReason
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewNoPriceReason
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.MsrpReviewQaHoldReason
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_AUDIT
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.USER
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.proto.data.FaireMoney
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewItem
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Version

@TagProductArea(ProductArea.PRICING_PARITY)
@YawnEntity
@Entity
@LoggedEntity
@Table(name = "msrp_review_items")
class DbMsrpReviewItem :
    DbTimestampedEntity,
    DbExposedEntity<MSRP_REVIEW_ITEM>,
    Wireable<MsrpReviewItem> {

    @Column(updatable = false, insertable = true, nullable = false)
    override lateinit var id: Id<DbMsrpReviewItem>
        protected set

    @javax.persistence.Id
    @Column(nullable = false, updatable = false, length = 32)
    override lateinit var token: Token<MSRP_REVIEW_ITEM>
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(name = "audit_token", nullable = false, updatable = false, length = 32)
    lateinit var auditToken: Token<MSRP_REVIEW_AUDIT>
        protected set

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(
        name = "audit_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    lateinit var audit: DbMsrpReviewAudit
        protected set

    @Column(nullable = false)
    var qaReviewRequired: Boolean = false

    /**
     * Why this item was routed to a targeted QA hold, distinct from [qaReviewRequired] alone: an
     * item can independently land in the random QA sample, so this field is what actually
     * distinguishes a targeted hold from that sampling. Null means no targeted hold is in effect.
     */
    @Column(length = 64)
    @Enumerated(EnumType.STRING)
    var qaHoldReason: MsrpReviewQaHoldReason? = null

    @Column(nullable = false)
    var initialReviewRequired: Boolean = false

    @Column(name = "initial_reviewer_token", length = 32)
    var initialReviewerToken: Token<USER>? = null

    @Column
    var initialReviewAssignedAt: DateTime? = null

    @Column
    var initialReviewCompletedAt: DateTime? = null

    @Column(length = 255)
    var initialReviewComment: String? = null

    @Column(length = 64)
    @Enumerated(EnumType.STRING)
    var initialReviewBypassStatus: MsrpReviewInitialReviewBypassStatus? = null

    @Column(length = 64)
    @Enumerated(EnumType.STRING)
    var noMatchReason: MsrpReviewNoMatchReason? = null

    @Column(length = 64)
    @Enumerated(EnumType.STRING)
    var noPriceReason: MsrpReviewNoPriceReason? = null

    /**
     * Two-column storage encoding of the single wire field `brandMatchOutcome`. True means
     * confirmed; false means a reason is stored on [brandMatchReason].
     */
    @Column
    var brandMatchConfirmed: Boolean? = null

    /**
     * Two-column storage encoding of the single wire field `brandMatchOutcome`. Constant names on
     * [MsrpReviewBrandMatchReason] are the stored `brand_match_reason` values.
     */
    @Column(length = 64)
    @Enumerated(EnumType.STRING)
    var brandMatchReason: MsrpReviewBrandMatchReason? = null

    @Column(length = 255)
    var sellerName: String? = null

    @Column
    var observedPriceMinor: Long? = null

    @Column(length = 3)
    var observedPriceCurrency: CurrencyUnit? = null

    @Column
    var observedCaseSize: Long? = null

    @Column(length = 32)
    var qaReviewerToken: Token<USER>? = null

    @Column
    var qaReviewAssignedAt: DateTime? = null

    @Column
    var qaReviewCompletedAt: DateTime? = null

    @Column(length = 255)
    var qaReviewComment: String? = null

    @Column
    var hasQaChangedMatch: Boolean? = null

    @Column
    var hasQaChangedPriceFound: Boolean? = null

    @Column
    var hasQaChangedPrice: Boolean? = null

    @Column
    var hasQaChangedCaseSize: Boolean? = null

    @Column
    var escalatedAt: DateTime? = null

    @Column
    var deEscalatedAt: DateTime? = null

    @Column(length = 32)
    var deEscalatedByUserToken: Token<USER>? = null

    @Column(length = 255)
    var opsComment: String? = null

    @Column(length = 32)
    var updatedByOpsUserToken: Token<USER>? = null

    @OneToMany(fetch = FetchType.LAZY, mappedBy = "reviewItem")
    val productOptions: MutableList<DbMsrpReviewItemProductOption> = mutableListOf()

    /** True when the item has been escalated and not yet de-escalated. */
    fun isCurrentlyEscalated(): Boolean = escalatedAt != null && deEscalatedAt == null

    /** Fill in review fields as an initial reviewer. */
    fun completeInitialReview(
        completedAt: DateTime,
        reviewerToken: Token<USER>,
        noMatchReason: MsrpReviewNoMatchReason?,
        noPriceReason: MsrpReviewNoPriceReason?,
        observedPriceMinor: Long?,
        observedPriceCurrency: CurrencyUnit?,
        observedCaseSize: Long?,
        comment: String?,
        brandMatchOutcome: MsrpReviewItem.BrandMatchOutcome?,
        sellerName: String? = null,
    ) {
        initialReviewCompletedAt = completedAt
        initialReviewerToken = reviewerToken
        initialReviewComment = comment
        this.noMatchReason = noMatchReason
        this.noPriceReason = noPriceReason
        this.observedPriceMinor = observedPriceMinor
        this.observedPriceCurrency = observedPriceCurrency
        this.observedCaseSize = observedCaseSize
        applyBrandMatchOutcome(brandMatchOutcome)
        this.sellerName = sellerName
    }

    /** Overwrite review fields as a QA reviewer and records which fields have changed from initial review. */
    fun completeQaReview(
        completedAt: DateTime,
        reviewerToken: Token<USER>,
        noMatchReason: MsrpReviewNoMatchReason?,
        noPriceReason: MsrpReviewNoPriceReason?,
        observedPriceMinor: Long?,
        observedPriceCurrency: CurrencyUnit?,
        observedCaseSize: Long?,
        comment: String?,
        brandMatchOutcome: MsrpReviewItem.BrandMatchOutcome?,
        sellerName: String? = null,
    ) {
        qaReviewCompletedAt = completedAt
        qaReviewerToken = reviewerToken
        qaReviewComment = comment
        hasQaChangedMatch = this.noMatchReason != noMatchReason
        hasQaChangedPriceFound = this.noPriceReason != noPriceReason
        hasQaChangedPrice = this.observedPriceMinor != observedPriceMinor ||
            this.observedPriceCurrency != observedPriceCurrency
        hasQaChangedCaseSize = this.observedCaseSize != observedCaseSize
        this.noMatchReason = noMatchReason
        this.noPriceReason = noPriceReason
        this.observedPriceMinor = observedPriceMinor
        this.observedPriceCurrency = observedPriceCurrency
        this.observedCaseSize = observedCaseSize
        applyBrandMatchOutcome(brandMatchOutcome)
        this.sellerName = sellerName
    }

    /** Marks the item as escalated, leaving any recorded review decision in place. */
    fun escalate(escalatedAt: DateTime) {
        this.escalatedAt = escalatedAt
        deEscalatedAt = null
        deEscalatedByUserToken = null
    }

    /**
     * Clears the item's escalation state, recording when it was de-escalated, who de-escalated it,
     * and which ops user made the change. Leaves the recorded review decision and any ops comment in
     * place; callers layer on review or comment changes and decide how the item re-enters the review
     * flow.
     */
    fun deEscalateAsOpsUser(
        deEscalatedAt: DateTime,
        deEscalatedByUserToken: Token<USER>,
        updatedByOpsUserToken: Token<USER>,
    ) {
        escalatedAt = null
        this.deEscalatedAt = deEscalatedAt
        this.deEscalatedByUserToken = deEscalatedByUserToken
        this.updatedByOpsUserToken = updatedByOpsUserToken
    }

    /** Overwrites the decision fields on a non-escalated item without touching escalation or completion timestamps. */
    fun editReviewAsOpsUser(
        updatedByOpsUserToken: Token<USER>,
        noMatchReason: MsrpReviewNoMatchReason?,
        noPriceReason: MsrpReviewNoPriceReason?,
        observedPriceMinor: Long?,
        observedPriceCurrency: CurrencyUnit?,
        observedCaseSize: Long?,
        comment: String?,
        brandMatchOutcome: MsrpReviewItem.BrandMatchOutcome?,
        sellerName: String? = null,
    ) {
        this.updatedByOpsUserToken = updatedByOpsUserToken
        this.noMatchReason = noMatchReason
        this.noPriceReason = noPriceReason
        this.observedPriceMinor = observedPriceMinor
        this.observedPriceCurrency = observedPriceCurrency
        this.observedCaseSize = observedCaseSize
        opsComment = comment
        applyBrandMatchOutcome(brandMatchOutcome)
        this.sellerName = sellerName
    }

    /**
     * Clears the recorded QA review while keeping [qaReviewRequired] set and the decision fields in
     * place, returning the item to a pending-QA state. Used when an item escalated out of QA is sent
     * back for another QA pass so the audit cannot complete until a QA reviewer verifies it again.
     * An optional [comment] records ops instructions for the next reviewer.
     */
    fun resetQaReviewAsOpsUser(
        updatedByOpsUserToken: Token<USER>,
        comment: String? = null,
    ) {
        this.updatedByOpsUserToken = updatedByOpsUserToken
        qaReviewerToken = null
        qaReviewAssignedAt = null
        qaReviewCompletedAt = null
        qaReviewComment = null
        hasQaChangedMatch = null
        hasQaChangedPriceFound = null
        hasQaChangedPrice = null
        hasQaChangedCaseSize = null
        if (comment != null) {
            opsComment = comment
        }
    }

    /**
     * Clears the initial and QA review decision and assignment fields, returning the item to a pending
     * initial-review state. Used when an item escalated out of initial/QA review is sent back to be
     * reviewed again from the start. An optional [comment] records ops instructions for the next
     * reviewer.
     */
    fun resetInitialReviewAsOpsUser(
        updatedByOpsUserToken: Token<USER>,
        comment: String? = null,
    ) {
        resetQaReviewAsOpsUser(updatedByOpsUserToken, comment)
        noMatchReason = null
        noPriceReason = null
        brandMatchConfirmed = null
        brandMatchReason = null
        sellerName = null
        observedPriceMinor = null
        observedPriceCurrency = null
        observedCaseSize = null
        initialReviewAssignedAt = null
        initialReviewCompletedAt = null
        initialReviewerToken = null
        initialReviewComment = null
        initialReviewBypassStatus = null
        qaHoldReason = null
        qaReviewRequired = false
    }

    override fun toWire(wireAdapter: WireAdapter): MsrpReviewItem {
        return MsrpReviewItem(
            token = token.id,
            auditToken = auditToken.id,
            productOptions = listOf(),
            initialReviewerToken = initialReviewerToken?.id,
            initialReviewAssignedAt = initialReviewAssignedAt?.millis,
            initialReviewCompletedAt = initialReviewCompletedAt?.millis,
            initialReviewComment = initialReviewComment,
            noMatchReason = noMatchReason?.toNoMatchReason(),
            noPriceReason = noPriceReason?.toNoPriceReason(),
            brandMatchOutcome = brandMatchOutcome(),
            observedPrice = observedPrice(),
            observedCaseSize = observedCaseSize,
            qaReviewerToken = qaReviewerToken?.id,
            qaReviewAssignedAt = qaReviewAssignedAt?.millis,
            qaReviewCompletedAt = qaReviewCompletedAt?.millis,
            qaReviewComment = qaReviewComment,
            hasQaChangedMatch = hasQaChangedMatch,
            hasQaChangedPriceFound = hasQaChangedPriceFound,
            hasQaChangedPrice = hasQaChangedPrice,
            escalatedAt = escalatedAt?.millis,
            deEscalatedAt = deEscalatedAt?.millis,
            deEscalatedByUserToken = deEscalatedByUserToken?.id,
            opsComment = opsComment,
            isEscalated = isCurrentlyEscalated(),
            sellerName = sellerName,
            createdAt = createdAt.millis,
            updatedAt = updatedAt.millis,
        )
    }

    /** The item's decided price as a [FaireMoney], or null if no price decision is recorded. */
    fun observedPrice(): FaireMoney? {
        val amountMinor = observedPriceMinor ?: return null
        val currencyCode = observedPriceCurrency?.code ?: return null

        return FaireMoney(amountCents = amountMinor, currency = currencyCode)
    }

    private fun applyBrandMatchOutcome(outcome: MsrpReviewItem.BrandMatchOutcome?) {
        when (outcome) {
            MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_CONFIRMED -> {
                brandMatchConfirmed = true
                brandMatchReason = null
            }
            MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_SELLER_NOT_FOUND -> {
                brandMatchConfirmed = false
                brandMatchReason = MsrpReviewBrandMatchReason.BRAND_MATCH_REASON_SELLER_NOT_FOUND
            }
            MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_THIRD_PARTY -> {
                brandMatchConfirmed = false
                brandMatchReason = MsrpReviewBrandMatchReason.BRAND_MATCH_REASON_THIRD_PARTY
            }
            MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_PRODUCT_SOLD_OUT -> {
                brandMatchConfirmed = false
                brandMatchReason = MsrpReviewBrandMatchReason.BRAND_MATCH_REASON_PRODUCT_SOLD_OUT
            }
            MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_BROKEN_SOURCE_URL -> {
                brandMatchConfirmed = false
                brandMatchReason = MsrpReviewBrandMatchReason.BRAND_MATCH_REASON_BROKEN_SOURCE_URL
            }
            MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_OTHER -> {
                brandMatchConfirmed = false
                brandMatchReason = MsrpReviewBrandMatchReason.BRAND_MATCH_REASON_OTHER
            }
            null,
            MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_UNKNOWN,
            -> {
                brandMatchConfirmed = null
                brandMatchReason = null
            }
        }
    }

    private fun brandMatchOutcome(): MsrpReviewItem.BrandMatchOutcome? {
        if (brandMatchConfirmed == true) {
            return MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_CONFIRMED
        }
        return when (brandMatchReason) {
            MsrpReviewBrandMatchReason.BRAND_MATCH_REASON_SELLER_NOT_FOUND ->
                MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_SELLER_NOT_FOUND
            MsrpReviewBrandMatchReason.BRAND_MATCH_REASON_THIRD_PARTY ->
                MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_THIRD_PARTY
            MsrpReviewBrandMatchReason.BRAND_MATCH_REASON_PRODUCT_SOLD_OUT ->
                MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_PRODUCT_SOLD_OUT
            MsrpReviewBrandMatchReason.BRAND_MATCH_REASON_BROKEN_SOURCE_URL ->
                MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_BROKEN_SOURCE_URL
            MsrpReviewBrandMatchReason.BRAND_MATCH_REASON_OTHER ->
                MsrpReviewItem.BrandMatchOutcome.BRAND_MATCH_OUTCOME_OTHER
            null -> null
        }
    }

    internal constructor(
        auditToken: Token<MSRP_REVIEW_AUDIT>,
    ) : super() {
        this.id = Id.generate()
        this.token = Token.generate()
        this.auditToken = auditToken
    }

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            auditToken: Token<MSRP_REVIEW_AUDIT>,
        ): DbMsrpReviewItem {
            return session.save(DbMsrpReviewItem(auditToken = auditToken))
        }
    }
}
