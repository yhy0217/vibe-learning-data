package com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItemProductOption
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceReviewStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSellerRelationship
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceSource
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatus
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.ProductUniverseProductOptionPriceStatusStateMachine
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.common.toCurrencyUnit
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.money.moneyOf
import com.faire.core.state_machine.StateTransition
import com.faire.core.time.Clock
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.SerializableForHibernateBugHHH7668
import com.faire.persistence.WriteSession
import com.faire.proto.data.FaireMoney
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
import javax.persistence.OneToMany
import javax.persistence.Table
import javax.persistence.Version

@LoggedEntity
@YawnEntity
@Entity
@Table(name = "product_universe_product_option_prices")
@TagProductArea(ProductArea.PRODUCTS_PLATFORM)
class DbCatalogProductUniverseProductOptionPrice :
    DbTimestampedEntity,
    DbExposedEntity<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
    SerializableForHibernateBugHHH7668 {

    @LoggedEntity.Skip
    @Column(updatable = false, insertable = true, nullable = false)
    override lateinit var id: Id<DbCatalogProductUniverseProductOptionPrice>
        protected set

    @javax.persistence.Id
    override lateinit var token: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>
        protected set

    @LoggedEntity.Skip
    @Column(nullable = false)
    lateinit var productOptionToken: Token<PRODUCT_OPTION>
        protected set

    @LoggedEntity.Skip
    @Column(nullable = false)
    lateinit var productToken: Token<PRODUCT>
        protected set

    @LoggedEntity.Skip
    @Column(nullable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @LoggedEntity.Skip
    @Column(nullable = false)
    private var referenceMsrpMinor: Long = 0

    @LoggedEntity.Skip
    @Column(nullable = false)
    private lateinit var currency: CurrencyUnit

    val referenceMsrp: FaireMoney
        get() = moneyOf(referenceMsrpMinor, currency)

    @LoggedEntity.Skip
    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var source: ProductUniverseProductOptionPriceSource
        protected set

    @LoggedEntity.Skip
    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var issueType: ProductUniverseProductOptionPriceIssueType
        protected set

    @LoggedEntity.Skip
    @Column(nullable = true)
    var pageOptionToken: String? = null
        protected set

    @LoggedEntity.Skip
    @Column(nullable = true)
    var canonicalCrawlToken: String? = null
        protected set

    @LoggedEntity.Skip
    @Column(nullable = false)
    lateinit var capturedAt: DateTime
        protected set

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    lateinit var status: ProductUniverseProductOptionPriceStatus
        protected set

    @LoggedEntity.Skip
    @Column(nullable = true)
    var rankingScore: Double? = null
        protected set

    @LoggedEntity.Skip
    @Column(nullable = true)
    var isEgregious: Boolean? = null
        protected set

    @LoggedEntity.Skip
    @Column(nullable = true)
    var readyForActionsAt: DateTime? = null
        protected set

    @LoggedEntity.Skip
    @Column(nullable = true)
    var sourceUrl: String? = null
        protected set

    @LoggedEntity.Skip
    @Column(nullable = true)
    @Enumerated(EnumType.STRING)
    var sellerRelationship: ProductUniverseProductOptionPriceSellerRelationship? = null
        protected set

    /** The option name as it appeared on the brand's source page when [sourceUrl] was captured, when known. */
    @LoggedEntity.Skip
    @Column(nullable = true)
    var sourceProductOptionName: String? = null
        protected set

    @LoggedEntity.Skip
    @Column(nullable = true)
    @Enumerated(EnumType.STRING)
    var reviewStatus: ProductUniverseProductOptionPriceReviewStatus? = null
        protected set

    @LoggedEntity.Skip
    @Column(nullable = true)
    var statusChangedAt: DateTime? = null
        protected set

    @LoggedEntity.Skip
    @Column(nullable = true)
    var firstResolvedAt: DateTime? = null
        protected set

    /**
     * When this issue was last moved from [ProductUniverseProductOptionPriceStatus.RESOLVED] back to
     * [ProductUniverseProductOptionPriceStatus.PENDING], if ever.
     *
     * A null does not mean the price never reverted. Only reversions caught after re-opening was
     * enabled for the brand are stamped here, and earlier ones are not backfilled.
     */
    @LoggedEntity.Skip
    @Column(nullable = true)
    var reopenedAt: DateTime? = null
        protected set

    @LoggedEntity.Skip
    @Column
    @Version
    var version: Long = 0
        protected set

    /**
     * Required so Yawn can join from [DbMsrpReviewItemProductOption] to this table.
     * This is logically one-to-one, but we intentionally model it as one-to-many because lazy one-to-one mappings
     * are discouraged here due to N+1 query issues.
     */
    @OneToMany(
        fetch = FetchType.LAZY,
        mappedBy = "productUniversePrice",
        targetEntity = DbMsrpReviewItemProductOption::class,
    )
    private val reviewItemProductOptions: MutableList<DbMsrpReviewItemProductOption> = mutableListOf()

    val reviewItemProductOption: DbMsrpReviewItemProductOption?
        get() {
            check(reviewItemProductOptions.size <= 1) {
                "There can only be one reviewItemProductOption"
            }
            return reviewItemProductOptions.singleOrNull()
        }

    /**
     * Applies a [newStatus] when allowed by [ProductUniverseProductOptionPriceStatusStateMachine]
     * (e.g. [ProductUniverseProductOptionPriceStatus.REVIEW_REQUIRED] → PENDING/INVALID,
     * [ProductUniverseProductOptionPriceStatus.PENDING] → REJECTED/APPEALED,
     * [ProductUniverseProductOptionPriceStatus.APPEALED] → PENDING/REJECTED,
     * or open issue statuses → [ProductUniverseProductOptionPriceStatus.RESOLVED]).
     */
    fun transitionStatus(
        session: WriteSession,
        newStatus: ProductUniverseProductOptionPriceStatus,
        clock: Clock,
    ) {
        applyStatusIfAllowed(session, newStatus, clock)
    }

    /**
     * Partially updates fields from CSV data: only non-null arguments are applied, so a caller can
     * update a subset of fields and leave the rest untouched.
     *
     * **Backfill-only.** The [status] parameter bypasses
     * [ProductUniverseProductOptionPriceStatusStateMachine] and writes the value directly — it must
     * not be used outside of backfills. All normal status changes must go through [transitionStatus].
     */
    fun updateFieldsFromBackfill(
        session: WriteSession,
        clock: Clock,
        productToken: Token<PRODUCT>? = null,
        brandToken: Token<BRAND>? = null,
        referenceMsrp: FaireMoney? = null,
        source: ProductUniverseProductOptionPriceSource? = null,
        issueType: ProductUniverseProductOptionPriceIssueType? = null,
        pageOptionToken: String? = null,
        capturedAt: DateTime? = null,
        rankingScore: Double? = null,
        isEgregious: Boolean? = null,
        status: ProductUniverseProductOptionPriceStatus? = null,
        clearReviewStatus: Boolean = false,
        sourceUrl: String? = null,
        sellerRelationship: ProductUniverseProductOptionPriceSellerRelationship? = null,
        readyForActionsAt: DateTime? = null,
        sourceProductOptionName: String? = null,
    ) {
        if (productToken != null) this.productToken = productToken
        if (brandToken != null) this.brandToken = brandToken
        if (referenceMsrp != null) {
            this.referenceMsrpMinor = referenceMsrp.amountCents!!
            this.currency = referenceMsrp.currency!!.toCurrencyUnit()!!
        }
        if (source != null) this.source = source
        if (issueType != null) this.issueType = issueType
        if (pageOptionToken != null) this.pageOptionToken = pageOptionToken
        if (capturedAt != null) this.capturedAt = capturedAt
        if (rankingScore != null) this.rankingScore = rankingScore
        if (isEgregious != null) this.isEgregious = isEgregious
        if (status != null) applyStatus(status, clock)
        if (clearReviewStatus) this.reviewStatus = null
        if (sourceUrl != null) this.sourceUrl = sourceUrl
        if (sellerRelationship != null) this.sellerRelationship = sellerRelationship
        if (readyForActionsAt != null) this.readyForActionsAt = readyForActionsAt
        if (sourceProductOptionName != null) this.sourceProductOptionName = sourceProductOptionName
        session.update(this)
    }

    fun stampReadyForActionsAt(session: WriteSession, readyForActionsAt: DateTime) {
        if (this.readyForActionsAt != null) {
            return
        }
        this.readyForActionsAt = readyForActionsAt
        session.update(this)
    }

    /**
     * Sets [reviewStatus] without changing [status] — for example recording why a price was queued
     * for review or skipped out of the review pipeline. Status changes go through [transitionStatus].
     */
    fun setReviewStatus(
        session: WriteSession,
        reviewStatus: ProductUniverseProductOptionPriceReviewStatus,
    ) {
        this.reviewStatus = reviewStatus
        session.update(this)
    }

    private fun applyStatusIfAllowed(
        session: WriteSession,
        newStatus: ProductUniverseProductOptionPriceStatus,
        clock: Clock,
    ) {
        val transition = ProductUniverseProductOptionPriceStatusStateMachine.checkTransition(this, newStatus)
        when (val result = transition.result) {
            is StateTransition.Result.Invalid -> throw IllegalStateException(
                "Invalid product universe product option price status transition from $status to $newStatus: ${result.error}",
            )
            StateTransition.Result.Valid -> {
                applyStatus(newStatus, clock)
                session.update(this)
            }
        }
    }

    private fun applyStatus(newStatus: ProductUniverseProductOptionPriceStatus, clock: Clock) {
        if (newStatus == status) return
        val previousStatus = status
        status = newStatus
        val now = clock.currentDateTime()
        statusChangedAt = now
        if (newStatus == ProductUniverseProductOptionPriceStatus.RESOLVED && firstResolvedAt == null) {
            firstResolvedAt = now
        }
        if (previousStatus == ProductUniverseProductOptionPriceStatus.RESOLVED &&
            newStatus == ProductUniverseProductOptionPriceStatus.PENDING
        ) {
            reopenedAt = now
        }
    }

    private constructor(
        productOptionToken: Token<PRODUCT_OPTION>,
        productToken: Token<PRODUCT>,
        brandToken: Token<BRAND>,
        referenceMsrp: FaireMoney,
        source: ProductUniverseProductOptionPriceSource,
        issueType: ProductUniverseProductOptionPriceIssueType,
        pageOptionToken: String?,
        canonicalCrawlToken: String?,
        capturedAt: DateTime,
        status: ProductUniverseProductOptionPriceStatus,
        rankingScore: Double?,
        isEgregious: Boolean?,
        readyForActionsAt: DateTime?,
        sourceUrl: String?,
        sellerRelationship: ProductUniverseProductOptionPriceSellerRelationship?,
        sourceProductOptionName: String?,
    ) : super() {
        this.id = Id.generate()
        this.token = Token.generate()
        this.productOptionToken = productOptionToken
        this.productToken = productToken
        this.brandToken = brandToken
        this.referenceMsrpMinor = referenceMsrp.amountCents!!
        this.currency = referenceMsrp.currency!!.toCurrencyUnit()!!
        this.source = source
        this.issueType = issueType
        this.pageOptionToken = pageOptionToken
        this.canonicalCrawlToken = canonicalCrawlToken
        this.capturedAt = capturedAt
        this.status = status
        this.rankingScore = rankingScore
        this.isEgregious = isEgregious
        this.readyForActionsAt = readyForActionsAt
        this.sourceUrl = sourceUrl
        this.sellerRelationship = sellerRelationship
        this.sourceProductOptionName = sourceProductOptionName
    }

    @Singleton
    class Factory @Inject constructor() {
        fun create(
            session: WriteSession,
            productOptionToken: Token<PRODUCT_OPTION>,
            productToken: Token<PRODUCT>,
            brandToken: Token<BRAND>,
            referenceMsrp: FaireMoney,
            source: ProductUniverseProductOptionPriceSource,
            issueType: ProductUniverseProductOptionPriceIssueType = ProductUniverseProductOptionPriceIssueType.OVERPRICED,
            pageOptionToken: String?,
            canonicalCrawlToken: String?,
            capturedAt: DateTime,
            status: ProductUniverseProductOptionPriceStatus,
            rankingScore: Double? = null,
            isEgregious: Boolean? = null,
            readyForActionsAt: DateTime? = null,
            sourceUrl: String? = null,
            sellerRelationship: ProductUniverseProductOptionPriceSellerRelationship? = null,
            sourceProductOptionName: String? = null,
        ): DbCatalogProductUniverseProductOptionPrice {
            return session.save(
                DbCatalogProductUniverseProductOptionPrice(
                    productOptionToken = productOptionToken,
                    productToken = productToken,
                    brandToken = brandToken,
                    referenceMsrp = referenceMsrp,
                    source = source,
                    issueType = issueType,
                    pageOptionToken = pageOptionToken,
                    canonicalCrawlToken = canonicalCrawlToken,
                    capturedAt = capturedAt,
                    status = status,
                    rankingScore = rankingScore,
                    isEgregious = isEgregious,
                    readyForActionsAt = readyForActionsAt,
                    sourceUrl = sourceUrl,
                    sellerRelationship = sellerRelationship,
                    sourceProductOptionName = sourceProductOptionName,
                ),
            )
        }
    }
}

enum class ProductUniverseProductOptionPriceIssueType {
    OVERPRICED,
    UNDERPRICED,
}
