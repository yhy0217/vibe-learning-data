package com.faire.catalogs.persistence.pricing_parity.feedback.entities
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.MISPRICING_RESOLUTION_FEEDBACK
import com.faire.common.TokenType.USER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.SerializeAsJson
import com.faire.persistence.WriteSession
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.annotations.Immutable
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.Table

@TagProductArea(ProductArea.PRICING_PARITY)
@YawnEntity
@Entity
@Immutable
@Table(name = "mispricing_resolution_feedbacks")
class DbCatalogMispricingResolutionFeedback : DbTimestampedEntity {

    @Column(updatable = false, insertable = true, nullable = false)
    override lateinit var id: Id<DbCatalogMispricingResolutionFeedback>
        protected set

    @javax.persistence.Id
    @Column(nullable = false, updatable = false, length = 32)
    lateinit var token: Token<MISPRICING_RESOLUTION_FEEDBACK>
        protected set

    @Column(nullable = false, updatable = false)
    lateinit var brandToken: Token<BRAND>
        protected set

    @Column(nullable = false, updatable = false)
    lateinit var userToken: Token<USER>
        protected set

    @Column(nullable = true, updatable = false)
    @SerializeAsJson
    var reasons: List<CatalogMispricingResolutionReason>? = null
        protected set

    @Column(nullable = true, updatable = false)
    var textReason: String? = null
        protected set

    @Column(name = "product_url", nullable = true, updatable = false, length = 2048)
    var productUrl: String? = null
        protected set

    internal constructor(
        brandToken: Token<BRAND>,
        userToken: Token<USER>,
        reasons: List<CatalogMispricingResolutionReason>?,
        textReason: String?,
        productUrl: String?,
    ) : super() {
        this.id = Id.generate()
        this.token = Token.generate<MISPRICING_RESOLUTION_FEEDBACK>()
        this.brandToken = brandToken
        this.userToken = userToken
        this.reasons = reasons
        this.textReason = textReason
        this.productUrl = productUrl
    }

    @Singleton
    class Factory @Inject constructor() {
        fun create(
            session: WriteSession,
            brandToken: Token<BRAND>,
            userToken: Token<USER>,
            reasons: List<CatalogMispricingResolutionReason>? = null,
            textReason: String? = null,
            productUrl: String? = null,
        ): DbCatalogMispricingResolutionFeedback {
            return session.save(
                DbCatalogMispricingResolutionFeedback(
                    brandToken = brandToken,
                    userToken = userToken,
                    reasons = reasons,
                    textReason = textReason,
                    productUrl = productUrl,
                ),
            )
        }
    }
}
