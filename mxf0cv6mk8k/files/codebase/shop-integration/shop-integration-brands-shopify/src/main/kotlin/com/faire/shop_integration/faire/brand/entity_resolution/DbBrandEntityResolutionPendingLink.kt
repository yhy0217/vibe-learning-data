package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ENTITY_RESOLUTION_REQUEST
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.DbTimestampedEntity
import com.faire.persistence.Id
import com.faire.persistence.LoggedEntity
import com.faire.persistence.WriteSession
import com.faire.shop_integration.link.brand.DbBrandLink
import com.faire.yawn.YawnEntity
import jakarta.inject.Inject
import jakarta.inject.Singleton
import javax.persistence.Column
import javax.persistence.Entity
import javax.persistence.EnumType
import javax.persistence.Enumerated
import javax.persistence.FetchType
import javax.persistence.JoinColumn
import javax.persistence.ManyToOne
import javax.persistence.Table
import javax.persistence.Transient
import javax.persistence.Version

@LoggedEntity
@YawnEntity
@Entity
@Table(name = "brand_entity_resolution_pending_links")
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class DbBrandEntityResolutionPendingLink : DbTimestampedEntity {
    internal constructor(
        dbBrandLink: DbBrandLink,
        faireProductOptionToken: Token<PRODUCT_OPTION>,
        requestToken: Token<BRAND_ENTITY_RESOLUTION_REQUEST>,
        shopifyVariantId: Long,
        confidenceScore: Double,
    ) : super() {
        this.faireProductOptionToken = faireProductOptionToken
        this.brandLink = dbBrandLink
        this.requestToken = requestToken
        this.shopifyVariantId = shopifyVariantId
        this.confidenceScore = confidenceScore
    }

    @Transient
    override val id: Id<DbBrandEntityResolutionPendingLink> = Id.of(0)

    @javax.persistence.Id
    @Column(nullable = false, updatable = false)
    lateinit var faireProductOptionToken: Token<PRODUCT_OPTION>
        protected set

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(nullable = false)
    lateinit var brandLink: DbBrandLink

    @Column
    @Version
    var version: Long = 0
        protected set

    @Column(nullable = false)
    lateinit var requestToken: Token<BRAND_ENTITY_RESOLUTION_REQUEST>

    @Column(nullable = false)
    var shopifyVariantId: Long = 0

    @Column(nullable = false)
    var confidenceScore: Double = 0.0

    @Column(nullable = false)
    @Enumerated(EnumType.STRING)
    var status: BrandEntityResolutionPendingLinkStatus = BrandEntityResolutionPendingLinkStatus.PENDING

    @Singleton
    class Factory @Inject internal constructor() {
        fun create(
            session: WriteSession,
            dbBrandLink: DbBrandLink,
            faireProductOptionToken: Token<PRODUCT_OPTION>,
            requestToken: Token<BRAND_ENTITY_RESOLUTION_REQUEST>,
            shopifyVariantId: Long,
            confidenceScore: Double,
        ): DbBrandEntityResolutionPendingLink {
            return session.save(
                DbBrandEntityResolutionPendingLink(
                    dbBrandLink = dbBrandLink,
                    faireProductOptionToken = faireProductOptionToken,
                    requestToken = requestToken,
                    shopifyVariantId = shopifyVariantId,
                    confidenceScore = confidenceScore,
                ),
            )
        }
    }
}
