package com.faire.catalogs.persistence.pricing_parity.price_violation
import com.faire.common.Token
import com.faire.common.TokenType.PRICING_REVIEW_PRODUCT
import com.faire.common.TokenType.PRICING_VIOLATION_AUDIT
import com.faire.common.TokenType.PRODUCT
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_OPTION_PRICE_VIOLATION
import com.faire.common.toCurrencyUnit
import com.faire.core.event.DbReplicatedEntity
import com.faire.core.money.moneyOf
import com.faire.persistence.DbExposedEntity
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.products.ProductOptionPriceViolationEvent
import com.faire.proto.data.FaireMoney
import com.faire.proto.pricing_parity.ResolutionType
import com.faire.proto.pricing_parity.ViolationState
import com.faire.proto.pricing_parity.ViolationState.NEEDS_REVIEW
import com.faire.proto.product.PriceRegion
import com.faire.yawn.YawnEntity
import okhttp3.HttpUrl
import org.joda.money.CurrencyUnit
import org.joda.time.DateTime
import javax.annotation.concurrent.Immutable
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.Table

@YawnEntity
@Immutable
@Entity
@Table(name = "product_option_price_violations")
class DbCatalogProductOptionPriceViolation :
    DbExposedEntity<PRODUCT_OPTION_PRICE_VIOLATION>,
    DbTimestampedEntity(),
    DbReplicatedEntity<ProductOptionPriceViolationEvent> {

    @javax.persistence.Id
    override lateinit var id: Id<DbCatalogProductOptionPriceViolation>
        protected set

    @Column
    override lateinit var token: Token<PRODUCT_OPTION_PRICE_VIOLATION>
        protected set

    @Column
    override var sourceVersion: Long = 0

    @Column
    lateinit var productToken: Token<PRODUCT>
        protected set

    @Column
    lateinit var productOptionToken: Token<PRODUCT_OPTION>
        protected set

    // used this column to identify the associated DbCatalogProductOptionPrice
    @Column
    @Enumerated(value = EnumType.STRING)
    lateinit var priceRegion: PriceRegion
        protected set

    @Column
    var resolvedAt: DateTime? = null

    @Column
    var firstDelistedAt: DateTime? = null

    @Enumerated(EnumType.STRING)
    @Column
    var resolutionType: ResolutionType? = null

    @Enumerated(EnumType.STRING)
    @Column
    var violationState: ViolationState = NEEDS_REVIEW

    @Column
    private var targetPriceMinor: Long = 0

    @Column
    private lateinit var targetPriceCurrency: CurrencyUnit

    val targetPrice: FaireMoney
        get() = moneyOf(targetPriceMinor, targetPriceCurrency)

    @Column
    var sourceProductLink: HttpUrl? = null

    @Column
    var pricingViolationAuditToken: Token<PRICING_VIOLATION_AUDIT>? = null
        protected set

    @Column
    var pricingReviewProductToken: Token<PRICING_REVIEW_PRODUCT>? = null
        protected set

    @Column
    var priceLastUpdated: DateTime? = null

    override fun sync(event: ProductOptionPriceViolationEvent) {
        this.token = event.token
        this.productToken = event.productToken
        this.productOptionToken = event.productOptionToken
        this.priceRegion = event.priceRegion
        this.resolvedAt = event.resolvedAt
        this.firstDelistedAt = event.firstDelistedAt
        this.resolutionType = event.resolutionType
        this.violationState = event.violationState
        this.targetPriceMinor = event.targetPrice.amountCents!!
        this.targetPriceCurrency = event.targetPrice.currency!!.toCurrencyUnit()!!
        this.sourceProductLink = event.sourceProductLink
        this.pricingViolationAuditToken = event.pricingViolationAuditToken
        this.pricingReviewProductToken = event.pricingReviewProductToken
        this.priceLastUpdated = event.priceLastUpdated
        val createdAt = event.createdAt
        if (createdAt != null) {
            this.createdAt = createdAt
            wasBackfilled = true
        }
        val updatedAt = event.updatedAt
        if (updatedAt != null) {
            this.updatedAt = updatedAt
            wasBackfilled = true
        }
    }

    override fun initialize(session: WriteSession, event: ProductOptionPriceViolationEvent) {
        this.id = Id.generate()
    }
}
