package com.faire.catalogs.persistence.pricing_parity.price_violation.entities

import com.faire.common.Token
import com.faire.common.TokenType.PRICING_REVIEW_PRODUCT
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.USER
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.products.PricingReviewProductEvent
import com.faire.proto.pricing_parity.PricingReviewProduct.NoMatchReason
import com.faire.yawn.YawnEntity
import okhttp3.HttpUrl
import org.joda.money.CurrencyUnit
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
@Table(name = "pricing_review_products")
@TagProductArea(ProductArea.PRICING_PARITY)
class DbCatalogPricingReviewProduct :
    DbTimestampedEntity(),
    DbExposedEntity<PRICING_REVIEW_PRODUCT>,
    DbReplicatedEntity<PricingReviewProductEvent>,
    SerializableForHibernateBugHHH7668 {

    @Transient
    override val id: Id<DbCatalogPricingReviewProduct> = Id.of(0)

    @javax.persistence.Id
    override lateinit var token: Token<PRICING_REVIEW_PRODUCT>
        protected set

    @Column
    @Version
    var version: Long = 0

    @Column
    override var sourceVersion: Long = 0

    @Column(nullable = false)
    lateinit var pricingViolationAuditToken: Token<PRICING_VIOLATION_AUDIT>
        protected set

    @Column(nullable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column
    var productOptionToken: Token<PRODUCT_OPTION>? = null
        protected set

    @Column
    var sourceProductLink: HttpUrl? = null

    @Column
    var foundPriceMinor: Long? = null

    @Column(name = "found_price_currency", nullable = false)
    lateinit var foundPriceCurrency: CurrencyUnit

    @Column
    var foundQuantity: Long? = null

    @Column
    var initialReviewerToken: Token<USER>? = null
        protected set

    @Column
    var initialReviewStartedAt: DateTime? = null

    @Column
    var initialReviewEndedAt: DateTime? = null

    @Column
    var initialReviewComment: String? = null

    @Column
    var selectedForQa: Boolean = false

    @Column
    var qaReviewerToken: Token<USER>? = null
        protected set

    @Column
    var qaReviewStartedAt: DateTime? = null

    @Column
    var qaReviewEndedAt: DateTime? = null

    @Column
    var qaReviewComment: String? = null

    @Column
    var qaChangedMatch: Boolean = false

    @Column
    var qaChangedPrice: Boolean = false

    @Column
    var qaChangedQuantity: Boolean = false

    @Column
    var qaChangedSourceUrl: Boolean = false

    @Column
    var isCurrentlyEscalated: Boolean = false

    @Column
    var escalatedAt: DateTime? = null

    @Column
    var deEscalatedAt: DateTime? = null

    @Column
    var escalatedReviewerToken: Token<USER>? = null
        protected set

    @Column
    var opsReviewComment: String? = null

    @Column
    @Enumerated(EnumType.STRING)
    var noMatchReason: NoMatchReason? = null

    @Column
    var batchGroup: Long? = null

    @Column
    var foundViolation: Boolean = false

    override fun initialize(session: WriteSession, event: PricingReviewProductEvent) {
        token = event.token
    }

    override fun sync(event: PricingReviewProductEvent) {
        token = event.token
        pricingViolationAuditToken = event.pricingViolationAuditToken
        productToken = event.productToken
        productOptionToken = event.productOptionToken
        sourceProductLink = event.sourceProductLink
        foundPriceMinor = event.foundPriceMinor
        foundPriceCurrency = event.foundPriceCurrency
        foundQuantity = event.foundQuantity
        initialReviewerToken = event.initialReviewerToken
        initialReviewStartedAt = event.initialReviewStartedAt
        initialReviewEndedAt = event.initialReviewEndedAt
        initialReviewComment = event.initialReviewComment
        selectedForQa = event.selectedForQa
        qaReviewerToken = event.qaReviewerToken
        qaReviewStartedAt = event.qaReviewStartedAt
        qaReviewEndedAt = event.qaReviewEndedAt
        qaReviewComment = event.qaReviewComment
        qaChangedMatch = event.qaChangedMatch
        qaChangedPrice = event.qaChangedPrice
        qaChangedQuantity = event.qaChangedQuantity
        qaChangedSourceUrl = event.qaChangedSourceUrl
        isCurrentlyEscalated = event.isCurrentlyEscalated
        escalatedAt = event.escalatedAt
        deEscalatedAt = event.deEscalatedAt
        escalatedReviewerToken = event.escalatedReviewerToken
        opsReviewComment = event.opsReviewComment
        noMatchReason = event.noMatchReason
        batchGroup = event.batchGroup
        foundViolation = event.foundViolation
        createdAt = event.createdAt
        updatedAt = event.updatedAt
        sourceVersion = event.version
        wasBackfilled = true
    }
}
