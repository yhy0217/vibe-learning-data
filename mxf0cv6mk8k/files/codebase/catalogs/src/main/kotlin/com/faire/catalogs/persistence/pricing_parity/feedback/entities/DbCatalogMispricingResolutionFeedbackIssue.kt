package com.faire.catalogs.persistence.pricing_parity.feedback.entities
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.common.Token
import com.faire.common.TokenType.MISPRICING_RESOLUTION_FEEDBACK
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.annotations.Immutable
import org.joda.time.DateTime
import javax.persistence.Column
import javax.persistence.Embeddable
import javax.persistence.EmbeddedId
import javax.persistence.Entity
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Transient

@Embeddable
data class MispricingResolutionFeedbackIssueId(
    @Column(name = "mispricing_resolution_feedback_token", updatable = false, nullable = false, length = 32)
    var mispricingResolutionFeedbackToken: Token<MISPRICING_RESOLUTION_FEEDBACK>,

    @Column(name = "product_universe_product_option_price_token", updatable = false, nullable = false, length = 32)
    var productUniverseProductOptionPriceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,

    @Transient
    override val id: Id<DbCatalogMispricingResolutionFeedbackIssue> = Id.of(0),
) : CompositeId<DbCatalogMispricingResolutionFeedbackIssue>

@TagProductArea(ProductArea.PRICING_PARITY)
@YawnEntity
@Entity
@Immutable
@Table(name = "mispricing_resolution_feedback_issues")
class DbCatalogMispricingResolutionFeedbackIssue :
    DbCompositeKeyEntity<MispricingResolutionFeedbackIssueId, DbCatalogMispricingResolutionFeedbackIssue> {

    @EmbeddedId
    override lateinit var cid: MispricingResolutionFeedbackIssueId
        protected set

    val mispricingResolutionFeedbackToken: Token<MISPRICING_RESOLUTION_FEEDBACK>
        get() = cid.mispricingResolutionFeedbackToken

    val productUniverseProductOptionPriceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>
        get() = cid.productUniverseProductOptionPriceToken

    @Column(nullable = false, updatable = false, insertable = true)
    lateinit var createdAt: DateTime
        protected set

    @Column(name = "product_url", nullable = true, updatable = false, length = 2048)
    var productUrl: String? = null
        protected set

    /**
     * Indicates whether this issue has been sampled for agent review as part of the appeal process.
     * Only a subset of issues within a feedback will be selected for review.
     */
    @Column(nullable = true)
    var isSelectedForReview: Boolean? = null
        protected set

    /**
     * The product-universe price violation that this issue was created for. A feedback issue is
     * created when a brand rejects the price violation that is shown to them.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "product_universe_product_option_price_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    lateinit var productUniversePrice: DbCatalogProductUniverseProductOptionPrice
        protected set

    internal constructor(
        mispricingResolutionFeedbackToken: Token<MISPRICING_RESOLUTION_FEEDBACK>,
        productUniverseProductOptionPriceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        createdAt: DateTime,
        productUrl: String?,
        isSelectedForReview: Boolean?,
    ) : super() {
        this.cid = MispricingResolutionFeedbackIssueId(
            mispricingResolutionFeedbackToken = mispricingResolutionFeedbackToken,
            productUniverseProductOptionPriceToken = productUniverseProductOptionPriceToken,
        )
        this.createdAt = createdAt
        this.productUrl = productUrl
        this.isSelectedForReview = isSelectedForReview
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val clock: Clock,
    ) {
        fun create(
            session: WriteSession,
            mispricingResolutionFeedbackToken: Token<MISPRICING_RESOLUTION_FEEDBACK>,
            productUniverseProductOptionPriceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
            productUrl: String? = null,
            isSelectedForReview: Boolean? = null,
        ): DbCatalogMispricingResolutionFeedbackIssue {
            return session.save(
                DbCatalogMispricingResolutionFeedbackIssue(
                    mispricingResolutionFeedbackToken = mispricingResolutionFeedbackToken,
                    productUniverseProductOptionPriceToken = productUniverseProductOptionPriceToken,
                    createdAt = clock.currentDateTime(),
                    productUrl = productUrl,
                    isSelectedForReview = isSelectedForReview,
                ),
            )
        }
    }
}
