package com.faire.catalogs.persistence.pricing_parity.msrp_review.entities
import com.faire.catalogs.persistence.entities.DbCatalogProductOption
import com.faire.catalogs.persistence.pricing_parity.msrp_review.entities.DbMsrpReviewItem
import com.faire.catalogs.persistence.pricing_parity.product_universe_price.entities.DbCatalogProductUniverseProductOptionPrice
import com.faire.common.Token
import com.faire.common.TokenType.MSRP_REVIEW_ITEM
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.common.TokenType.PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE
import com.faire.core.cache.WireAdapter
import com.faire.core.cache.Wireable
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.CompositeId
import com.faire.persistence.DbCompositeKeyEntity
import com.faire.persistence.Id
import com.faire.persistence.WriteSession
import com.faire.proto.pricing_parity.msrp_review.MsrpReviewItemProductOption
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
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
import javax.persistence.Version

@Embeddable
data class MsrpReviewItemProductOptionId(
    @Column(name = "review_item_token", updatable = false, nullable = false, length = 32)
    var reviewItemToken: Token<MSRP_REVIEW_ITEM>,

    @Column(name = "product_option_token", updatable = false, nullable = false, length = 32)
    var productOptionToken: Token<PRODUCT_OPTION>,

    @Transient
    override val id: Id<DbMsrpReviewItemProductOption> = Id.of(0),
) : CompositeId<DbMsrpReviewItemProductOption>

@TagProductArea(ProductArea.PRICING_PARITY)
@YawnEntity
@Entity
@Table(name = "msrp_review_item_product_options")
class DbMsrpReviewItemProductOption :
    DbCompositeKeyEntity<MsrpReviewItemProductOptionId, DbMsrpReviewItemProductOption>,
    Wireable<MsrpReviewItemProductOption> {

    @EmbeddedId
    override lateinit var cid: MsrpReviewItemProductOptionId
        protected set

    val reviewItemToken: Token<MSRP_REVIEW_ITEM>
        get() = cid.reviewItemToken

    val productOptionToken: Token<PRODUCT_OPTION>
        get() = cid.productOptionToken

    @Column(nullable = false, updatable = false, insertable = true)
    lateinit var createdAt: DateTime
        protected set

    @Column(nullable = false, insertable = true)
    lateinit var updatedAt: DateTime
        protected set

    @Column
    @Version
    var version: Long = 0
        protected set

    /** The [DbCatalogProductUniverseProductOptionPrice] this option is currently being reviewed against. */
    @Column(name = "product_universe_price_token", nullable = false, length = 32)
    lateinit var productUniversePriceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "review_item_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    lateinit var reviewItem: DbMsrpReviewItem
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "product_option_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    lateinit var productOption: DbCatalogProductOption
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(
        name = "product_universe_price_token",
        referencedColumnName = "token",
        insertable = false,
        updatable = false,
    )
    lateinit var productUniversePrice: DbCatalogProductUniverseProductOptionPrice
        protected set

    override fun toWire(wireAdapter: WireAdapter): MsrpReviewItemProductOption {
        return MsrpReviewItemProductOption(
            productOptionToken = productOptionToken.id,
            productOptionName = productOption.getUntranslatedName(),
        )
    }

    internal constructor(
        reviewItemToken: Token<MSRP_REVIEW_ITEM>,
        productOptionToken: Token<PRODUCT_OPTION>,
        productUniversePriceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        now: DateTime,
    ) : super() {
        this.cid = MsrpReviewItemProductOptionId(
            reviewItemToken = reviewItemToken,
            productOptionToken = productOptionToken,
        )
        this.createdAt = now
        this.updatedAt = now
        this.productUniversePriceToken = productUniversePriceToken
    }

    @Singleton
    class Factory @Inject internal constructor(
        private val clock: Clock,
    ) {
        fun create(
            session: WriteSession,
            reviewItemToken: Token<MSRP_REVIEW_ITEM>,
            productOptionToken: Token<PRODUCT_OPTION>,
            productUniversePriceToken: Token<PRODUCT_UNIVERSE_PRODUCT_OPTION_PRICE>,
        ): DbMsrpReviewItemProductOption {
            return session.save(
                DbMsrpReviewItemProductOption(
                    reviewItemToken = reviewItemToken,
                    productOptionToken = productOptionToken,
                    productUniversePriceToken = productUniversePriceToken,
                    now = clock.currentDateTime(),
                ),
            )
        }
    }
}
